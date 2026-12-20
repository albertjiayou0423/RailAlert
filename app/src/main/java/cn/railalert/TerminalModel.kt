package cn.railalert

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.io.File
import java.util.Locale
import kotlin.math.*

private val Context.preferences by preferencesDataStore("terminal")
data class Cue(val key:String,val phrase:String="",val tone:Boolean=false,val speak:Boolean=false,
    val vibrate:Boolean=false,val chime:Chime=Chime.APPROACH)
class TerminalModel(private val app:Application):AndroidViewModel(app) {
    private val state=MutableStateFlow(Screen(read=Readout(progress=0f)))
    val screen=state.asStateFlow()
    val commands=Channel<Cue>(Channel.BUFFERED)
    private val clock=SimulationClock(SystemClock::elapsedRealtime)
    private val manager=MultiLineEventManager()
    private var selector=ActiveEventSelector()
    private var ledger=AlertLedger()
    private var demo=DemoTrainDataProvider(0)
    private var table:LocalTimetableProvider?=null
    private var catalogIndex:StationIndex?=null
    private var board:StationBoard?=null
    private var stationCode="VNP"
    private val stationKey=stringPreferencesKey("station")
    private var boardJob:Job?=null
    private var boardFailure=""
    private fun loadBoard() {
        boardJob?.cancel()
        sourceNote=""
        board=null
        boardFailure=""
        val code=stationCode
        boardJob=viewModelScope.launch {
            try {
                val (catalog,next)=withContext(Dispatchers.IO){
                    val catalog=catalogIndex?:StationIndex { app.assets.open("rail/$it") }
                    catalog to catalog.load(code)
                }
                catalogIndex=catalog
                board=next
            } catch(e:CancellationException){throw e}
            catch(e:Exception){boardFailure="车站数据无法读取";error(boardFailure)}
        }
    }
    private var schedule=emptyList<TrainEvent>()
    private var lastSecond=-1L
    private val file=File(app.filesDir,"timetable")
    private val prefs=mutableMapOf<String,Int>()
    private var page=Page.HOME
    private var locked=false
    private var confirm=false
    private var events=emptyList<TrainEvent>()
    private var previous=mutableMapOf<String,Phase>()
    private var manualSince=0L
    private var pulse=0L
    private val began=SystemClock.elapsedRealtime()
    private val log=ArrayDeque<String>()
    private val errors=ArrayDeque<String>()
    private var device=emptyList<String>()
    private var sourceNote=""
    private var foreground=false
    private var initialized=false
    private var loading:Job?=null
    private fun setting(k:String)=prefs[k]?:fields.getValue(k).initial
    private fun enabled(k:String)=setting(k)==1
    private fun sim()=setting("source")==0
    private fun record(text:String,error:Boolean=false) {
        val queue=if(error) errors else log
        queue.addFirst(text)
        if(queue.size>60) queue.removeLast()
    }
    init {
        viewModelScope.launch {
            val data=app.preferences.data.catch { record("无法读取设置",true);emit(emptyPreferences()) }.first()
            fields.forEach { (k,f)->data[intPreferencesKey(k)]?.takeIf { it in f.options.indices }?.let { prefs[k]=it } }
            stationCode=data[stationKey]?:"VNP"
            loadBoard()
            reset()
            initialized=true
            if(file.exists()) load { file.readBytes() }
            while(isActive) {
                if(foreground) {
                    val current=table
                    val now=System.currentTimeMillis()/1000.0
                    if(setting("source")==1 && current!=null && now.toLong()!=lastSecond) {
                        val result=withContext(Dispatchers.Default){ current.events(now) }
                        if(table===current) {
                            schedule=result
                            lastSecond=now.toLong()
                        }
                    }
                    tick()
                }
                delay(if(foreground) 100 else 400)
            }
        }
    }
    fun visible(on:Boolean){
        foreground=on
        if(!on && page==Page.DETAIL) page=Page.HOME
    }
    fun devices(lines:List<String>){ device=lines }
    private var message=""
    private var until=0L
    fun error(text:String){
        record(text,true)
        message=text
        until=SystemClock.elapsedRealtime()+3200
    }
    private fun save() {
        val copy=prefs.toMap()
        val code=stationCode
        viewModelScope.launch {
            try { app.preferences.edit { p->p.clear();p[stationKey]=code;copy.forEach { (k,v)->p[intPreferencesKey(k)]=v } } }
            catch(e:java.io.IOException){ record("设置保存失败",true) }
        }
    }
    fun load(importing:Boolean=false,read:()->ByteArray) {
        loading?.cancel()
        val original=board
        sourceNote="正在解析…"
        loading=viewModelScope.launch {
            try {
                val input=withContext(Dispatchers.IO) {
                    val bytes=read()
                    require(bytes.size<=8*1024*1024){"文件超过 8 MiB"}
                    bytes
                }
                if(importing && input.take(128).toByteArray().decodeToString().removePrefix("\uFEFF").trimStart().startsWith("{")){
                    val current=requireNotNull(original){"车站数据尚未加载"}
                    val next=withContext(Dispatchers.Default){
                        current.corrected(input.decodeToString().removePrefix("\uFEFF"),System.currentTimeMillis()/1000)
                    }
                    require(current===board){"车站已切换，请重新导入"}
                    board=next
                    sourceNote="修正版本 ${next.updates.revision} · ${next.updates.entries.size} 趟"
                    if(setting("source")!=3){prefs["source"]=3;reset();save()}
                    return@launch
                }
                val next=withContext(Dispatchers.IO) {
                    val result=LocalTimetableProvider.parse(input,if(importing) System.currentTimeMillis()/1000.0 else file.lastModified()/1000.0)
                    if(importing) {
                        ensureActive()
                        val tmp=File(app.filesDir,"incoming")
                        tmp.writeBytes(input)
                        check(tmp.renameTo(file))
                    }
                    result
                }
                table=next
                schedule=emptyList()
                lastSecond=-1
                sourceNote="已导入 ${next.trips.size} 趟 · 里程单位须为米"
                if(importing) { prefs["source"]=1; save(); reset() }
            } catch(e:CancellationException){ throw e }
            catch(e:Exception) {
                sourceNote="导入失败 · ${e.message?.take(90)?:"文件格式错误"}"
                error(sourceNote)
            }
        }
    }
    private fun reset(){
        clock.reset()
        clock.rate=listOf(.5,1.0,2.0,5.0,10.0)[setting("rate")]
        demo=DemoTrainDataProvider(setting("scene"))
        selector=ActiveEventSelector()
        selector.manual=enabled("follow") || (sim() && setting("scene")==4)
        manualSince=SystemClock.elapsedRealtime()
        ledger=AlertLedger()
        previous.clear()
        events=emptyList()
    }
    fun send(action:Action) {
        if(!initialized) return
        when(action){
            is Action.Station->if(catalogIndex?.stations?.containsKey(action.code)==true){
                stationCode=action.code
                prefs["source"]=3
                loadBoard()
                reset()
                save()
            }
            is Action.Open->if(!locked) page=action.page
            Action.Back->if(confirm) confirm=false else page=if(page in categories && setting("orientation")==1) Page.MENU else Page.HOME
            is Action.Step->if(page==Page.HOME && events.size>1) {
                selector.step(events,action.by)
                manualSince=SystemClock.elapsedRealtime()
            }
            is Action.Change->{
                val k=action.key
                if(locked && k!="unlock") return
                when(k){
                    "unlock"->locked=false
                    "lock"->{ locked=true;page=Page.HOME }
                    "settings"->page=Page.MENU
                    "pause"->if(sim()) clock.paused=!clock.paused
                    "start","reset"->{
                        prefs["source"]=0
                        save()
                        reset()
                        clock.paused=k=="reset"
                        if(k=="start") page=Page.HOME
                    }
                    "erase"->{log.clear();errors.clear()}
                    "clear"->{loading?.cancel();file.delete();table=null;schedule=emptyList();sourceNote="缓存已清除"}
                    "defaults"->confirm=true
                    "confirm"->{prefs.clear();stationCode="VNP";loadBoard();save();confirm=false;clock.paused=false;reset();page=Page.HOME}
                    "play"->{
                        until=0L
                        commands.trySend(Cue(k,chime=Chime.entries[action.index]))
                    }
                    "buzz","import","mic","gps","sensors"->commands.trySend(Cue(k))
                    else->if(k.startsWith("inject")){
                        if(!sim()){prefs["source"]=0;save();reset()}
                        demo.inject(k.last().digitToInt(),clock.sample(),selector.active)
                        record("注入 · ${pages.getValue(Page.DEBUG).find { it.key==k }?.title}")
                    } else {
                        prefs[k]=action.index
                        when(k){
                            "follow"->{selector.manual=enabled(k);manualSince=SystemClock.elapsedRealtime()}
                            "rate"->clock.rate=listOf(.5,1.0,2.0,5.0,10.0)[action.index]
                            "scene","source"->{
                                if(k=="scene") prefs["source"]=0
                                clock.paused=false
                                reset()
                            }
                        }
                        save()
                    }
                }
            }
        }
        tick()
    }
    private fun tick(){
        val wall=SystemClock.elapsedRealtime()
        val now=if(sim()) clock.sample() else System.currentTimeMillis()/1000.0
        val origin=if(sim()) 18*3600+42*60+16 else 8*3600
        fun time(t:Double)=formatTime((t+origin)%86400,true)
        val national=setting("source")==3
        val source=when(setting("source")){0->"SIM";1->"时刻表推算";3->"图定推算";else->"授权源"}
        val issue=when {
            national && board==null->boardFailure.ifEmpty { "加载车站数据" }
            national && catalogIndex?.valid(java.time.LocalDate.now(china))!=true->"超出图定日期"
            setting("source")==2->"未配置授权接口"
            setting("source")==1 && table==null->"未导入时刻表"
            else->""
        }
        val raw=when {
            sim()->demo.events(now)
            issue!=""->emptyList()
            national->board?.events(now).orEmpty()
            else->schedule
        }
        events=manager.candidates(raw,now)
        if(sim() && events.isEmpty() && enabled("loop") && !clock.paused){reset();return}
        val timeout=listOf(0,15,30,60)[setting("return")]
        if(selector.manual && timeout>0 && wall-manualSince>=timeout*1000) selector.manual=false
        val event=selector.select(events,now)
        val lead=listOf(10,20,30,60,120)[setting("lead")]
        val phase=if(issue!="") Phase.UNAVAILABLE else WarningMachine.state(event,now,lead)
        val index=events.indexOf(event)
        val mode=if(selector.manual && index>=0) "MANUAL ${index+1}/${events.size}" else "AUTO"
        val valid=phase !in listOf(Phase.UNAVAILABLE,Phase.DATA_STALE,Phase.IDLE)
        val train=event?.train
        val eta=event?.estimatedArrivalTime
        val delta=if(eta!=null) max(0.0,eta-now) else 0.0
        val range=event?.uncertainty?:0
        val countdown=when {
            !valid || eta==null->"--:--"
            range>0->"${formatTime(delta-range)}–${formatTime(delta+range)}"
            else->formatTime(delta)
        }
        val r=Readout(event?.eventId?:"",train?.trainNumber?:"--",event?.line?.name?:(if(national) board?.station else null)?:phase.caption,
            train?.model?:"--",train?.trainType?:"--",train?.direction?:"--",
            if(valid && event?.remainingDistance!=null) String.format(Locale.ROOT,"%.2f KM",abs(event.remainingDistance)/1000) else "--",
            if(valid && train!=null && event.remainingDistance!=null) "${(train.speedMetersPerSecond*3.6).roundToInt()} KM/H" else "--",
            if(valid && train!=null && !national) kilometer(train.positionMeters) else "--",countdown,time(now),
            if(valid && eta!=null) (if(range>0) "${time(eta-range)}–${time(eta+range)}" else time(eta)) else "--",
            if(national && event!=null) event.dataSource else source,
            if(national) event?.observedAt?.let(::time)?:board?.edition?.toString()?:"--" else event?.let { time(it.updatedAt) }?:"--",
            mode,phase,if(issue!="") issue else event?.reason.orEmpty(),
            event?.right?:true,if(valid) event?.progress else null,locked,sim() && clock.paused)
        val interval=listOf(0,15,30,60)[setting("repeat")]
        var sounded=false
        for(e in events.sortedByDescending { it==event }) {
            val p=WarningMachine.state(e,now,lead)
            val changed=previous.put(e.eventId,p)!=p
            if(changed) record("${r.time}  ${e.train.trainNumber} · ${p.caption}")
            if(!ledger.accept(e.eventId,p,now,interval)) continue
            val pass=p==Phase.PASSED_ESTIMATED || p==Phase.PASSED_CONFIRMED
            if(p==Phase.IDLE || pass && !enabled("passed")) continue
            if(changed && p!=Phase.EXPECTED && enabled("visual") && wall-pulse>1400) pulse=wall
            if(p==Phase.EXPECTED) continue
            record("${r.time}  提醒 · ${e.train.trainNumber} ${p.caption}")
            if(!foreground || sounded) continue
            val speak=enabled("voice") && (setting("frequency")==2 || changed && (setting("frequency")==1 || p==Phase.APPROACHING))
            val phrase=(if(sim()) "模拟" else "时刻表推算")+e.train.trainNumber+e.direction+
                if(p==Phase.APPROACHING) "列车接近" else "列车"+p.caption
            commands.trySend(Cue("alert",phrase,enabled("tone"),speak,changed && enabled("vibrate"),Chime.forState(p)))
            sounded=true
        }
        val info=when(page) {
            Page.SYSTEM->listOf("RailAlert   0.2.0     运行 ${formatTime((wall-began)/1000.0)}","错误日志 · ${errors.size}")+errors
            Page.HAPTIC->listOf("振动硬件 · "+(device.getOrNull(2)?.substringAfter("振动 ")?.substringBefore("   ")?:"检测中"))
            Page.DEVICE->device
            Page.DATA->when(setting("source")){
                3->listOf("图定 ${board?.edition?:"--"}  ·  当前区间 ${events.size} 趟  ·  无联网正晚点",sourceNote,
                    "中国铁路 GTFS · wensimehrp · CC BY 4.0 · 轨迹与时刻经处理")
                1->listOf(sourceNote,"GTFS 沿线距离须用米，默认以终到站为观测点。")
                2->listOf("授权接口未配置")
                else->listOf("模拟场景 · 可在模拟控制中切换")
            }
            Page.DEBUG->listOf("当前 ${r.train}   $source   ${r.time}   更新 ${r.updated}",selector.reason,
                "候选  "+events.joinToString { it.train.trainNumber },"线路  "+events.map { it.line.name }.distinct().joinToString())+device.take(2)+log.take(6)
            else->emptyList()
        }
        state.value=Screen(r,page,prefs+("follow" to if(selector.manual) 1 else 0),info,confirm,pulse,
            if(wall<until) message else "",if(page==Page.DATA) catalogIndex?.stations.orEmpty() else emptyMap(),stationCode)
    }
}
