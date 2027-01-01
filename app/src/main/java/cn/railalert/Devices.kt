package cn.railalert

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.hardware.*
import android.location.*
import android.media.*
import android.net.*
import android.os.*
import android.speech.tts.*
import kotlinx.coroutines.*
import java.util.Locale
import kotlin.math.*

fun Context.allowed(permission:String)=checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED

class LocationService:Service(),LocationListener {
    companion object {
        var active=false
        var status="未启动"
        var fix:Location?=null
    }
    private val manager by lazy { getSystemService(LocationManager::class.java) }
    override fun onBind(intent:Intent?)=null
    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(!allowed(Manifest.permission.ACCESS_FINE_LOCATION)){stopSelf();return START_NOT_STICKY}
        val nm=getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("location","手机持续定位",NotificationManager.IMPORTANCE_LOW))
        val pending=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        try {
            startForeground(5,Notification.Builder(this,"location").setContentTitle("RailAlert · 手机定位中")
                .setContentText("请在设置的设备页停止采集").setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentIntent(pending).setOngoing(true).build())
            active=true
            status=if(manager.isProviderEnabled("gps")) "等待 GNSS" else "系统定位关闭"
            manager.requestLocationUpdates("gps",1500,0f,this)
        } catch(e:RuntimeException){ status="持续定位受限";stopSelf() }
        return START_NOT_STICKY
    }
    override fun onLocationChanged(location:Location){fix=location;status="手机 GNSS"}
    override fun onProviderDisabled(provider:String){fix=null;status="系统定位关闭"}
    override fun onProviderEnabled(provider:String){status="等待 GNSS"}
    @Deprecated("Legacy provider callback")
    override fun onStatusChanged(provider:String,status:Int,extras:Bundle?) {}
    override fun onDestroy(){
        manager.removeUpdates(this)
        active=false
        fix=null
        if(status!="持续定位受限") status="已停止"
        super.onDestroy()
    }
}

class Devices(private val ctx:Context,private val error:(String)->Unit,
    private val voiceChoices:(List<String>,List<String>)->Unit):SensorEventListener {
    private val sm=ctx.getSystemService(SensorManager::class.java)
    private val vibrator=ctx.getSystemService(Vibrator::class.java)
    private val am=ctx.getSystemService(AudioManager::class.java)
    private val nm=ctx.getSystemService(NotificationManager::class.java)
    private val attr=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private var player:AudioTrack?=null
    private val handler=Handler(Looper.getMainLooper())
    private val voiceScope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var tts:TextToSpeech?=null
    private var ready=false
    private var pendingSpeech:(()->Unit)?=null
    private var voiceProbeStarted=false
    @Volatile private var voiceProbeComplete=false
    @Volatile private var reloadEngineOnResume=false
    private val sounds=mutableMapOf<Chime,ShortArray>()
    private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attr).setOnAudioFocusChangeListener { if(it<0) stopSound() }.build()
    private val release=Runnable { stopSound() }
    private var sensors=false
    private val values=mutableMapOf<Int,String>()
    private val types=mapOf(1 to "加速度 m/s²",4 to "角速度 rad/s",2 to "磁场 μT")
    private var mic:Job?=null
    @Volatile private var level="关闭"
    fun prepareSpeech(){
        if(tts!=null) { refreshSpeechVoices(); return }
        voiceChoices(listOf("正在读取中文音色"),listOf("正在读取英文音色"))
        if(!voiceProbeStarted){
            voiceProbeStarted=true
            var attempts=0
            val probe=object:Runnable {
                override fun run(){
                    val engine=tts?:return
                    voiceScope.launch {
                        val available=runCatching { engine.voices?.toList().orEmpty() }.getOrNull().orEmpty()
                        if(available.isNotEmpty()) handler.post { publishVoiceChoices(available) }
                    }
                    attempts++
                    if(attempts<20 && !voiceProbeComplete) handler.postDelayed(this,1000)
                }
            }
            handler.postDelayed(probe,500)
            handler.postDelayed({
                if(!voiceProbeComplete){
                    voiceProbeComplete=true
                    voiceChoices(listOf("暂不可用 · 检查系统语音"),listOf("暂不可用 · 检查系统语音"))
                }
            },12_000)
        }
        tts=TextToSpeech(ctx.applicationContext){ code->handler.post {
            val engine=tts?:return@post
            val available=engine.voices?.toList().orEmpty()
            publishVoiceChoices(available)
            val defaultChinese=offlineVoices(available,"zh").firstOrNull()
                ?:matchingVoices(available,"zh").firstOrNull()
            ready=code==TextToSpeech.SUCCESS && (defaultChinese!=null || matchingVoices(available,"en").isNotEmpty())
            if(defaultChinese!=null){engine.voice=defaultChinese;engine.setAudioAttributes(attr)}
            pendingSpeech?.invoke()
            pendingSpeech=null
        } }
    }
    fun refreshSpeechVoices(){
        if(reloadEngineOnResume){
            reloadEngineOnResume=false
            tts?.shutdown()
            tts=null
            ready=false
            voiceProbeStarted=false
            voiceProbeComplete=false
            prepareSpeech()
            return
        }
        val engine=tts ?: return
        val available=runCatching { engine.voices?.toList().orEmpty() }.getOrNull().orEmpty()
        if(available.isEmpty()) return
        publishVoiceChoices(available)
        val chinese=offlineVoices(available,"zh").firstOrNull()?:matchingVoices(available,"zh").firstOrNull()
        ready=chinese!=null || matchingVoices(available,"en").isNotEmpty()
        if(chinese!=null){
            engine.voice=chinese
            engine.setAudioAttributes(attr)
        }
    }
    fun openSpeechPackManager(){
        val intent=Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
        reloadEngineOnResume=true
        runCatching { ctx.startActivity(intent) }
            .onFailure { error("无法打开系统语音包管理") }
    }
    fun openSpeechEngineSettings(){
        reloadEngineOnResume=true
        runCatching { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
            .onFailure { error("无法打开系统语音设置") }
    }
    fun openMoreSpeechVoices(){
        reloadEngineOnResume=true
        val market=Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id=com.labsii.voices"))
            .setPackage("com.android.vending")
        runCatching { ctx.startActivity(market) }.onFailure {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=com.labsii.voices"))) }
                .onFailure { error("无法打开语音引擎商店页面") }
        }
    }
    private fun matchingVoices(all:List<Voice>,language:String)=all.filter {
        if(language=="zh") it.locale.language in setOf("zh","cmn") else it.locale.language==language
    }.sortedWith(compareBy<Voice>({if(it.isNetworkConnectionRequired) 1 else 0},{
        when {
            language=="zh" && it.locale.country=="CN"->0
            language=="zh" && it.locale.script=="Hans"->1
            language=="en" && it.locale.country=="US"->0
            language=="en" && it.locale.country=="GB"->1
            else->2
        }
    },{it.name}))
    private fun offlineVoices(all:List<Voice>,language:String)=
        matchingVoices(all,language).filterNot { it.isNetworkConnectionRequired }
    private fun publishVoiceChoices(all:List<Voice>){
        if(all.isNotEmpty()) voiceProbeComplete=true
        fun labels(language:String,items:List<Voice>)=if(items.isEmpty()) listOf("无可用${if(language=="zh") "中文" else "英文"}音色")
            else listOf("自动")+items.mapIndexed { i,v->
                "音色 ${i+1} · ${v.locale.getDisplayName(Locale.SIMPLIFIED_CHINESE)}${if(v.isNetworkConnectionRequired) " · 联网" else ""}"
            }
        voiceChoices(labels("zh",matchingVoices(all,"zh")),labels("en",matchingVoices(all,"en")))
    }
    fun stopSound(){
        pendingSpeech=null
        handler.removeCallbacksAndMessages(null)
        player?.release()
        player=null
        tts?.stop()
        am.abandonAudioFocusRequest(focus)
    }
    fun alert(c:Cue,s:Screen) {
        val testing=c.key=="play" || c.key=="playAlert" || c.key=="buzz"
        if(nm.currentInterruptionFilter!=NotificationManager.INTERRUPTION_FILTER_ALL ||
            am.ringerMode==AudioManager.RINGER_MODE_SILENT) {
            if(testing) error("系统静音或勿扰开启")
            return
        }
        if(c.key=="buzz" && !vibrator.hasVibrator()) error("此设备不支持振动")
        if((c.vibrate || c.key=="buzz") && vibrator.hasVibrator()) {
            val wave=HapticWave.build(s.value("pattern"),s.value("buzzDuration"),
                s.value("buzzGap"),s.value("buzzStrength"))
            if(vibrator.hasAmplitudeControl()){
                vibrator.vibrate(VibrationEffect.createWaveform(wave.times,wave.amplitudes,-1),attr)
            } else vibrator.vibrate(VibrationEffect.createWaveform(wave.times,-1),attr)
        }
        val volume=s.value("level")/100f
        val voice=c.speak || c.key=="play" && s.value("voice")==1
        val tone=c.tone || c.key=="playAlert" || c.key=="play" && s.value("tone")==1
        if(volume==0f || (!tone && !voice) || am.ringerMode!=AudioManager.RINGER_MODE_NORMAL) {
            if(c.key=="play" || c.key=="playAlert") error(when {
                volume==0f->"应用内音量为零"
                !tone && !voice->"请先开启提示音或语音"
                else->"系统处于振动模式"
            })
            return
        }
        stopSound()
        if(am.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            if(testing) error("暂时无法获得音频焦点")
            return
        }
        var duration=0L
        if(tone) {
            val pcm=sounds.getOrPut(c.chime){
                ctx.assets.open("chimes/${c.chime.asset}.pcm").use { stream->
                    val bytes=stream.readBytes()
                    require(bytes.size%2==0)
                    val buf=java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    ShortArray(bytes.size/2) {buf.short}
                }
            }
            duration=pcm.size*1000L/Chime.RATE
            player=AudioTrack.Builder().setAudioAttributes(attr).setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Chime.RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(pcm.size*2)
                .setTransferMode(AudioTrack.MODE_STATIC).build().apply {write(pcm,0,pcm.size);setVolume(volume);play()}
        }
        if(voice) handler.postDelayed({
            val phrase=c.phrase.ifBlank {
                if(s.value("speechLanguage")==1) when(c.chime){
                    Chime.APPROACH->"Simulation. Train G one two three, upbound, is approaching."
                    Chime.PASS->"Simulation. Train G one two three, upbound, is estimated to have passed."
                    Chime.UNKNOWN->"Simulation data is unavailable."
                    else->"RailAlert voice test."
                } else when(c.chime){
                    Chime.APPROACH->"模拟上行列车接近"
                    Chime.PASS->"模拟列车预计已经过"
                    Chime.UNKNOWN->"模拟数据已过期，无法继续估算"
                    else->"模拟提示"
                }
            }
            pendingSpeech={
                val chinese=s.value("speechLanguage")==0
                val language=if(chinese) "zh" else "en"
                val available=matchingVoices(tts?.voices?.toList().orEmpty(),language)
                val selection=s.value(if(chinese) "voiceCn" else "voiceEn")
                val chosen=if(selection==0) available.firstOrNull() else available.getOrNull(selection-1)?:available.firstOrNull()
                if(chosen==null) error(if(chinese) "缺少离线中文语音包" else "缺少离线英文语音包")
                else if(am.ringerMode==AudioManager.RINGER_MODE_NORMAL &&
                    nm.currentInterruptionFilter==NotificationManager.INTERRUPTION_FILTER_ALL)
                    tts?.apply {
                        this.voice=chosen
                        setSpeechRate(s.value("speechRate").coerceIn(60,160)/100f)
                        setPitch(s.value("speechPitch").coerceIn(80,120)/100f)
                        speak(phrase,TextToSpeech.QUEUE_FLUSH,
                            Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME,volume) },"rail")
                    }
            }
            if(tts==null) prepareSpeech()
            else if(ready) {
                pendingSpeech?.invoke()
                pendingSpeech=null
            } else {
                error("中文语音引擎尚未就绪")
            }
        },if(tone) duration+70 else 0L)
        handler.postDelayed(release,duration+if(voice) 7000L else 150L)
    }
    override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int){}
    override fun onSensorChanged(e:SensorEvent) {
        val a=e.values
        values[e.sensor.type]=a.take(3).joinToString(" ") { "%.2f".format(it) }+
            if(e.sensor.type==1) "   |Δg| %.2f".format(abs(sqrt(a.take(3).sumOf { it.toDouble()*it })-9.81)) else ""
    }
    fun sensors(){
        sensors=!sensors
        if(sensors) types.keys.forEach { type->sm.getDefaultSensor(type)?.let { sm.registerListener(this,it,SensorManager.SENSOR_DELAY_UI) } }
        else { sm.unregisterListener(this);values.clear() }
    }
    @SuppressLint("MissingPermission")
    fun microphone(scope:CoroutineScope) {
        if(mic?.isActive==true){mic?.cancel();return}
        mic=scope.launch(Dispatchers.IO) {
            try {
                val recorder=AudioRecord(MediaRecorder.AudioSource.MIC,16000,AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,max(4096,AudioRecord.getMinBufferSize(16000,16,2)))
                try {
                    recorder.startRecording()
                    val data=ShortArray(1600)
                    while(isActive){
                        val n=recorder.read(data,0,data.size)
                        check(n>0)
                        val rms=sqrt((0 until n).sumOf { data[it].toDouble()*data[it] }/n)
                        level="%.1f dBFS".format(20*log10(max(1.0,rms)/32768))
                    }
                } finally { recorder.release();level="关闭" }
            } catch(e:Exception){level="不可用"}
        }
    }
    fun report():List<String>{
        val net=ctx.getSystemService(ConnectivityManager::class.java)
        val online=net.getNetworkCapabilities(net.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
        val loc=LocationService.fix
        val permission=ctx.allowed(Manifest.permission.ACCESS_FINE_LOCATION)
        val notif=nm.areNotificationsEnabled()
        val power=ctx.getSystemService(PowerManager::class.java).isPowerSaveMode
        val wasOn=ctx.getSharedPreferences("service",0).getBoolean("requested",false)
        val gps=when{!permission->"未获精确权限";wasOn && !LocationService.active->"未运行 · 请重新启动";else->LocationService.status}
        fun grant(value:Boolean)=if(value)"允许" else "未授权"
        return listOf("手机定位 · $gps   网络 · ${if(online)"已连接" else "未验证或离线"}",
            "权限    定位 ${grant(permission)}    通知 ${grant(notif)}    麦克风 ${grant(ctx.allowed(Manifest.permission.RECORD_AUDIO))}",
            "省电 ${if(power)"开启" else "关闭"}   振动 ${if(vibrator.hasVibrator())"支持" else "无硬件"}   麦克风 $level")+
            (if(loc!=null && permission) listOf("%.5f, %.5f   ±%.1f m   %s   %tT".format(loc.latitude,loc.longitude,loc.accuracy,
                if(loc.hasSpeed()) "%.1f m/s".format(loc.speed) else "--",loc.time)) else emptyList())+
            types.map { (k,v)->"$v   "+(values[k]?:if(sm.getDefaultSensor(k)==null)"无硬件" else "关闭") }
    }
    fun pause(){ if(sensors) sensors(); mic?.cancel();stopSound() }
    fun close(){pause();voiceScope.cancel();tts?.shutdown();tts=null}
}
