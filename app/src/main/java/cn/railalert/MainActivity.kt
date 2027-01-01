package cn.railalert

import android.Manifest.permission.*
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.*
import android.view.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.activity.viewModels
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import androidx.core.view.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import kotlin.math.abs

class MainActivity:ComponentActivity(){
    private val vm by viewModels<TerminalModel>()
    private val devices by lazy { Devices(this,vm::error,vm::speechVoices) }
    private val held=mutableSetOf<Int>()
    private val watch=registerForActivityResult(OpenDocument()){ uri->
        if(uri!=null){
            val resolver=applicationContext.contentResolver
            vm.watch { requireNotNull(resolver.openInputStream(uri)) }
        }
    }
    private val pick=registerForActivityResult(OpenDocument()){ uri->
        if(uri!=null) vm.load(true) {
            contentResolver.openInputStream(uri)!!.use { input->
                val out=java.io.ByteArrayOutputStream()
                val buffer=ByteArray(8192)
                while(true){
                    val n=input.read(buffer)
                    if(n<0) break
                    require(out.size()+n<=8*1024*1024){"文件过大"}
                    out.write(buffer,0,n)
                }
                out.toByteArray()
            }
        }
    }
    private var pointRequest:CancellationSignal?=null
    private val pointPermission=registerForActivityResult(RequestMultiplePermissions()){ locateOnce() }
    @android.annotation.SuppressLint("MissingPermission")
    private fun locateOnce(){
        if(!allowed(ACCESS_FINE_LOCATION)){vm.error("设定观测点需要精确位置");return}
        val manager=getSystemService(android.location.LocationManager::class.java)
        if(!manager.isProviderEnabled("gps")){vm.error("请开启系统定位");return}
        pointRequest?.cancel()
        val signal=CancellationSignal()
        pointRequest=signal
        androidx.core.location.LocationManagerCompat.getCurrentLocation(manager,"gps",signal,
            androidx.core.content.ContextCompat.getMainExecutor(this)){ fix->
            if(pointRequest===signal){
                pointRequest=null
                if(fix==null) vm.error("未获得定位，请在开阔处重试") else vm.observeHere(fix)
            }
        }
    }
    private val location=registerForActivityResult(RequestMultiplePermissions()){
        if(allowed(ACCESS_FINE_LOCATION) && (Build.VERSION.SDK_INT<33 || allowed(POST_NOTIFICATIONS))) gps()
        else vm.error("持续定位需要精确位置和通知权限")
    }
    private val audio=registerForActivityResult(RequestPermission()){ if(it) devices.microphone(lifecycleScope) else vm.error("麦克风权限被拒绝") }
    private fun gps(){
        val intent=Intent(this,LocationService::class.java)
        val enable=!LocationService.active
        getSharedPreferences("service",0).edit().putBoolean("requested",enable).apply()
        if(enable) startForegroundService(intent) else stopService(intent)
    }
    private fun execute(c:Cue){
        when(c.key){
            "speechPacks"->devices.openSpeechPackManager()
            "speechSettings"->devices.openSpeechEngineSettings()
            "moreVoices"->devices.openMoreSpeechVoices()
            "point"->if(allowed(ACCESS_FINE_LOCATION)) locateOnce() else pointPermission.launch(
                arrayOf(ACCESS_COARSE_LOCATION,ACCESS_FINE_LOCATION))
            "watch"->watch.launch(arrayOf("application/json","text/plain"))
            "import"->pick.launch(arrayOf("*/*"))
            "sensors"->devices.sensors()
            "gps"->if(LocationService.active) gps() else location.launch(
                if(Build.VERSION.SDK_INT>=33) arrayOf(ACCESS_COARSE_LOCATION,ACCESS_FINE_LOCATION,POST_NOTIFICATIONS)
                else arrayOf(ACCESS_COARSE_LOCATION,ACCESS_FINE_LOCATION))
            "mic"->audio.launch(RECORD_AUDIO)
            else->devices.alert(c,vm.screen.value)
        }
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        devices.prepareSpeech()
        WindowCompat.setDecorFitsSystemWindows(window,false)
        WindowCompat.getInsetsController(window,window.decorView).apply {
            systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED){
                launch { for(c in vm.commands) runCatching { execute(c) }.onFailure { vm.error(it.message?:"设备不可用") } }
                while(isActive){vm.devices(devices.report());delay(600)}
            }
        }
        setContent {
            val s by vm.screen.collectAsStateWithLifecycle()
            BackHandler(s.page!=Page.HOME){vm.send(Action.Back)}
            LaunchedEffect(s.value("orientation"),s.value("awake"),s.value("brightness")){
                requestedOrientation=listOf(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT,ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR)[s.value("orientation")]
                window.decorView.keepScreenOn=s.value("awake")==1
                val attrs=window.attributes
                attrs.screenBrightness=listOf(-1f,.4f,.6f,.8f,1f)[s.value("brightness")]
                window.attributes=attrs
            }
            val pulse=remember { Animatable(0f) }
            val flash=remember { Animatable(0f) }
            LaunchedEffect(s.pulse){
                if(s.pulse>0 && SystemClock.elapsedRealtime()-s.pulse<500){
                    val ripple=s.value("effect")==2
                    val strength=listOf(.72f,.88f,1f)[s.value("intensity")]
                    pulse.snapTo(if(ripple) 1f else strength)
                    val waveDuration=(36250/s.value("waveSpeed").coerceIn(5,50)).coerceIn(725,5000)
                    pulse.animateTo(0f,tween(if(ripple && s.value("reduce")==0) waveDuration else Panel.pulseMs,
                        easing=LinearEasing))
                }
            }
            LaunchedEffect(s.read.id){
                if(s.value("switch")==1 && s.value("reduce")==0 && s.value("visual")==1){
                    flash.snapTo(.65f)
                    flash.animateTo(0f,tween(Panel.switchMs))
                }
            }
            var unlockProgress by remember { mutableFloatStateOf(0f) }
            val gestureScope=rememberCoroutineScope()
            val input=Modifier.pointerInput(Unit){
                awaitEachGesture {
                    val down=awaitFirstDown()
                    val initial=vm.screen.value
                    if(initial.guideActive){waitForUpOrCancellation();return@awaitEachGesture}
                    val start=down.position
                    val w=size.width.toFloat()
                    val h=size.height.toFloat()
                    val panelWidth=minOf(w,h*16/9)
                    val panelHeight=panelWidth*9/16
                    val u=(start.x-(w-panelWidth)/2)/panelWidth
                    val v=(start.y-(h-panelHeight)/2)/panelHeight
                    val train=u in 0f.. .299f && v in 0f.. .18f
                    val clock=v in .86f..1f && u in .32f.. .70f
                    if(initial.read.locked){
                        val capsule=u in .79f.. .99f && v in .74f.. .93f
                        if(capsule){
                            val job=gestureScope.launch {
                                val startTime=SystemClock.elapsedRealtime()
                                while(isActive){
                                    unlockProgress=((SystemClock.elapsedRealtime()-startTime)/1000f).coerceIn(0f,1f)
                                    if(unlockProgress>=1f){
                                        vm.send(Action.Change("unlock"))
                                        break
                                    }
                                    delay(16)
                                }
                            }
                            try {waitForUpOrCancellation()} finally {job.cancel();unlockProgress=0f}
                        } else waitForUpOrCancellation()
                        return@awaitEachGesture
                    }
                    val heldDown=awaitLongPressOrCancellation(down.id)
                    if(heldDown!=null) {
                        when {
                            initial.read.locked->vm.send(Action.Change("unlock"))
                            train && initial.value("detail")==1->{
                                vm.send(Action.Open(Page.DETAIL))
                                try {waitForUpOrCancellation()} finally {vm.send(Action.Open(Page.HOME))}
                            }
                            !train && initial.value("quick")==1->vm.send(Action.Open(Page.QUICK))
                        }
                    } else if(!initial.read.locked){
                        val end=currentEvent.changes.firstOrNull { it.id==down.id }
                        if(end!=null && !end.pressed){
                            val delta=end.position-start
                            val edge=24.dp.toPx()
                            if(initial.value("swipe")==1 && start.x in edge..w-edge &&
                                abs(delta.x)>56.dp.toPx() && abs(delta.x)>abs(delta.y)*1.6f)
                                vm.send(Action.Step(if(delta.x<0) 1 else -1))
                            else if(clock && delta.getDistance()<10.dp.toPx()) vm.send(Action.Open(Page.MENU))
                        }
                    }
                }
            }
            RailScreen(s,input,if(s.value("visual")==1)pulse.value else 0f,flash.value,unlockProgress,vm::send)
        }
    }
    override fun onKeyDown(code:Int,event:KeyEvent):Boolean {
        val s=vm.screen.value
        if((code==KeyEvent.KEYCODE_VOLUME_UP || code==KeyEvent.KEYCODE_VOLUME_DOWN) &&
            s.page==Page.HOME && s.value("keys")==1) {
            if(event.repeatCount==0 && held.add(code)) vm.send(Action.Step(if(code==KeyEvent.KEYCODE_VOLUME_UP)1 else -1))
            return true
        }
        return super.onKeyDown(code,event)
    }
    override fun onKeyUp(code:Int,event:KeyEvent):Boolean {
        if(held.remove(code)) return true
        return super.onKeyUp(code,event)
    }
    override fun onResume(){super.onResume();vm.visible(true);devices.refreshSpeechVoices()}
    override fun onPause(){vm.visible(false);held.clear();devices.pause();super.onPause()}
    override fun onDestroy(){pointRequest?.cancel();pointRequest=null;devices.close();super.onDestroy()}
}
