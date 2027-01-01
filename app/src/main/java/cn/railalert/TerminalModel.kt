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

internal const val OFF_TRACK="附近 120 米内未匹配到可靠铁路轨迹，定位观测已暂停。可切换到车站推算。"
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
    private val etaModel by lazy { EtaResidualModel.load(app) }
    private var stationCode="VNP"
    private val stationKey=stringPreferencesKey("station")
    private var boardJob:Job?=null
    private var boardFailure=""
    private var sync:StationFileProvider?=null
    private var reading:Job?=null
    private var retryAt=0L
    private var failures=0
    private var syncState=""
    private fun stopWatching(){
        reading?.cancel()
        reading=null
        sync=null
        retryAt=0L
        failures=0
        syncState=""
    }
    fun watch(open:()->java.io.InputStream){
        val baseline=board
        if(baseline==null || setting("source")!=2){error("请先选择推算车站");return}
        stopWatching()
        sync=StationFileProvider(baseline,open)
        syncState="正在读取修正文件"
    }
    private fun poll(){
        val provider=sync?:return
        if(reading?.isActive==true || SystemClock.elapsedRealtime()<retryAt) return
        reading=viewModelScope.launch {
            try {
                val version=provider.refresh(provider.revision)
                if(failures>0) notifyUser("文件同步已恢复")
                failures=0
                syncState="版本 $version · 每 30 秒读取一次，未修正的车次沿用图定"
                retryAt=SystemClock.elapsedRealtime()+30_000
            } catch(e:CancellationException){throw e}
            catch(e:Exception){
                if(provider!==sync || !isActive) return@launch
                val wait=provider.retrySeconds(++failures)
                syncState="文件不可用或版本不连续 · ${wait} 秒后重试"
                if(failures==1) error("同步失败，请检查站名和修正版本")
                retryAt=SystemClock.elapsedRealtime()+wait*1000L
            }
        }
    }
    private var locationNote="等待定位 · 请允许精确位置"
    private var locating:Job?=null
    fun observeHere(fix:android.location.Location){
        if(setting("source")!=4) return
        if(!fix.hasAccuracy() || fix.accuracy>50 || SystemClock.elapsedRealtimeNanos()-fix.elapsedRealtimeNanos !in 0L..30_000_000_000L){
            error("定位过期或误差超过 50 米")
            return
        }
        locating?.cancel()
        locationNote="正在匹配铁路轨迹"
        notifyUser(locationNote)
        locating=viewModelScope.launch {
            try {
                val match=withContext(Dispatchers.IO){
                    TrackIndex { app.assets.open("rail/$it") }.locate(fix.latitude,fix.longitude)
                }
                if(match==null && setting("source")==4){
                    locating=null
                    reset()
                    loadBoard()
                    error(OFF_TRACK)
                    return@launch
                }
                if(match==null) return@launch
                if(setting("source")!=4) return@launch
                locating=null
                reset()
                loadBoard(match)
                notifyUser("已固定观测点 · 仅本次运行有效")
            } catch(e:CancellationException){throw e}
            catch(e:Exception){error("无法匹配轨迹")}
        }
    }
    private fun loadBoard(point:TrackPoint?=null) {
        locating?.cancel()
        stopWatching()
        boardJob?.cancel()
        correctionNote=""
        board=null
        networkFailed=false
        boardFailure=""
        autoQuery=0L
        val code=stationCode
        boardJob=viewModelScope.launch {
            try {
                val (catalog,next)=withContext(Dispatchers.IO){
                    val catalog=catalogIndex?:StationIndex { app.assets.open("rail/$it") }
                    val base=catalog.load(point?.code?:code)
                    catalog to if(point==null) base else {
                        val legs=(listOf(base)+point.codes.drop(1).map { catalog.load(it) })
                            .flatMap { it.segments }.filter { it.id+"@"+it.arrive in point.fractions }
                        StationBoard("定位观测",legs,base.edition,point)
                    }
                }
                catalogIndex=catalog
                board=next
            } catch(e:CancellationException){throw e}
            catch(e:Exception){boardFailure="车站数据无法读取";error(boardFailure)}
        }
    }
    private var schedule=emptyList<TrainEvent>()
    private var lastSecond=-1L
    private var lastWidgetPublish=0L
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
    private var correctionNote=""
    private var foreground=false
    private val templates=mutableMapOf<String,String>()
    private data class SettingsSnapshot(val revision:Long,val values:Map<String,Int>,
        val station:String,val words:Map<String,String>)
    private val settingsWrites=Channel<SettingsSnapshot>(Channel.CONFLATED)
    private var settingsRevision=0L
    private var settingsStatus="正在读取设置"
    private var walkthroughComplete=false
    private var guideActive=false
    private var guideStep=0
    private var chineseVoices=listOf("自动")
    private var englishVoices=listOf("自动")
    private var requestPoint=true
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
            for(snapshot in settingsWrites) {
                var saved=false
                for(attempt in 0..2) {
                    try {
                        app.preferences.edit { p->
                            p.clear()
                            p[booleanPreferencesKey("pointModeReady")]=true
                            p[booleanPreferencesKey("numericScaleV1")]=true
                            p[booleanPreferencesKey("walkthroughComplete")]=walkthroughComplete
                            p[stationKey]=snapshot.station
                            snapshot.words.forEach { (k,v)->p[stringPreferencesKey("voice_"+k)]=v }
                            snapshot.values.forEach { (k,v)->p[intPreferencesKey(k)]=v }
                        }
                        saved=true
                        break
                    } catch(e:CancellationException){throw e}
                    catch(_:java.io.IOException){if(attempt<2) delay(250L*(attempt+1))}
                    catch(_:Exception){break}
                }
                if(snapshot.revision==settingsRevision) {
                    settingsStatus=if(saved) "设置已保存" else "设置保存失败，请重新修改重试"
                    if(!saved) error(settingsStatus)
                }
            }
        }
        viewModelScope.launch {
            var readFailed=false
            val data=app.preferences.data.catch {
                readFailed=true
                record("无法读取设置",true)
                emit(emptyPreferences())
            }.first()
            settingsStatus=if(readFailed) "读取设置失败，当前使用默认值" else "已读取本地设置"
            walkthroughComplete=data[booleanPreferencesKey("walkthroughComplete")] ?: false
            if(!walkthroughComplete){page=Page.GUIDE;guideActive=true;guideStep=0}
            templateKeys.forEach { k->data[stringPreferencesKey("voice_"+k)]?.let { templates[k]=it } }
            fields.forEach { (k,f)->data[intPreferencesKey(k)]?.takeIf {
                f.range?.contains(it) ?: (f.optionValues?.contains(it) ?: (it in f.options.indices))
            }?.let { prefs[k]=it } }
            if(data[booleanPreferencesKey("numericScaleV1")]!=true) {
                prefs["level"]=((data[intPreferencesKey("level")]?:4).coerceIn(0,10))*10
                prefs["waveSpeed"]=((data[intPreferencesKey("waveSpeed")]?:5).coerceIn(1,10))*5
            }
            data[intPreferencesKey("effect")]?.takeIf { it in 3..6 }?.let {
                prefs["effect"]=if(it==6) 2 else 0
            }
            if(data[booleanPreferencesKey("pointModeReady")]!=true && setting("source")==3) prefs["source"]=4
            stationCode=data[stationKey]?:"VNP"
            loadBoard()
            reset()
            initialized=true
            if(file.exists()) load { file.readBytes() }
            while(isActive) {
                if(foreground) {
                    if(setting("source")==2) poll()
                    if(setting("source")==4 && requestPoint){
                        locationNote="等待定位 · 请允许精确位置"
                        requestPoint=false
                        commands.trySend(Cue("point"))
                    }
                    if((setting("source")==3 || setting("source")==4 && board?.point!=null) && enabled("online") && board!=null &&
                        setting("feedMode")!=2 && SystemClock.elapsedRealtime()>=autoQuery && SystemClock.elapsedRealtime()>=nextQuery &&
                        query?.isActive!=true && correctionNote.isEmpty()) refreshPublic(true)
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
                delay(if(foreground) 1000 else 400)
            }
        }
    }
    fun visible(on:Boolean){
        foreground=on
        if(!on) reading?.cancel()
        if(!on && page==Page.DETAIL) page=Page.HOME
    }
    fun devices(lines:List<String>){ device=lines }
    fun speechVoices(chinese:List<String>,english:List<String>){
        val nextChinese=chinese.ifEmpty { listOf("无离线中文音色") }
        val nextEnglish=english.ifEmpty { listOf("无离线英文音色") }
        if(chineseVoices==nextChinese && englishVoices==nextEnglish) return
        chineseVoices=nextChinese
        englishVoices=nextEnglish
        tick()
    }
    private var message:Notice?=null
    private var until=0L
    private fun notifyUser(text:String,warning:Boolean=false) {
        val now=SystemClock.elapsedRealtime()
        val next=Notice(text,warning)
        if(message==next && now<until) return
        message=next
        until=now+if(warning) 3800 else 2200
    }
    fun error(text:String){
        if(setting("source")==4 && board?.point==null) locationNote=text
        record(text,true)
        notifyUser(text,true)
    }
    private fun save() {
        settingsStatus="正在保存设置"
        settingsWrites.trySend(SettingsSnapshot(++settingsRevision,prefs.toMap(),stationCode,templates.toMap()))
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
                        (if(current.publicStamp!=null) current.withoutUpdates() else current).corrected(input.decodeToString().removePrefix("\uFEFF"),System.currentTimeMillis()/1000)
                    }
                    require(current===board){"车站已切换，请重新导入"}
                    board=next
                    sourceNote=table?.let { "已缓存 ${it.trips.size} 趟" }.orEmpty()
                    correctionNote="修正版本 ${next.updates.revision} · ${next.updates.entries.size} 趟"
                    notifyUser("已载入修正 · ${next.updates.entries.size} 趟")
                    if(setting("source")!=3){stopWatching();prefs["source"]=3;reset();save()}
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
                if(importing) { stopWatching();prefs["source"]=1; save(); reset();notifyUser("已导入 ${next.trips.size} 趟列车") }
            } catch(e:CancellationException){ throw e }
            catch(e:Exception) {
                record("导入失败 · ${e.message?.take(90)?:"文件格式错误"}",true)
                val detail=e.message.orEmpty().takeIf { it.length<=24 && it.any { c->c in '一'..'龥' } }
                sourceNote="导入失败 · ${detail?:"请检查文件格式"}"
                notifyUser(sourceNote,true)
            }
        }
    }
    private var networkFailures=0
    private var networkFailed=false
    private var nextQuery=0L
    private var query:Job?=null
    private var autoQuery=0L
    private fun refreshPublic(auto:Boolean=false){
        if(setting("feedMode")==2) { if(!auto) error("仅图定模式不读取余票网");return }
        val original=board?:return error("车站尚未加载")
        if(setting("source")==4 && original.point==null) return error("请先定位观测点")
        if(query?.isActive==true || SystemClock.elapsedRealtime()<nextQuery){
            notifyUser("请间隔一分钟刷新",true)
            return
        }
        nextQuery=SystemClock.elapsedRealtime()+60000
        autoQuery=SystemClock.elapsedRealtime()+listOf(300000L,600000L,900000L)[setting("refreshRate")]
        if(!auto) notifyUser("正在读取正晚点")
        query=viewModelScope.launch {
            try {
                val result=withContext(Dispatchers.IO){ PublicDelay.fetch(original) }
                if(original!==board || setting("source")<3) return@launch
                networkFailed=false
                networkFailures=0
                board=result
                correctionNote=""
                if(!auto) notifyUser("已匹配 ${result.updates.entries.size} 趟 · 其余沿用图定")
            } catch(e:CancellationException){ throw e }
            catch(e:Exception){
                if(original===board) {
                    networkFailed=true
                    networkFailures=(networkFailures+1).coerceAtMost(5)
                    autoQuery=SystemClock.elapsedRealtime()+minOf(900000L,60000L shl (networkFailures-1))
                }
                if(original===board && !auto) notifyUser("更新失败或快照过期，保留原数据",true)
            }
        }
    }
    private fun reset(){
        locating?.cancel()
        query?.cancel()
        if(setting("source")!=2) stopWatching()
        clock.reset()
        clock.rate=listOf(.5,1.0,2.0,5.0,10.0)[setting("rate")]
        demo=DemoTrainDataProvider(setting("scene"))
        selector=ActiveEventSelector()
        selector.manual=enabled("follow") || (sim() && setting("scene")==4)
        manualSince=SystemClock.elapsedRealtime()
        ledger=AlertLedger()
        previous.clear()
        audioStages.clear()
        events=emptyList()
    }
    fun send(action:Action) {
        if(!initialized) return
        val oldPage=page
        when(action){
            is Action.Template->{
                if(action.key in templateKeys){
                    templates[action.key]=action.text.take(160)
                    save()
                }
            }
            is Action.Station->if(catalogIndex?.stations?.containsKey(action.code)==true){
                stationCode=action.code
                if(setting("source")!=2) prefs["source"]=3
                loadBoard()
                reset()
                save()
            }
            is Action.Open->if(!locked) page=action.page
            Action.Back->if(guideActive){guideActive=false;page=Page.GUIDE} else if(confirm) confirm=false else if(page in subpages) page=subpageParents.getValue(page) else page=if(page in categories &&
                app.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT) Page.MENU else Page.HOME
            is Action.Step->if(page==Page.HOME && events.size>1) {
                selector.step(events,action.by)
                manualSince=SystemClock.elapsedRealtime()
            }
            is Action.Change->{
                val k=action.key
                if(locked && k!="unlock") return
                when(k){
                    "soundPage"->page=Page.SOUNDS
                    "words"->page=Page.WORDS
                    "alertMore"->page=Page.ALERT_MORE
                    "dataMore"->page=Page.DATA_MORE
                    "guide"->{page=Page.GUIDE;guideActive=true;guideStep=0}
                    "guideStart"->{page=Page.GUIDE;guideActive=true;guideStep=0}
                    "guidePrevious"->guideStep=(guideStep-1).coerceAtLeast(0)
                    "guideNext","guideSkip"->if(k=="guideSkip" || guideStep>=guideSteps.lastIndex){
                        walkthroughComplete=true;guideActive=false;page=Page.HOME;save()
                    } else guideStep++
                    "playAlert"->{commands.trySend(Cue("playAlert",chime=Chime.entries[(setting("previewSound")).coerceIn(0,7)]))}
                    "unlock"->locked=false
                    "lock"->{ locked=true;page=Page.HOME }
                    "settings"->page=Page.MENU
                    "pause"->if(sim()) clock.paused=!clock.paused else notifyUser("仅模拟模式支持暂停",true)
                    "start","reset"->{
                        prefs["source"]=0
                        save()
                        reset()
                        clock.paused=k=="reset"
                        if(k=="start") page=Page.HOME
                    }
                    "erase"->{log.clear();errors.clear();notifyUser("已清空日志")}
                    "clear"->{
                        loading?.cancel()
                        if(file.exists() && !file.delete()) error("缓存未能清除，请重试")
                        else {table=null;schedule=emptyList();sourceNote="";notifyUser("已清除本地缓存")}
                    }
                    "defaults"->confirm=true
                    "confirm"->{prefs.clear();templates.clear();requestPoint=true;stationCode="VNP";loadBoard();save();confirm=false;clock.paused=false;reset();page=Page.HOME}
                    "play"->{
                        until=0L
                        commands.trySend(Cue(k,chime=Chime.entries[action.index]))
                    }
                    "point"->{
                        notifyUser("正在获取手机位置")
                        commands.trySend(Cue("point"))
                    }

                    "public"->refreshPublic()
                    "feedMode"->{prefs[k]=action.index
                        if(action.index==2){query?.cancel();loadBoard(board?.point)}
                        else autoQuery=0
                        save()}
                    "refreshRate"->{prefs[k]=action.index;autoQuery=0;save()}
                    "online"->{prefs[k]=action.index;save();if(action.index==0) query?.cancel() else autoQuery=0}
                    "unwatch"->{stopWatching();notifyUser("已停止文件同步")}
                    "retry"->{retryAt=0L;poll()}
                    "watch","buzz","import","mic","gps","sensors","speechPacks","speechSettings","moreVoices"->commands.trySend(Cue(k))
                    else->if(k.startsWith("inject")){
                        if(!sim()){prefs["source"]=0;save();reset()}
                        demo.inject(k.last().digitToInt(),clock.sample(),selector.active)
                        record("注入 · ${pages.getValue(Page.DEBUG).find { it.key==k }?.title}")
                    } else {
                        prefs[k]=action.index
                        when(k){
                            "alertMode","lead","timeLead"->audioStages.clear()
                            else->if(k.startsWith("stage") || k.startsWith("timeStage")) audioStages.clear()
                        }
                        when(k){
                            "follow"->{selector.manual=enabled(k);manualSince=SystemClock.elapsedRealtime()}
                            "rate"->clock.rate=listOf(.5,1.0,2.0,5.0,10.0)[action.index]
                            "scene","source"->{
                                if(k=="scene") prefs["source"]=0
                                if(k=="source"){
                                    requestPoint=true
                                    if(board?.point!=null || boardJob?.isActive==true) loadBoard()
                                }
                                clock.paused=false
                                reset()
                            }
                        }
                        save()
                    }
                }
            }
        }
        if(page!=oldPage) {
            until=0L
            if(page==Page.HOME && setting("source")==4 && board?.point==null && locationNote==OFF_TRACK)
                notifyUser(OFF_TRACK,true)
        }
        if(action is Action.Change && action.key=="lock") notifyUser("长按右下角上下行按钮解锁")
        tick()
    }
    private val modelCache=linkedMapOf<ModelKey,Pair<Long,ModelRecord?>>()
    private var modelQuery:Job?=null
    private var modelNext=0L
    private fun lookupModel(key:ModelKey,event:TrainEvent){
        val now=SystemClock.elapsedRealtime()
        if(modelQuery?.isActive==true || now<modelNext) return
        val cached=modelCache[key]
        if(cached!=null && now-cached.first<(if(cached.second==null) 300000L else 21600000L)) return
        modelNext=now+2000
        val leg=board?.segments?.firstOrNull {
            event.eventId=="${it.id}@${event.serviceDate}-${it.arrive}"
        }
        val station=leg?.to?.let { name->catalogIndex?.stations?.entries?.singleOrNull { it.value==name }?.key }
        val stationDay=leg?.let {
            runCatching {
                java.time.LocalDate.parse(event.serviceDate,java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
                    .plusDays(Math.floorDiv(it.arrive,86400).toLong())
                    .format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
            }.getOrNull()
        }
        modelQuery=viewModelScope.launch {
            val record=try { withContext(Dispatchers.IO){
                val trainDetail=runCatching { TrainDetailModels.fetch(key) }.getOrNull()
                if(trainDetail!=null && !trainDetail.reference) return@withContext trainDetail
                val official=if(station!=null && stationDay!=null)
                    runCatching { StationModels.fetch(key,station,stationDay) }.getOrNull() else null
                if(official!=null && !official.reference) return@withContext official
                val recorded=TrainModels.fetchWithFallback(key)
                if(recorded!=null && !recorded.reference) return@withContext recorded
                if(trainDetail!=null) return@withContext trainDetail
                if(official!=null) return@withContext official
                if(leg!=null){
                    val from=catalogIndex?.stations?.entries?.singleOrNull { it.value==leg.from }?.key
                    if(from!=null){
                        val day=java.time.LocalDate.parse(key.day).plusDays(Math.floorDiv(leg.depart,86400).toLong())
                            .format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
                        val prior=runCatching { StationModels.fetch(key,from,day) }.getOrNull()
                        if(prior!=null) return@withContext prior
                    }
                }
                recorded
            } }
                catch(e:CancellationException){throw e}
                catch(_:Exception){null}
            if(modelCache.size>=128) modelCache.remove(modelCache.keys.first())
            modelCache[key]=SystemClock.elapsedRealtime() to record
        }
    }
    private fun soundFor(key:String):Chime? {
        val field=when(key){"60","30","15","5"->"sound"+key
            "T60","T30","T15","T5"->"timeSound"+key.drop(1)
            "Pass","Fault"->"sound"+key
            else->return Chime.APPROACH}
        val index=setting(field)-1
        return Chime.entries.getOrNull(index)
    }
    private fun spoken(key:String,e:TrainEvent,now:Double):String {
        val english=setting("speechLanguage")==1
        val text=if(english) when(key) {
            "Pass"->"Train {车次}, {方向}, is estimated to have passed."
            "Fault"->"The position estimate for train {车次} is unavailable."
            "Approach"->"Train {车次}, {方向}, is approaching. Estimated pass in {倒计时}."
            "60","T60"->"Train {车次}, {方向}, entered the warning range. Estimated pass in {倒计时}."
            "30","T30"->"Train {车次}, {方向}, is approaching. Estimated pass in {倒计时}."
            "15","T15"->"Train {车次}, {方向}, is getting close. Estimated pass in {倒计时}."
            "5","T5"->"Train {车次}, {方向}, is very close. Estimated pass in {倒计时}."
            else->"Train {车次}, {方向}, is approaching. Estimated pass in {倒计时}."
        } else templates[key]?.takeIf { it.isNotBlank() }?:defaultTemplate(key)
        val number=if(english) e.train.trainNumber.map { c->
            when(c){'0'->"zero";'1'->"one";'2'->"two";'3'->"three";'4'->"four";
                '5'->"five";'6'->"six";'7'->"seven";'8'->"eight";'9'->"nine";else->c.toString()}
        }.joinToString(" ") else spokenTrainNumber(e.train.trainNumber)
        val direction=if(english) when(e.direction){"上行"->"upbound";"下行"->"downbound";else->""} else e.direction
        val remaining=(e.estimatedArrivalTime?:now)-now
        val countdown=if(english) englishDuration(remaining) else formatTime(remaining)
        val expanded=text.replace("{车次}",number)
            .replace("{方向}",direction.takeIf { it in listOf("上行","下行","upbound","downbound") }?:"")
            .replace("{倒计时}",countdown)
        val prefix=if(english) { if(sim()) "Simulation. " else "Estimate. " }
            else if(sim()) "模拟，" else "推算，"
        return prefix+expanded
    }
    private fun englishDuration(seconds:Double):String {
        val total=ceil(seconds.coerceAtLeast(0.0)).toInt()
        val minutes=total/60
        val remainder=total%60
        return when {
            minutes==0->"$remainder ${if(remainder==1) "second" else "seconds"}"
            remainder==0->"$minutes ${if(minutes==1) "minute" else "minutes"}"
            else->"$minutes ${if(minutes==1) "minute" else "minutes"} and $remainder ${if(remainder==1) "second" else "seconds"}"
        }
    }
    private val audioStages=mutableMapOf<String,MutableSet<Chime>>()
    private fun tick(){
        val wall=SystemClock.elapsedRealtime()
        val now=if(sim()) clock.sample() else System.currentTimeMillis()/1000.0
        val origin=if(sim()) 18*3600+42*60+16 else 8*3600
        fun time(t:Double)=formatTime((t+origin)%86400,true)
        val watching=setting("source")==2
        val national=watching || setting("source")>=3
        val source=when(setting("source")){0->"SIM";1->"时刻表推算";3,4->"图定推算";else->"文件同步"}
        val issue=when {
            national && board==null->boardFailure.ifEmpty { "加载车站数据" }
            national && catalogIndex?.valid(java.time.LocalDate.now(china))!=true->"超出图定日期"
            setting("source")==4 && board?.point==null->"等待定位观测点"
            watching && sync==null->"尚未选择修正文件"
            watching && failures>0->"修正同步中断"
            watching && sync?.revision==0L->"等待读取修正"
            setting("source")==1 && table==null->"未导入时刻表"
            else->""
        }
        val raw=when {
            sim()->demo.events(now)
            issue!=""->emptyList()
            watching->sync?.events(now).orEmpty()
            national->board?.events(now).orEmpty()
            else->schedule
        }
        val selected=if(national && !watching && setting("feedMode")==1)
            raw.filter { it.qualityState==Quality.DELAY_ADJUSTED && it.dataSource=="余票网推算" }
            else raw
        val withEtaCorrection=if(sim()) selected else etaModel?.let { model -> selected.map { event ->
            val correction=model.correction(event,now)
            if(correction==0.0 || event.estimatedArrivalTime==null) event else event.copy(
                estimatedArrivalTime=event.estimatedArrivalTime+correction,
                basis=event.basis+" · ETA轻量模型")
        } }?:selected
        events=manager.candidates(withEtaCorrection,now)
        if(sim() && events.isEmpty() && enabled("loop") && !clock.paused){reset();return}
        val timeout=listOf(0,15,30,60)[setting("return")]
        if(selector.manual && timeout>0 && wall-manualSince>=timeout*1000) selector.manual=false
        val event=selector.select(events,now)
        val warningMode=if(setting("alertMode")==1) WarningMode.TIME else WarningMode.DISTANCE
        val distanceLead=DistanceWarning.range(setting("lead"))
        val timeLead=listOf(10,20,30,60,120)[setting("timeLead")].toDouble()
        val phase=if(issue!="") Phase.UNAVAILABLE else WarningMachine.state(event,now,warningMode,distanceLead,timeLead)
        val index=events.indexOf(event)
        val mode=if(selector.manual && index>=0) "MANUAL ${index+1}/${events.size}" else "AUTO"
        val valid=phase !in listOf(Phase.UNAVAILABLE,Phase.DATA_STALE,Phase.IDLE)
        val train=event?.train
        val missingOrCoach=train?.model=="--" || train?.model?.matches(Regex("25[A-Z][A-Z0-9-]*"))==true
        val modelKey=if(national && event!=null && event.serviceDate.isNotBlank() &&
            enabled("showModel") && enabled("online") && missingOrCoach)
            runCatching { ModelKey(train.trainNumber,java.time.LocalDate.parse(event.serviceDate,
                java.time.format.DateTimeFormatter.BASIC_ISO_DATE).toString()) }.getOrNull() else null
        if(foreground && modelKey!=null && event!=null) lookupModel(modelKey,event)
        val modelRecord=if(enabled("online")) modelKey?.let { modelCache[it]?.second } else null
        val rawSpeed=event?.train?.speedMetersPerSecond?.takeIf { it.isFinite() && it>=0 }
        val fallbackSpeed=when {
            event?.train?.trainNumber?.startsWith("G")==true -> 45.0
            event?.train?.trainNumber?.startsWith("D")==true || event?.train?.trainNumber?.startsWith("C")==true -> 32.0
            event?.train?.trainNumber?.startsWith("Z")==true || event?.train?.trainNumber?.startsWith("T")==true -> 23.0
            else -> 14.0
        }
        val progress=event?.progress?:event?.timeProgress
        val baseDistance=event?.remainingDistance ?: event?.initialDistance?.let { initial->
            if(progress!=null) initial*(1-progress.coerceIn(0f,1f)) else initial
        }
        val etaFromData=event?.estimatedArrivalTime ?: event?.planned
        val etaEstimated=etaFromData==null && baseDistance!=null
        val eta=etaFromData ?: baseDistance?.let { now+abs(it)/(rawSpeed?.takeIf { s->s>0.5 }?:fallbackSpeed) }
        val effectiveDistance=baseDistance ?: eta?.let { end->
            rawSpeed?.takeIf { it>0.5 }?.let { (end-now).coerceAtLeast(0.0)*it }
        }
        val distanceEstimated=event?.remainingDistance==null && effectiveDistance!=null
        val shownSpeed=rawSpeed?:if(eta!=null && effectiveDistance!=null && eta>now)
            effectiveDistance/(eta-now) else fallbackSpeed
        val speedEstimated=rawSpeed==null
        val delta=if(eta!=null) max(0.0,eta-now) else 0.0
        val range=event?.uncertainty?:0
        val countdown=when {
            eta==null->"--:--"
            range>0->"${if(etaEstimated) "约 " else ""}${formatTime(delta-range)}–${formatTime(delta+range)}"
            else->(if(etaEstimated) "约 " else "")+formatTime(delta)
        }
        val adjustment=when {
            !valid -> "--"
            event?.qualityState!=Quality.DELAY_ADJUSTED -> "未修正"
            event.planned==null || eta==null -> "无基准"
            else -> {
                val seconds=(eta-event.planned).roundToInt()
                when {
                    seconds==0 -> "正点"
                    else -> (if(seconds>0) "晚 " else "早 ")+formatTime(abs(seconds.toDouble()))
                }
            }
        }
        val note=when {
            issue!="" -> if(setting("source")==4 && board?.point==null) locationNote else issue
            !valid -> event?.reason?.ifEmpty { phase.caption }?:"当前无匹配班次"
            sim() -> if(clock.paused) "模拟暂停" else "模拟运行"
            national && !watching && networkFailed -> "联网失败 · 保留原数据"
            event?.observedAt!=null -> "观测于 "+time(event.observedAt)
            national -> "图定版本 "+board?.edition
            else -> "本地时刻表"
        }
        val r=Readout(event?.eventId?:"",train?.trainNumber?:"--",event?.line?.name?:"--",
            if(enabled("showModel")) displayModelLabel(modelRecord,train?.model) else "--",train?.trainType?:"--",train?.direction?:"--",
            effectiveDistance?.let { (if(distanceEstimated) "估算 " else "")+String.format(Locale.ROOT,"%.2f KM",abs(it)/1000) }?:"--",
            shownSpeed.takeIf { train!=null && it.isFinite() && it>=0 }?.let { (if(speedEstimated) "估算 " else "")+"${(it*3.6).roundToInt()} KM/H" }?:"--",
            (if(national) event?.marker?:train?.positionMeters else train?.positionMeters)?.takeIf { it.isFinite() }?.let {
                (if(event?.markerEstimated==true || national && event?.marker==null) "估算 " else "")+kilometer(it)
            }?:"--",countdown,time(now),
            if(eta!=null) (if(range>0) "${time(eta-range)}–${time(eta+range)}" else time(eta)) else "--",
            if(national && event!=null) event.dataSource else source,
            if(national) event?.observedAt?.let(::time)?:board?.edition?.toString()?:"--" else event?.let { time(it.updatedAt) }?:"--",
            mode,phase,if(issue!="") issue else event?.reason.orEmpty(),
            event?.right?:true,if(valid) event?.progress else null,locked,sim() && clock.paused,event?.basis.orEmpty(),event?.section.orEmpty()+(modelRecord?.let {
                " · ${it.source}"+(when {
                    it.source in setOf("12306 交路车体","12306 车次编组")->" · 车厢编组"
                    it.reference->" · 时刻表参考"
                    else->" · ${displayTrainModel(it.identifier)} · ${it.date}"
                })
            }?:""),
            planned=if(sim()) time(now) else event?.planned?.let(::time)?:"--",
            adjustment=if(sim()) "${clock.rate} ×" else adjustment,
            candidates=if(index>=0) "${index+1} / ${events.size}" else "0 / ${events.size}",
            atStation=national && event?.atPoint==false,dataNote=note,
            warningBar=if(valid) when(warningMode){
                WarningMode.DISTANCE->DistanceWarning.progress(event,distanceLead)
                WarningMode.TIME->DistanceWarning.timeProgress(event,now,timeLead)
            } else null,
            window=if(valid) event?.arrivalWindow?.let { "${time(it.earliest)}–${time(it.latest)}" }.orEmpty() else "")
        val interval=listOf(0,15,30,60)[setting("repeat")]
        var sounded=false
        audioStages.keys.retainAll(events.map { it.eventId }.toSet())
        for(e in events.sortedByDescending { it==event }) {
            if(setting("alertScope")==1 && e!=event) continue
            val p=WarningMachine.state(e,now,warningMode,distanceLead,timeLead)
            val stage=if(p==Phase.EXPECTED || p==Phase.APPROACHING)
                when(warningMode){
                    WarningMode.DISTANCE->DistanceWarning.stage(e,distanceLead)
                    WarningMode.TIME->DistanceWarning.timeStage(e,now,timeLead)
                } else null
            val stageEnabled=when(stage){
                Chime.EARLY->enabled(if(warningMode==WarningMode.TIME) "timeStage60" else "stage60")
                Chime.SOON->enabled(if(warningMode==WarningMode.TIME) "timeStage30" else "stage30")
                Chime.NEAR->enabled(if(warningMode==WarningMode.TIME) "timeStage15" else "stage15")
                Chime.IMMINENT->enabled(if(warningMode==WarningMode.TIME) "timeStage5" else "stage5")
                else->false
            }
            val stageChanged=stage!=null && audioStages.getOrPut(e.eventId){mutableSetOf()}.add(stage) && stageEnabled
            val stageKey=when(stage){
                Chime.EARLY->if(warningMode==WarningMode.TIME) "T60" else "60"
                Chime.SOON->if(warningMode==WarningMode.TIME) "T30" else "30"
                Chime.NEAR->if(warningMode==WarningMode.TIME) "T15" else "15"
                Chime.IMMINENT->if(warningMode==WarningMode.TIME) "T5" else "5"
                else->""
            }
            val accepted=ledger.accept(e.eventId,p,now,interval)
            if(stageChanged && (!accepted || p==Phase.EXPECTED) && foreground && !sounded){
                val sound=soundFor(stageKey)
                val voice=enabled("voice") && enabled("voiceRule"+stageKey) && setting("frequency")==2
                if(sound!=null && enabled("tone") || voice){
                    commands.trySend(Cue("alert",spoken(stageKey,e,now),sound!=null && enabled("tone"),voice,
                        false,sound?:Chime.APPROACH))
                    sounded=true
                }
            }
            val changed=previous.put(e.eventId,p)!=p
            if(changed) record("${r.time}  ${e.train.trainNumber} · ${p.caption}")
            if(!accepted) continue
            val pass=p==Phase.PASSED_ESTIMATED || p==Phase.PASSED_CONFIRMED
            if(p==Phase.IDLE || pass && !enabled("passed") ||
                p in listOf(Phase.DATA_STALE,Phase.UNAVAILABLE) && !enabled("faultAlert")) continue
            if(changed && p!=Phase.EXPECTED && enabled("visual") && wall-pulse>1800) pulse=wall
            if(p==Phase.EXPECTED) continue
            record("${r.time}  提醒 · ${e.train.trainNumber} ${p.caption}")
            if(!foreground || sounded) continue
            val speak=enabled("voice") && (setting("frequency")==2 || changed && (setting("frequency")==1 || p==Phase.APPROACHING))
            val key=when {
                stageChanged -> stageKey
                pass -> "Pass"
                p==Phase.DATA_STALE || p==Phase.UNAVAILABLE -> "Fault"
                else -> "Approach"
            }
            val sound=soundFor(key)
            commands.trySend(Cue("alert",spoken(key,e,now),enabled("tone") && sound!=null,speak && enabled("voiceRule"+key),
                changed && enabled("vibrate"),sound?:Chime.APPROACH))
            sounded=true
        }
        val info=when(page) {
            Page.SYSTEM->listOf("RailAlert   0.9.2-alpha",settingsStatus)
            Page.HAPTIC->listOf("振动硬件 · "+(device.getOrNull(2)?.substringAfter("振动 ")?.substringBefore("   ")?:"检测中"))
            Page.DEVICE->device
            Page.DATA,Page.DATA_MORE->when(setting("source")){
                3,4->listOf(if(networkFailed) "联网失败 · 保留原数据" else if(setting("source")==3) "观测点 · 车站" else if(board?.point!=null) "已固定观测点 · 移动后请重新定位" else locationNote, "图定 ${board?.edition?:"--"}  ·  当前区间 ${events.size} 趟",board?.publicStamp?.let {
                    val fresh=board?.updates?.entries?.values?.count { a->now-a.observed in -30.0..900.0 }
                    val status=if(now-it>900) "已过期" else "有效 $fresh 趟"
                    "余票网 · ${time(it.toDouble())} · $status · 未匹配沿用图定"
                }?:correctionNote.ifEmpty { "暂无有效联网修正 · 使用图定" },
                    "中国铁路 GTFS · wensimehrp · CC BY 4.0 · 轨迹与时刻经处理")
                1->listOf(sourceNote,"GTFS 沿线距离须用米，默认以终到站为观测点。")
                2->listOf(syncState.ifEmpty { "选择与本站匹配的授权 JSON 修正文件，仅在前台读取。" },
                    "切换车站、数据源或重启会停止同步。仅接收推算修正，无实测确认。")
                else->listOf("模拟场景 · 可在模拟控制中切换")
            }
            Page.DEBUG->listOf("当前 ${r.train}   $source   ${r.time}   更新 ${r.updated}",selector.reason,
                "候选  "+events.joinToString { it.train.trainNumber },"线路  "+events.map { it.line.name }.distinct().joinToString())+device.take(2)+log.take(6)
            else->emptyList()
        }
        state.value=Screen(r,page,prefs+("follow" to if(selector.manual) 1 else 0),info,confirm,pulse,
            if(wall<until) message else null,if(page==Page.DATA) catalogIndex?.stations.orEmpty() else emptyMap(),stationCode,
            sync!=null,failures>0,templates.toMap(),guideActive,guideStep,chineseVoices,englishVoices)
        if(lastWidgetPublish==0L || wall-lastWidgetPublish>=5_000L) {
            RailAlertWidget.publish(app,r)
            lastWidgetPublish=wall
        }
    }
}
