package cn.railalert

import com.google.gson.JsonParser
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE
import java.util.zip.GZIPInputStream
import kotlin.math.*

/** Solve distance = area under a smooth speed curve with zero speed at both calls.
 * The caps are modelling assumptions, not measured train or track restrictions.
 */
class RunningCurve private constructor(val length:Double,val duration:Double,val peak:Double,
    private val up:Double,private val down:Double) {
    private fun ramp(seconds:Double,span:Double):Motion {
        val theta=PI*seconds/span
        return Motion(peak*.5*(seconds-span*sin(theta)/PI),
            peak*.5*(1-cos(theta)),peak*.5*PI*sin(theta)/span)
    }
    fun at(elapsed:Double):Motion {
        val t=elapsed.coerceIn(0.0,duration)
        if(t<up) return ramp(t,up)
        if(t<=duration-down) return Motion(peak*(t-up*.5),peak,0.0)
        val reverse=ramp(duration-t,down)
        return Motion(length-reverse.distance,reverse.speed,-reverse.acceleration)
    }
    companion object {
        fun fit(length:Double,duration:Double,number:String):RunningCurve? {
            if(length<=0 || duration<=0 || !length.isFinite() || !duration.isFinite()) return null
            val emu=number.firstOrNull() in listOf('G','C','D','S')
            val cap=(if(emu) 360 else 180)/3.6
            val a=PI/(2*(if(emu) .82 else .49))
            val b=PI/(2*(if(emu) .92 else .65))
            val disc=duration*duration-2*(a+b)*length
            if(disc<0) return null
            val peak=2*length/(duration+sqrt(disc))
            if(peak>cap) return null
            return RunningCurve(length,duration,peak,peak*a,peak*b)
        }
    }
}

/** Read the CC BY schedule once per station, expand service days once per local day. */
class StationIndex(private val open:(String)->InputStream) {
    private val json=open("index.json").bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    private val meta=json["feed"].asJsonObject
    val version=meta["feed_version"].asString
    val stations=json["stations"].asJsonObject.entrySet().associate { it.key to it.value.asString }
    private val dates=json["dates"].asJsonObject.entrySet().associate { e->
        e.key to e.value.asJsonArray.map { it.asString }.toSet()
    }
    fun valid(day:LocalDate)=day.format(BASIC_ISO_DATE) in meta["feed_start_date"].asString..meta["feed_end_date"].asString
    fun load(code:String):StationBoard {
        val row=GZIPInputStream(open("segments.bin")).bufferedReader().useLines { lines->
            lines.first { it.startsWith(code+"\t") }.substringAfter('\t')
        }
        val segments=JsonParser.parseString(row).asJsonArray.map { item->
            val a=item.asJsonArray
            Segment(a[0].asString,a[1].asString,dates.getValue(a[2].asString),a[3].asString,
                a[4].asInt,a[5].asInt,a[6].takeUnless { it.isJsonNull }?.asDouble,a[7].asString)
        }
        return StationBoard(stations.getValue(code),segments,LocalDate.parse(version,BASIC_ISO_DATE))
    }
}

data class Segment(val id:String,val number:String,val dates:Set<String>,val from:String,
    val depart:Int,val arrive:Int,val distance:Double?,val method:String="shape")

data class Adjustment(val departure:Int,val arrival:Int,val cancelled:Boolean,val observed:Long)

// The overlay is scoped to a single station and never mutates the GTFS baseline.
data class StationUpdates(val revision:Long=0,val entries:Map<String,Adjustment> = emptyMap())

class StationBoard(val station:String,private val segments:List<Segment>,val edition:LocalDate):TrainDataProvider {
    fun withoutUpdates()=StationBoard(station,segments,edition)
    var updates=StationUpdates()
        private set
    fun corrected(body:String,now:Long)=StationBoard(station,segments,edition).also {
        it.updates=updates
        it.applyUpdates(body,now)
    }
    fun applyUpdates(body:String,now:Long) {
        val doc=JsonParser.parseString(body).asJsonObject
        require(doc["station"]?.asString==station){"请先选择文件对应的观测站"}
        val rev=doc.getValueOrNull("revision")?.toLongOrNull()?:error("缺少版本")
        require(rev>0 && rev>=updates.revision){"拒绝旧版本"}
        if(rev==updates.revision) return
        val merged=when(doc.getValueOrNull("mode")){
            "snapshot"->mutableMapOf()
            "patch"->{
                require(updates.revision>0 && doc.getValueOrNull("base")?.toLongOrNull()==updates.revision){"版本不连续，请导入完整快照"}
                updates.entries.toMutableMap()
            }
            else->error("需要 snapshot 或 patch")
        }
        val changes=doc["changes"]?.asJsonObject?:error("缺少 changes")
        require(changes.size()<=5000)
        for((key,value) in changes.entrySet()){
            val day=key.substringBefore('/')
            val number=key.substringAfter('/')
            val leg=segments.singleOrNull { it.number==number && day in it.dates }
                ?:error("车次或服务日无法唯一匹配")
            if(value.isJsonNull){merged.remove(key);continue}
            val item=value.asJsonObject
            val observed=Instant.parse(item["observed"]?.asString?:error("缺少观测时间")).epochSecond
            require(observed in now-900..now+30 && observed>=(updates.entries[key]?.observed?:0)){"观测时间过期或回退"}
            val dep=item.getValueOrNull("depart_s")?.toInt()?:0
            val arr=item.getValueOrNull("arrive_s")?.toInt()?:dep
            require(dep in -3600..21600 && arr in -3600..21600 && leg.arrive+arr>leg.depart+dep){"修正后时间异常"}
            merged[key]=Adjustment(dep,arr,item.getValueOrNull("cancelled")?.toBooleanStrict()?:false,observed)
        }
        updates=StationUpdates(rev,merged)
        date=null
    }
    private fun com.google.gson.JsonObject.getValueOrNull(name:String)=get(name)?.asString
    private data class Run(val leg:Segment,val day:String,val zero:Long,val update:Adjustment?) {
        val start=zero+leg.depart+(update?.departure?:0)
        val end=zero+leg.arrive+(update?.arrival?:0)
        val curve=leg.distance?.let { RunningCurve.fit(it,(end-start).toDouble(),leg.number) }
    }
    private var date:LocalDate?=null
    private var runs=emptyList<Run>()
    private val published=edition.atStartOfDay(china).toEpochSecond().toDouble()
    override fun events(now:Double):List<TrainEvent> {
        val today=Instant.ofEpochSecond(now.toLong()).atZone(china).toLocalDate()
        if(today!=date) {
            runs=(-3L..1L).flatMap { offset->
                val day=today.plusDays(offset)
                val key=day.format(BASIC_ISO_DATE)
                val zero=day.atStartOfDay(china).toEpochSecond()
                segments.filter { key in it.dates }.mapNotNull {
                    val update=updates.entries["$key/${it.number}"]
                    if(update?.cancelled==true) null else Run(it,key,zero,update)
                }
            }.sortedBy { it.end }
            date=today
        }
        return runs.asSequence().filter { now>=it.start && now<it.end+3 }.map { run->
            val leg=run.leg
            val curve=run.curve
            val motion=curve?.at(now-run.start)
            val left=if(curve!=null && motion!=null) (curve.length-motion.distance).coerceIn(0.0,curve.length) else null
            val route=RailwayLine(leg.from+"-"+station,leg.from+" → "+station)
            val type=when(leg.number.firstOrNull()){
                'G'->"高速动车组";'D'->"动车组";'C'->"城际列车";'S'->"市郊列车"
                'Z','T','K'->"普速客车";else->"旅客列车"
            }
            val id=leg.id+"@"+run.day+"-"+leg.arrive
            val train=SimulatedTrain(id,leg.number,type,"--",route.id,"到站",motion?.distance?:0.0,
                motion?.speed?:0.0,motion?.acceleration?:0.0,now)
            val observed=run.update?.observed?.toDouble()
            val quality=when {
                observed==null->Quality.SCHEDULE_ESTIMATED
                now-observed !in -30.0..900.0->Quality.STALE
                else->Quality.DELAY_ADJUSTED
            }
            TrainEvent(id,train,route,left,leg.distance,run.end.toDouble(),true,observed?:published,
                if(observed==null) "图定推算" else "修正推算",quality,observedAt=observed,serviceDate=run.day,
                basis=when {
                    motion==null->"仅到发时刻"
                    leg.method=="peers"->"同区间估算"
                    leg.method=="previous"->"轨迹 · ${edition.minusDays(1)}"
                    else->"线路轨迹"
                })
        }.toList()
    }
}
