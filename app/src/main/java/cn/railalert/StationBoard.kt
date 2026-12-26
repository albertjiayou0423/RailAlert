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
    private val up:Double,private val down:Double,cap:Double) {
    private val cruise=duration-up-down
    private val waves=if(cruise>=20 && cap>peak) {
        val slow=2*PI*max(1.0,round(cruise/48))/cruise
        val fast=2*PI*max(2.0,round(cruise/17))/cruise
        val amplitude=minOf(peak*.05,cap-peak,.14/(1.5*(.7*slow+.3*fast)))
        listOf(slow to amplitude*.7,fast to amplitude*.3)
    } else emptyList()
    private fun ramp(seconds:Double,span:Double):Motion {
        val theta=PI*seconds/span
        return Motion(peak*.5*(seconds-span*sin(theta)/PI),
            peak*.5*(1-cos(theta)),peak*.5*PI*sin(theta)/span)
    }
    fun at(elapsed:Double):Motion {
        val t=elapsed.coerceIn(0.0,duration)
        if(t<up) return ramp(t,up)
        if(t<=duration-down) {
            val base=peak*(t-up*.5)
            var offset=0.0
            var speed=peak
            var acceleration=0.0
            // Complete cycles preserve the fitted distance and smooth joins.
            for((omega,amplitude) in waves) {
                val angle=omega*(t-up)
                val s=sin(angle)
                val c=cos(angle)
                offset+=amplitude/omega*(2.0/3-c+c*c*c/3)
                speed+=amplitude*s*s*s
                acceleration+=3*amplitude*omega*s*s*c
            }
            return Motion(base+offset,speed,acceleration)
        }
        val reverse=ramp(duration-t,down)
        return Motion(length-reverse.distance,reverse.speed,-reverse.acceleration)
    }
    fun secondsAt(fraction:Double):Double {
        var lo=0.0
        var hi=duration
        repeat(32){
            val mid=(lo+hi)/2
            if(at(mid).distance<length*fraction) lo=mid else hi=mid
        }
        return hi
    }
    companion object {
        fun fit(length:Double,duration:Double,number:String):RunningCurve? {
            if(length<=0 || duration<=0 || !length.isFinite() || !duration.isFinite()) return null
            val limits=MotionLimits.forService(number)
            val cap=limits.speed
            val a=PI/(2*limits.acceleration)
            val b=PI/(2*limits.braking)
            val disc=duration*duration-2*(a+b)*length
            if(disc<0) return null
            val peak=2*length/(duration+sqrt(disc))
            if(peak>cap) return null
            return RunningCurve(length,duration,peak,peak*a,peak*b,cap)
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
    private val references by lazy {
        open("lines.json").bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    }
    private fun reference(from:String,to:String,d:Double?,number:String):LineRef? {
        val a=references[from]?.asJsonObject?:return null
        val b=references[to]?.asJsonObject?:return null
        val common=a.keySet().intersect(b.keySet()).filter { name->
            val km=abs(a[name].asInt-b[name].asInt)
            km>0 && (d==null || abs(km-d/1000)<=max(3.0,km*.07))
        }
        val high=common.filter { it.contains("高速") || it.contains("城际") || it.contains("客专") }
        val name=common.singleOrNull()?:high.singleOrNull()?.takeIf {number.startsWith("G") || number.startsWith("C")}?:return null
        return LineRef(name,a[name].asInt,b[name].asInt)
    }
    private val pairs by lazy {
        open("pairs.json").bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    }
    fun load(code:String):StationBoard {
        val row=GZIPInputStream(open("segments.bin")).bufferedReader().useLines { lines->
            lines.first { it.startsWith(code+"\t") }.substringAfter('\t')
        }
        val segments=JsonParser.parseString(row).asJsonArray.map { item->
            val a=item.asJsonArray
            val d=a[6].takeUnless { it.isJsonNull }?.asDouble
            val to=stations.getValue(code)
            val from=a[3].asString
            val number=a[1].asString
            val ref=reference(from,to,d,number)
            val duration=(a[5].asInt-a[4].asInt).toDouble()
            val pair=if(d==null) pairs[listOf(from,to).sorted().joinToString("|")]?.asDouble else null
            val km=ref?.let { abs(it.end-it.start)*1000.0 }
            val estimate=when {
                d!=null -> null
                pair!=null && km!=null && abs(pair-km)>max(3000.0,km*.07) -> null
                else -> pair?:km
            }?.takeIf { RunningCurve.fit(it,duration,number)!=null }
            val candidate=d?:estimate
            val curveDistance=candidate?.takeIf { RunningCurve.fit(it,duration,number)!=null }
                ?: (duration * when {
                    number.startsWith("G") -> 30.0
                    number.startsWith("D") || number.startsWith("C") -> 24.0
                    number.startsWith("Z") || number.startsWith("T") -> 18.0
                    else -> 13.0
                }).coerceIn(500.0,500000.0)
            val method=when {
                d!=null && curveDistance==d -> "shape"
                candidate!=null && curveDistance==candidate && pair!=null -> "pair"
                candidate!=null && curveDistance==candidate && ref!=null -> "mileage"
                else -> "time"
            }
            Segment(a[0].asString,number,dates.getValue(a[2].asString),from,
                a[4].asInt,a[5].asInt,curveDistance,method,to,ref)
        }
        return StationBoard(stations.getValue(code),segments,LocalDate.parse(version,BASIC_ISO_DATE))
    }
}

data class LineRef(val raw:String,val start:Int,val end:Int){
    val name=raw.removeSuffix("线")+"铁路"
    val direction=if(raw in setOf("京沪高速线","京沪线","京津城际线","京广高速线","京广线"))
        (if(end<start) "上行" else "下行") else "--"
}
data class Segment(val id:String,val number:String,val dates:Set<String>,val from:String,
    val depart:Int,val arrive:Int,val distance:Double?,val method:String="shape",val to:String="",val ref:LineRef?=null)

data class Adjustment(val departure:Int,val arrival:Int,val cancelled:Boolean,val observed:Long,
    val model:String?=null,val arrivalObserved:Boolean=true)

// The overlay is scoped to a single station and never mutates the GTFS baseline.
data class StationUpdates(val revision:Long=0,val entries:Map<String,Adjustment> = emptyMap())

class StationBoard(val station:String,internal val segments:List<Segment>,val edition:LocalDate,val point:TrackPoint?=null):TrainDataProvider {
    var publicStamp:Long?=null
        private set
    fun fromPublic(data:StationUpdates,stamp:Long)=withoutUpdates().also {
        require(stamp>=(publicStamp?:0))
        if(publicStamp!=null) require(data.revision>=updates.revision)
        it.updates=data
        it.publicStamp=stamp
    }
    fun withoutUpdates()=StationBoard(station,segments,edition,point)
    var updates=StationUpdates()
        private set
    fun corrected(body:String,now:Long)=StationBoard(station,segments,edition,point).also {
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
            merged[key]=Adjustment(dep,arr,item.getValueOrNull("cancelled")?.toBooleanStrict()?:false,observed,validModel(item.getValueOrNull("model")))
        }
        updates=StationUpdates(rev,merged)
        date=null
    }
    private fun com.google.gson.JsonObject.getValueOrNull(name:String)=get(name)?.asString
    private data class Run(val leg:Segment,val day:String,val zero:Long,val update:Adjustment?,val target:Double?) {
        val start=zero+leg.depart+(update?.departure?:0)
        val end=zero+leg.arrive+(update?.arrival?:0)
        val duration=(end-start).toDouble()
        val candidate=leg.distance?.takeIf { RunningCurve.fit(it,duration,leg.number)!=null }
        private val nominalSpeed=when {
            leg.number.startsWith("G")->30.0
            leg.number.startsWith("D") || leg.number.startsWith("C")->24.0
            leg.number.startsWith("Z") || leg.number.startsWith("T")->18.0
            else->13.0
        }
        val distance=candidate ?: run {
            var speed=nominalSpeed
            var fit:RunningCurve?=null
            repeat(24){
                if(fit==null){fit=RunningCurve.fit(duration*speed,duration,leg.number);if(fit==null) speed*=.75}
            }
            fit?.length ?: duration*speed
        }
        val curve=RunningCurve.fit(distance,duration,leg.number)
        val arrival:Double?=if(target==null) end.toDouble() else curve?.let { start+it.secondsAt(target) }
        val window=if(target!=null && curve!=null)
            PredictionBounds.atFraction(distance,duration,target,MotionLimits.forService(leg.number))
                ?.let { ArrivalWindow(start+it.earliest,start+it.latest) } else null
        val length=distance*(target?:1.0)
        val planned=when {
            target==null -> (zero+leg.arrive).toDouble()
            update==null -> arrival
            else -> RunningCurve.fit(distance,(leg.arrive-leg.depart).toDouble(),leg.number)
                ?.let { zero+leg.depart+it.secondsAt(target) }
        }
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
                    val fraction=point?.fractions?.get(it.id+"@"+it.arrive)
                    if(update?.cancelled==true || (point!=null && fraction==null)) null else Run(it,key,zero,update,fraction)
                }
            }.sortedBy { it.end }
            date=today
        }
        return runs.asSequence().filter { now>=it.start && now<(it.arrival?:it.end.toDouble())+3 }.map { run->
            val leg=run.leg
            val curve=run.curve
            val motion=curve?.at(now-run.start)
            val left=if(curve!=null && motion!=null) (run.length-motion.distance).coerceIn(0.0,run.length) else null
            val destination=leg.to.ifEmpty { station }
            val route=RailwayLine(leg.from+"-"+destination,leg.ref?.name?:"${leg.from}–$destination 区间")
            val marker=if(motion!=null) {
                val start=leg.ref?.start?.times(1000.0) ?: 0.0
                val end=leg.ref?.end?.times(1000.0) ?: run.distance
                start+(end-start)*motion.distance/run.distance
            } else null
            val type=passengerTrainType(leg.number)
            val id=leg.id+"@"+run.day+"-"+leg.arrive
            val known=leg.ref?.direction?.takeUnless { it=="--" }
            val direction=known?:leg.number.lastOrNull()?.digitToIntOrNull()?.let {
                if(it%2==0) "上行" else "下行"
            }?:"--"
            val train=SimulatedTrain(id,leg.number,type,run.update?.model?:"--",route.id,direction,motion?.distance?:0.0,
                motion?.speed?:run.curve?.peak?:0.0,motion?.acceleration?:0.0,now)
            val observed=run.update?.observed?.toDouble()
            val quality=when {
                run.arrival==null->Quality.UNKNOWN
                observed==null->Quality.SCHEDULE_ESTIMATED
                now-observed !in -30.0..900.0->Quality.STALE
                else->Quality.DELAY_ADJUSTED
            }
            TrainEvent(id,train,route,left,run.length,run.arrival,direction!="下行",observed?:published,
                if(observed==null) "图定推算" else if(publicStamp!=null) "余票网推算" else "修正推算",quality,
                reason=if(run.arrival==null) "区间曲线不可行" else "",observedAt=observed,serviceDate=run.day,
                section=leg.from+" → "+destination+(if(known==null && direction!="--") " · 方向按车次推算" else ""),marker=marker,
                planned=run.planned,atPoint=point!=null,
                timeProgress=run.arrival?.takeIf { it>run.start }?.let {
                    ((now-run.start)/(it-run.start)).coerceIn(0.0,1.0).toFloat()
                },arrivalWindow=run.window,arrivalObserved=run.update?.arrivalObserved==true,
                modelTargetArrivalTime=run.end.toDouble(),
                modelDelaySeconds=(run.end-(run.zero+leg.arrive)).toDouble(),
                modelSectionFraction=(run.target?:1.0).coerceIn(0.0,1.0),markerEstimated=leg.ref==null || leg.method=="time",
                basis=when {
                    point!=null->"沿线定点推算"
                    motion==null->"仅到发时刻"
                    leg.distance==null || leg.method=="time"->"按图定时长和车次速度等级估算区间距离"
                    leg.method=="pair"->"同站对轨迹中位数"
                    leg.method=="mileage"->"站间公里差估算"
                    leg.method=="time"->"按图定时长和车次速度等级估算区间距离"
                    leg.method=="peers"->"同区间估算"
                    leg.method=="previous"->"轨迹 · ${edition.minusDays(1)}"
                    else->"线路轨迹"
                })
        }.toList()
    }
}
