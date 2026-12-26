package cn.railalert

import java.util.Locale
import kotlin.math.*

data class RailwayLine(val id:String,val name:String,val topology:String="独立区间",
    val kilometerReference:String="线路起点",val directionReference:String="里程递增")
data class ObservationPoint(val id:String,val name:String,val lineId:String,val positionMeters:Double)
data class SimulatedTrain(val id:String,val trainNumber:String,val trainType:String,val model:String,
    val lineId:String,val direction:String,val positionMeters:Double,val speedMetersPerSecond:Double,
    val acceleration:Double,val simulationTimestamp:Double)
enum class Quality { SIMULATED,SCHEDULE_ESTIMATED,DELAY_ADJUSTED,AUTHORIZED_OBSERVED,STALE,UNKNOWN }
data class TrainEvent(val eventId:String,val train:SimulatedTrain,val line:RailwayLine,
    val remainingDistance:Double?,val initialDistance:Double?,val estimatedArrivalTime:Double?,
    val right:Boolean,val updatedAt:Double,val dataSource:String="SIM",val qualityState:Quality=Quality.SIMULATED,
    val reason:String="",val uncertainty:Int=0,val observedAt:Double?=null,val fetchedAt:Double=updatedAt,
    val serviceDate:String="",val measuredPass:Boolean=false,val approaching:Boolean=true,
    val basis:String="",val section:String="",val marker:Double?=null,val timeProgress:Float?=null,
    val planned:Double?=null,val atPoint:Boolean=false,val arrivalWindow:ArrivalWindow?=null,
    val arrivalObserved:Boolean=false,val modelTargetArrivalTime:Double?=null,
    val modelDelaySeconds:Double?=null,val modelSectionFraction:Double=1.0,
    val markerEstimated:Boolean=false) {
    val trainId get()=train.id
    val lineId get()=line.id
    val direction get()=train.direction
    val progress get()=if(remainingDistance==null || initialDistance==null || initialDistance<=0 ||
        qualityState in setOf(Quality.STALE,Quality.UNKNOWN) || reason.isNotEmpty()) null
        else (1-remainingDistance/initialDistance).coerceIn(0.0,1.0).toFloat()
}
class SimulationClock(private val millis:()->Long) {
    private var last=millis()
    private var accumulated=0.0
    var paused=false
        set(v){ sample(); field=v }
    var rate=1.0
        set(v){ require(v>0); sample(); field=v }
    fun sample():Double {
        val now=millis()
        if(!paused) accumulated+=(now-last).coerceAtLeast(0)*rate/1000
        last=now
        return accumulated
    }
    fun reset(){ accumulated=0.0; last=millis() }
}

data class Motion(val distance:Double,val speed:Double,val acceleration:Double)
object PredictionEngine {
    // Each pair specifies duration and target speed. Cruise after the last knot.
    fun motion(t:Double,start:Double,profile:List<Pair<Double,Double>>,limit:Double=100.0):Motion {
        var seconds=t.coerceAtLeast(0.0)
        var v=start.coerceIn(0.0,limit)
        var d=0.0
        for((duration,target) in profile) {
            require(duration>0)
            val end=target.coerceIn(0.0,limit)
            val a=(end-v)/duration
            val dt=min(seconds,duration)
            d+=v*dt+a*dt*dt/2
            if(seconds<duration) return Motion(d,v+a*dt,a)
            seconds-=duration
            v=end
        }
        return Motion(d+seconds*v,v,0.0)
    }
    fun crossing(distance:Double,v:Double,profile:List<Pair<Double,Double>>):Double? {
        var lo=0.0
        var hi=86400.0
        if(motion(hi,v,profile).distance<distance) return null
        repeat(48) {
            val mid=(lo+hi)/2
            if(motion(mid,v,profile).distance>=distance) hi=mid else lo=mid
        }
        return hi
    }
}
interface TrainDataProvider { fun events(now:Double):List<TrainEvent> }
interface AuthorizedRealtimeProvider:TrainDataProvider {
    suspend fun refresh(sinceRevision:Long?):Long
    fun retrySeconds(failures:Int)=min(900,15 shl failures.coerceIn(0,6))
}

class DemoTrainDataProvider(val scene:Int):TrainDataProvider {
    private data class Run(val id:String,val number:String,val line:RailwayLine,val point:ObservationPoint,
        val up:Boolean,val right:Boolean,val initial:Double,val startSpeed:Double,val born:Double,
        val profile:List<Pair<Double,Double>>,val offset:Double=0.0) {
        val eta=PredictionEngine.crossing(initial-offset,startSpeed,profile)?.plus(born)
        fun at(t:Double)=PredictionEngine.motion(t-born,startSpeed,profile)
    }
    private val runs=mutableListOf<Run>()
    private var failure=""
    private var failedAt=0.0
    private val lines=listOf(RailwayLine("JG","京广高速铁路","并行"),
        RailwayLine("JJ","京九铁路","立交"),RailwayLine("JH","京沪高速铁路","分岔"))
    private fun add(index:Int,t:Double,seconds:Double,line:Int=index%3) {
        val railway=lines[line]
        val speed=when(line){0->250/3.6;1->120/3.6;else->300/3.6}
        val profile=when {
            scene==0 && index==0->listOf(9.0 to speed-1.25,18.0 to speed+1.25,9.0 to speed)
            index!=0->emptyList()
            scene==5->listOf(15.0 to 0.0,12.0 to 0.0,24.0 to speed)
            scene==6->listOf(16.0 to speed*.35,25.0 to speed*.35,16.0 to speed)
            else->emptyList()
        }
        val number=listOf("G123","K806","G725","D902").getOrNull(index)?:"G${300+index}"
        runs+=Run("sim$index",number,railway,ObservationPoint("P$line","观测点",railway.id,128240.0+line*14000),
            index%2==0,index%3==0,if(index==0)2640.0 else speed*seconds,speed,t,profile)
    }
    init {
        add(0,0.0,38.0)
        when(scene){
            1->add(1,0.0,58.0,0)
            2,3,4->{
                add(1,0.0,39.0)
                if(scene>=3) add(2,0.0,47.0)
                if(scene==4) add(3,0.0,66.0)
            }
        }
    }
    fun inject(k:Int,t:Double,id:String?) {
        when(k){
            0->add(runs.size,t,15.0)
            1->repeat(3){add(runs.size,t,18.0+it*3)}
            2,3->{
                val i=runs.indexOfFirst { it.id==id }
                if(i<0) return
                val r=runs[i]
                val m=r.at(t)
                val target=if(k==2) m.speed*.4 else 0.0
                runs[i]=r.copy(born=t,offset=r.offset+m.distance,startSpeed=m.speed,
                    profile=listOf(8.0 to target,18.0 to target,15.0 to 55.0))
            }
            else->{failure=listOf("数据已过期","定位不可用","网络断开")[k-4]; failedAt=t}
        }
    }
    override fun events(now:Double):List<TrainEvent> {
        val reason=when {
            failure!="" && now-failedAt<15->failure
            scene==7 && now in 7.0..25.0->"数据已过期"
            scene==8 && now<15->"定位不可用"
            else->""
        }
        return runs.map { r->
            val m=r.at(now)
            val d=r.initial-r.offset-m.distance
            val slow=r.line.id=="JJ"
            val train=SimulatedTrain(r.id,r.number,if(slow)"普速客车" else "高速动车组",
                if(slow)"25G" else if(r.line.id=="JH")"CR400AF" else "CRH300BF",r.line.id,
                if(r.up)"上行" else "下行",r.point.positionMeters+(if(r.up) -d else d),m.speed,m.acceleration,now)
            TrainEvent(r.id,train,r.line,d,r.initial,r.eta,r.right,
                if(reason=="") now else if(failure!="") failedAt else if(scene==7) 7.0 else 0.0,
                qualityState=when(reason){""->Quality.SIMULATED;"数据已过期"->Quality.STALE;else->Quality.UNKNOWN},
                reason=reason,uncertainty=if(scene==6 && now<30) 8 else 0,approaching=d>=0)
        }
    }
}

object DistanceWarning {
    val ranges=listOf(500,1000,3000,5000,10000)
    fun range(index:Int)=ranges.getOrElse(index){3000}.toDouble()
    fun remaining(e:TrainEvent?):Double? = e?.remainingDistance?.takeIf {
        it.isFinite() && e.qualityState !in setOf(Quality.STALE,Quality.UNKNOWN) && e.reason.isEmpty()
    }
    fun progress(e:TrainEvent?,range:Double):Float? = remaining(e)?.let {
        (1.0-it/range).coerceIn(0.0,1.0).toFloat()
    }
    fun timeProgress(e:TrainEvent?,now:Double,lead:Double):Float? = e?.estimatedArrivalTime?.takeIf {
        it.isFinite() && e.qualityState !in setOf(Quality.STALE,Quality.UNKNOWN) && e.reason.isEmpty() && lead>0
    }?.let { (1.0-(it-now)/lead).coerceIn(0.0,1.0).toFloat() }
    fun timeStage(e:TrainEvent?,now:Double,lead:Double):Chime? {
        val eta=e?.estimatedArrivalTime ?: return null
        val remaining=eta-now
        if(!eta.isFinite() || e.qualityState in setOf(Quality.STALE,Quality.UNKNOWN) ||
            e.reason.isNotEmpty() || remaining<=0 || remaining>lead) return null
        return when {
            remaining<=lead*.1 -> Chime.IMMINENT
            remaining<=lead*.25 -> Chime.NEAR
            remaining<=lead*.5 -> Chime.SOON
            else -> Chime.EARLY
        }
    }
    fun stage(e:TrainEvent?,range:Double):Chime? {
        val d=remaining(e)?:return null
        if(d<=0 || e?.approaching!=true || d>range) return null
        return when {
            d<=range*.1->Chime.IMMINENT
            d<=range*.25->Chime.NEAR
            d<=range*.5->Chime.SOON
            else->Chime.EARLY
        }
    }
}
enum class WarningMode { DISTANCE, TIME }
object WarningMachine {
    fun state(e:TrainEvent?,now:Double,leadSeconds:Int):Phase =
        state(e,now,WarningMode.DISTANCE,leadSeconds.toDouble(),30.0)
    fun state(e:TrainEvent?,now:Double,leadSeconds:Double):Phase =
        state(e,now,WarningMode.DISTANCE,leadSeconds,30.0)
    fun state(e:TrainEvent?,now:Double,mode:WarningMode,distanceLead:Double,timeLead:Double):Phase=when {
        e==null->Phase.IDLE
        e.qualityState==Quality.STALE->Phase.DATA_STALE
        e.qualityState==Quality.AUTHORIZED_OBSERVED && e.measuredPass && e.observedAt!=null->Phase.PASSED_CONFIRMED
        e.qualityState==Quality.UNKNOWN || e.reason!=""->Phase.UNAVAILABLE
        mode==WarningMode.DISTANCE && DistanceWarning.remaining(e)==null->Phase.UNAVAILABLE
        mode==WarningMode.TIME && (e.estimatedArrivalTime==null || !e.estimatedArrivalTime.isFinite())->Phase.UNAVAILABLE
        mode==WarningMode.DISTANCE && e.remainingDistance!!<=0 &&
            (e.estimatedArrivalTime==null || e.estimatedArrivalTime<=now)->Phase.PASSED_ESTIMATED
        mode==WarningMode.TIME && e.estimatedArrivalTime!!<=now->Phase.PASSED_ESTIMATED
        mode==WarningMode.DISTANCE && e.approaching && e.remainingDistance!!<=distanceLead->Phase.APPROACHING
        mode==WarningMode.TIME && e.estimatedArrivalTime!!-now<=timeLead->Phase.APPROACHING
        else->Phase.EXPECTED
    }
}
class MultiLineEventManager {
    fun candidates(events:List<TrainEvent>,now:Double)=events.distinctBy { it.eventId }
        .filter { it.estimatedArrivalTime==null || it.estimatedArrivalTime+3>now }
        .sortedWith(compareBy({it.lineId},{it.eventId}))
}
class ActiveEventSelector {
    var active:String?=null
    var manual=false
    var reason="暂无候选"
    fun step(events:List<TrainEvent>,by:Int) {
        if(events.size<2) return
        active=events[Math.floorMod(events.indexOfFirst { it.eventId==active }+by,events.size)].eventId
        manual=true
    }
    fun select(events:List<TrainEvent>,now:Double):TrainEvent? {
        fun score(e:TrainEvent):Double {
            val eta=e.estimatedArrivalTime ?: return Double.POSITIVE_INFINITY
            if(e.qualityState in setOf(Quality.UNKNOWN,Quality.STALE) || e.reason!="") return Double.POSITIVE_INFINITY
            return eta+if(eta<=now) 0.0 else (now-e.updatedAt).coerceIn(0.0,30.0)*.1+
                (if(e.approaching) 0 else 5)+(if(e.qualityState==Quality.SCHEDULE_ESTIMATED) 1 else 0)
        }
        val old=events.find { it.eventId==active }
        val best=events.minByOrNull(::score)
        val keep=old!=null && (manual || best!=null && score(old)<=score(best)+2)
        val result=if(keep) old else best
        reason=when {result==null->"暂无候选";manual->"手动跟踪";keep && old!=best->"保持当前 · 2 秒迟滞";else->"有效性、预计时间与数据质量"}
        active=result?.eventId
        return result
    }
}
class AlertLedger {
    private val seen=mutableSetOf<Pair<String,Phase>>()
    private val last=mutableMapOf<String,Double>()
    fun accept(id:String,state:Phase,t:Double,interval:Int):Boolean {
        if(seen.add(id to state)){last[id]=t;return true}
        if(state==Phase.APPROACHING && interval>0 && t-last.getValue(id)>=interval){
            last[id]=t
            return true
        }
        return false
    }
}
fun formatTime(seconds:Double,clock:Boolean=false):String {
    val n=if(clock) Math.floorMod(floor(seconds).toInt(),86400) else seconds.roundToInt().coerceAtLeast(0)
    return if(clock || n>=3600) String.format(Locale.ROOT,"%02d:%02d:%02d",n/3600,n/60%60,n%60)
        else String.format(Locale.ROOT,"%02d:%02d",n/60,n%60)
}
fun kilometer(meters:Double):String {
    val n=meters.roundToInt()
    return String.format(Locale.ROOT,"K%d+%03d",n/1000,n%1000)
}
