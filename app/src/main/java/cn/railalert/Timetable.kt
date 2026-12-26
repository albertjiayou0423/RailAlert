package cn.railalert

import com.google.gson.JsonParser
import org.apache.commons.csv.CSVFormat
import java.io.ByteArrayInputStream
import java.time.*
import java.util.zip.ZipInputStream
import kotlin.math.*

typealias RowData = Map<String,String>
data class Stop(val sequence:Int,val arrive:Int,val depart:Int,val meters:Double?,val target:Boolean)
data class Trip(val id:String,val line:String,val number:String,val direction:String,val right:Boolean,
    val stops:List<Stop>,val date:LocalDate,val delay:Int,val limit:Double?,val type:String,val model:String)
val china:ZoneId=ZoneId.of("Asia/Shanghai")
fun secondsOfDay(s:String):Int {
    val parts=s.split(":").map { it.toInt() }
    require(parts.size in 2..3 && parts[0] in 0..239 && parts[1] in 0..59 && parts.getOrElse(2){0} in 0..59){"异常时间 $s"}
    return parts[0]*3600+parts[1]*60+parts.getOrElse(2){0}
}
private fun csv(content:String)=CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build()
    .parse(content.removePrefix("\uFEFF").reader()).use { records->records.map { it.toMap() } }
object LocalJsonProvider {
    fun rows(content:String)=JsonParser.parseString(content).asJsonArray.map { item->
        item.asJsonObject.entrySet().associate { it.key to if(it.value.isJsonNull) "" else it.value.asString }
    }
}
class LocalTimetableProvider(val trips:List<Trip>,val fetched:Double):TrainDataProvider {
    override fun events(now:Double):List<TrainEvent> = trips.mapNotNull { trip->
        val offset=trip.date.atStartOfDay(china).toEpochSecond()+trip.delay
        val t=now-offset
        val target=trip.stops.single { it.target }
        if(t<trip.stops.first().arrive || t>target.arrive+3) return@mapNotNull null
        val anchorIndex=trip.stops.indexOfFirst { it.meters!=null }.let { if(it<0) 0 else it }
        val anchor=trip.stops[anchorIndex].meters?:0.0
        val lastKnown=trip.stops.lastOrNull { it.meters!=null }?.meters
        val sign=if(lastKnown!=null && lastKnown<anchor) -1.0 else 1.0
        val cruise=when {
            trip.number.startsWith("G") -> 30.0
            trip.number.startsWith("D") || trip.number.startsWith("C") -> 24.0
            trip.number.startsWith("Z") || trip.number.startsWith("T") -> 18.0
            else -> 13.0
        }
        val elapsed=DoubleArray(trip.stops.size)
        for(i in 1 until trip.stops.size) elapsed[i]=elapsed[i-1]+
            (trip.stops[i].arrive-trip.stops[i-1].depart).coerceAtLeast(1)*cruise
        val positions=trip.stops.mapIndexed { i,stop->stop.meters?:anchor+(elapsed[i]-elapsed[anchorIndex])*sign }
        val first=trip.stops.first()
        val start=trip.stops.lastOrNull { it.arrive<=t }?:first
        val end=trip.stops.firstOrNull { it.sequence>start.sequence }?:start
        val startIndex=trip.stops.indexOf(start)
        val endIndex=trip.stops.indexOf(end)
        val moving=t>=start.depart && end!=start
        val duration=(end.arrive-start.depart).coerceAtLeast(1)
        val speed=if(moving) (positions[endIndex]-positions[startIndex])/duration else 0.0
        val position=positions[startIndex]+if(moving) speed*(t-start.depart) else 0.0
        val missing=trip.stops.takeWhile { it.sequence<=target.sequence }.any { it.meters==null }
        val reason=when {
            abs(speed)>(trip.limit?:110.0)->"区间速度超限"
            else->""
        }
        val train=SimulatedTrain(trip.id,trip.number,trip.type,trip.model,trip.line,trip.direction,position,abs(speed),0.0,now)
        val targetPosition=positions[trip.stops.indexOf(target)]
        val routeSign=if(targetPosition>=positions.first()) 1.0 else -1.0
        TrainEvent(trip.id,train,RailwayLine(trip.line,trip.line),
            (targetPosition-position)*routeSign,
            abs(targetPosition-positions.first()),
            offset.toDouble()+target.arrive,trip.right,fetched,
            "时刻表推算",if(reason!="") Quality.UNKNOWN else if(trip.delay==0) Quality.SCHEDULE_ESTIMATED else Quality.DELAY_ADJUSTED,
            reason,serviceDate=trip.date.toString(),planned=offset.toDouble()+target.arrive-trip.delay,
            timeProgress=((t-first.arrive)/(target.arrive-first.arrive).coerceAtLeast(1)).coerceIn(0.0,1.0).toFloat(),
            basis=if(missing)"到发时刻与车型速度等级估算区间距离" else "沿线里程",
            marker=position,markerEstimated=missing)
    }
    companion object {
        fun parse(bytes:ByteArray,fetched:Double=System.currentTimeMillis()/1000.0):LocalTimetableProvider {
            val day=Instant.ofEpochSecond(fetched.toLong()).atZone(china).toLocalDate()
            val data=if(bytes.take(2)==listOf(80.toByte(),75.toByte())) gtfs(bytes,day) else {
                val raw=bytes.decodeToString().removePrefix("\uFEFF").trim()
                if(raw.startsWith("[")) LocalJsonProvider.rows(raw) else csv(raw)
            }
            require(data.isNotEmpty()){"文件为空，或当前服务日无班次"}
            val result=data.groupBy { it.getValue("trip_id") to it["service_date"] }.mapNotNull { (key,rows)->
                require(key.first.isNotBlank() && key.first.length<=128 && rows.all { row->row.values.all { it.length<=512 } }){"无效车次或字段过长"}
                if(rows.any { it["cancelled"] in listOf("1","true") }) return@mapNotNull null
                val a=rows.first()
                val sorted=rows.sortedBy { it.getValue("stop_sequence").toInt() }
                var last=-1
                fun time(s:String):Int {
                    var n=secondsOfDay(s)
                    if(n<86400 && last>=86400) n+=last/86400*86400
                    if(n<last && last%86400>=18*3600 && n%86400<6*3600) n+=86400
                    require(n>=last){"到发顺序异常"}
                    last=n
                    return n
                }
                val stops=sorted.map { row->
                    val arr=row["arrival_time"].orEmpty().ifBlank { row.getValue("departure_time") }
                    val dep=row["departure_time"].orEmpty().ifBlank { arr }
                    Stop(row.getValue("stop_sequence").toInt(),time(arr),time(dep),
                        row["meters"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..50000000.0 },
                        row["observe"] in listOf("1","true"))
                }
                require(stops.size>=2 && stops.count { it.target }==1 && !stops.first().target){"每趟需至少两站及一个非始发观测站 observe=1"}
                require(stops.zipWithNext().all { (u,v)->u.sequence<v.sequence && u.depart<v.arrive }){"站序或区间时间异常"}
                val path=stops.mapNotNull { it.meters }
                require(path.zipWithNext().all { it.first<it.second } || path.zipWithNext().all { it.first>it.second }){"里程必须单调"}
                val date=key.second?.takeIf { it.isNotBlank() }?.let(LocalDate::parse)?:day
                val delay=a["delay_s"]?.takeIf { it.isNotBlank() }?.toInt()?:0
                val limit=a["limit_kmh"]?.takeIf { it.isNotBlank() }?.toDouble()
                require(delay in -86400..604800 && (limit==null || limit in 1.0..500.0)){"晚点或限速字段异常"}
                Trip("${key.first}@$date",a["line"].orEmpty().ifBlank { "未知线路" },a["number"].orEmpty().ifBlank { key.first },
                    a["direction"]?:"未知",a["screen"]!="left",stops,date,delay,
                    limit?.div(3.6),a["type"]?:"--",a["model"]?:"--")
            }
            return LocalTimetableProvider(result,fetched)
        }
        private fun gtfs(bytes:ByteArray,today:LocalDate):List<RowData> {
            val files=mutableMapOf<String,List<RowData>>()
            var budget=8*1024*1024
            ZipInputStream(ByteArrayInputStream(bytes)).use { z->
                while(true) {
                    val name=(z.nextEntry?:break).name.substringAfterLast('/')
                    val out=java.io.ByteArrayOutputStream()
                    val buf=ByteArray(8192)
                    while(true) {
                        val n=z.read(buf)
                        if(n<0) break
                        budget-=n
                        require(budget>=0){"GTFS 解压超过 8 MiB，请先按线路裁剪"}
                        out.write(buf,0,n)
                    }
                    if(name in listOf("trips.txt","stop_times.txt","calendar.txt","calendar_dates.txt","routes.txt"))
                        files[name]=csv(out.toString("UTF-8"))
                }
            }
            val trips=files.getValue("trips.txt").associateBy { it.getValue("trip_id") }
            val routes=files["routes.txt"].orEmpty().associateBy { it["route_id"] }
            val calendars=files["calendar.txt"].orEmpty().associateBy { it["service_id"] }
            val exceptions=files["calendar_dates.txt"].orEmpty().associateBy { it["service_id"] to it["date"] }
            val times=files.getValue("stop_times.txt")
            val last=times.groupBy { it["trip_id"] }.mapValues { (_,v)->v.maxOf { it.getValue("stop_sequence").toInt() } }
            val marked=times.filter { it["observe"]=="1" }.map { it["trip_id"] }.toSet()
            return (0L..2L).flatMap { days->
                val date=today.minusDays(days)
                val d=date.toString().replace("-","")
                times.mapNotNull { row->
                    val id=row.getValue("trip_id")
                    val tr=trips.getValue(id)
                    val service=tr["service_id"]
                    val c=calendars[service]
                    val exception=exceptions[service to d]?.get("exception_type")
                    val scheduled=c!=null && d>=c.getValue("start_date") && d<=c.getValue("end_date") &&
                        c[date.dayOfWeek.name.lowercase()]=="1"
                    if(exception=="2" || (exception!="1" && !scheduled)) return@mapNotNull null
                    val route=routes[tr["route_id"]]
                    tr+row+mapOf("service_date" to date.toString(),"line" to (route?.get("route_long_name")?:tr.getValue("route_id")),
                        "number" to (tr["trip_short_name"]?:id),"observe" to if(id !in marked && row["stop_sequence"]?.toInt()==last[id]) "1" else row["observe"].orEmpty(),
                        "meters" to (row["meters"]?:row["shape_dist_traveled"].orEmpty()))
                }
            }
        }
    }
}
