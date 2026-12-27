package cn.railalert

import androidx.compose.foundation.*
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import cn.railalert.Panel as P
import kotlin.math.roundToInt

private typealias Send=(Action)->Unit
private val hair=P.rule.copy(alpha=.22f)
private val quiet=Color(0xffa8b4bc)
private val active=Color(0xff102630)
private val surface=Color(0xff141718)

@Composable
fun RailScreen(s:Screen,modifier:Modifier=Modifier,pulse:Float=0f,feedback:Float=0f,unlockProgress:Float=0f,send:Send) {
    MaterialTheme(colorScheme=darkColorScheme(primary=P.cyan,background=P.black,surface=surface)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(P.black).displayCutoutPadding()
            .padding(horizontal=10.dp,vertical=8.dp)) {
            val wide=maxWidth>=maxHeight
            val guide=guideSteps.getOrNull(s.guideStep.coerceIn(guideSteps.indices)).takeIf { s.guideActive }
            val page=guide?.page ?: s.page
            val visible=s.copy(page=page)
            val uiSend:Send={ action->
                if(!s.guideActive || action is Action.Change && action.key in
                    setOf("guideStart","guidePrevious","guideNext","guideSkip")) send(action)
            }
            if(page==Page.HOME || page==Page.DETAIL) {
                Box(modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                    Box(Modifier.aspectRatio(16f/9f)) { Terminal(s,Modifier,pulse,feedback,unlockProgress) }
                }
                if(page==Page.HOME && s.notice!=null) {
                    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
                        Box(Modifier.padding(top=18.dp)) { NoticeBadge(s.notice) }
                    }
                }
                if(page==Page.DETAIL) Detail(s.read,wide)
            } else {
                Column(Modifier.fillMaxSize()) {
                    Header(visible,wide,uiSend,s.guideActive)
                    if(page==Page.GUIDE) GuideContent(Modifier.weight(1f),uiSend)
                    else if(page==Page.QUICK) Quick(s,wide,uiSend)
                    else Row(Modifier.weight(1f)) {
                        val selected=if(wide && page==Page.MENU) Page.ALERT else page
                        if(wide || page==Page.MENU) {
                            Column(Modifier.fillMaxWidth(if(wide) .24f else 1f).fillMaxHeight()
                                .background(surface).verticalScroll(rememberScrollState())) {
                                settingGroups.forEach { group->
                                    Text(group.title,Modifier.padding(start=14.dp,end=10.dp,top=12.dp,bottom=3.dp),
                                        color=quiet,fontSize=12.sp,fontWeight=FontWeight.Bold)
                                    group.pages.forEach { item->
                                        val on=item==selected || item==subpageParents[selected]
                                        Row(Modifier.fillMaxWidth().background(if(on) active else surface)
                                            .clickable { uiSend(Action.Open(item)) }.heightIn(min=44.dp),
                                            verticalAlignment=Alignment.CenterVertically) {
                                            Box(Modifier.size(3.dp,22.dp).background(if(on) P.cyan else Color.Transparent))
                                            Text(item.title,Modifier.weight(1f).padding(horizontal=12.dp,vertical=9.dp),
                                                color=if(on) P.cyan else P.white,fontSize=P.label,
                                                fontWeight=if(on) P.strong else null)
                                        }
                                    }
                                }
                            }
                        }
                        if(wide || page!=Page.MENU) key(selected) {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=18.dp)) {

                                if(selected in setOf(Page.DEVICE,Page.HAPTIC,Page.SYSTEM,Page.DATA,Page.DATA_MORE,Page.DEBUG))
                                    Info(s.info)
                                var lastSection by remember(selected) { mutableStateOf<String?>(null) }
                                if(selected==Page.ALERT) AlertModes(s,uiSend)
                                pages.getValue(selected).filterNot { it.key.startsWith("voiceRule") }.forEach { f->
                                    val mode=s.value("alertMode")
                                    if((selected !in setOf(Page.ALERT,Page.ALERT_MORE) || when(f.key){
                                        "alertMode"->false
                                        "lead","stage60","stage30","stage15","stage5"->mode==0
                                        "timeLead","timeStage60","timeStage30","timeStage15","timeStage5"->mode==1
                                        "effect","switch","borderBrightness","borderWidth","glowBrightness","waveSpeed","waveHeight"->s.value("visual")==1
                                            && (f.key!="glowBrightness" || s.value("effect") in 1..2)
                                            && (f.key !in setOf("waveSpeed","waveHeight") || s.value("effect")==2)
                                        else->true
                                    }) && (selected!=Page.ALERT_MORE || when(f.key){
                                        "stage60","stage30","stage15","stage5"->mode==0
                                        "timeStage60","timeStage30","timeStage15","timeStage5"->mode==1
                                        else->true
                                    }) && when(f.key){
                                        "point"->s.value("source")==4
                                        "feedMode","showModel"->s.value("source")>=3
                                        "refreshRate"->s.value("source")>=3 && s.value("online")==1
                                        "online","public"->s.value("source")>=3
                                        "watch"->s.value("source")==2
                                        "unwatch"->s.watching
                                        "retry"->s.syncFailed
                                        "clear"->s.value("source")==1
                                        else->true
                                    })
                                        {
                                            val section=when {
                                                f.key in listOf("alertMode","lead","timeLead")->"触发方式与阈值"
                                                f.key.startsWith("stage") || f.key.startsWith("timeStage")->"当前模式阶段提醒"
                                                f.key in listOf("visual","effect","borderBrightness","borderWidth","glowBrightness","waveSpeed","waveHeight")->"视觉样式与参数"
                                                f.key in listOf("passed","repeat","alertScope","switch")->"范围与反馈"
                                                f.key in listOf("source","feedMode")->"数据模式"
                                                f.key in listOf("point","online","refreshRate","public","watch","retry","unwatch")->"观测点与联网修正"
                                                f.key=="showModel"->"车型信息"
                                                f.key in listOf("import","clear")->"本地数据"
                                                f.key in listOf("orientation","font","theme")->"屏幕布局"
                                                f.key in listOf("brightness","awake")->"亮度与常亮"
                                                f.key in listOf("intensity","reduce")->"动态效果"
                                                f.key in listOf("tone","soundPage","level")->"提示音"
                                                f.key in listOf("voice","frequency","words")->"语音播报"
                                                f.key in listOf("previewSound","playAlert")->"试听"
                                                f.key=="vibrate"->"振动"
                                                f.key in listOf("pattern","buzzDuration","buzzGap","buzzStrength","buzz")->"振动节奏"
                                                f.key in listOf("keys","swipe","detail","quick")->"操作方式"
                                                f.key in listOf("follow","return")->"跟踪车次"
                                                f.key=="scene"->"演示场景"
                                                f.key in listOf("start","pause","reset","rate","loop")->"回放控制"
                                                f.key in listOf("gps","sensors","mic")->"设备工具"
                                                f.key in listOf("erase","defaults")->"系统维护"
                                                f.key.startsWith("inject")->"注入模拟事件"
                                                else->null
                                            }
                                            if(section!=null && section!=lastSection)
                                                Text(section,Modifier.padding(top=14.dp,bottom=4.dp),
                                                    color=P.cyan,fontSize=14.sp)
                                            if(section!=null) lastSection=section
                                            Control(f,s,uiSend)
                                            if(f.key=="source" && s.value("source") in 2..3) StationPicker(s,uiSend)
                                        }
                                }
                                if(selected==Page.ALERT)
                                    Info(listOf("距离模式只看剩余沿线距离。时间模式只看预计到达时间。两种模式的阶段提醒分别保存。"))
                                if(selected==Page.WORDS) TemplateEditor(s,uiSend)
                                if(selected==Page.ALERT || selected==Page.SYSTEM || selected==Page.DATA)
                                    Info(listOf("仅供辅助观测，不能据此进入或穿越铁路。"))
                            }
                        }
                    }
                }
            }
            if(s.guideActive) GuideTourOverlay(s,uiSend)
            if(s.dialog) AlertDialog(onDismissRequest={uiSend(Action.Back)},shape=RectangleShape,
                title={Text("恢复默认设置？")},text={Text("恢复当前默认偏好和 VNP 车站推算模式。已导入的文件会保留。")},
                confirmButton={TextButton({uiSend(Action.Change("confirm"))}){Text("确认恢复")}},
                dismissButton={TextButton({uiSend(Action.Back)}){Text("取消")}})
        }
    }
}

@Composable
private fun GuideContent(modifier:Modifier,send:Send) {
    Box(modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        Column(Modifier.fillMaxWidth().widthIn(max=600.dp).padding(24.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Text("逐屏操作导览",color=P.white,fontSize=22.sp,fontWeight=FontWeight.Bold)
            Text("会依次打开主页、车次详情、快捷面板和每个普通设置页，逐页介绍控件。导览不会改动你的设置。",
                color=quiet,fontSize=15.sp,lineHeight=21.sp)
            Text("开始导览",Modifier.background(P.cyan,RectangleShape).clickable {
                send(Action.Change("guideStart"))
            }.padding(horizontal=18.dp,vertical=11.dp),color=P.ink,fontSize=15.sp,fontWeight=FontWeight.Bold)
        }
    }
}

@Composable
private fun GuideTourOverlay(s:Screen,send:Send) {
    val step=guideSteps[s.guideStep.coerceIn(guideSteps.indices)]
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.42f))) {
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max=820.dp)
            .padding(horizontal=12.dp,vertical=10.dp).background(surface,RectangleShape)
            .border(1.dp,P.cyan.copy(alpha=.72f),RectangleShape).padding(horizontal=16.dp,vertical=12.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(step.title,Modifier.weight(1f),color=P.cyan,fontSize=17.sp,fontWeight=FontWeight.Bold)
                Text("%02d / %02d".format(s.guideStep+1,guideSteps.size),color=quiet,
                    fontFamily=P.number,fontSize=14.sp)
            }
            Text(step.body,color=P.white,fontSize=14.sp,lineHeight=19.sp,
                maxLines=4,overflow=TextOverflow.Ellipsis)
            Canvas(Modifier.fillMaxWidth().height(3.dp)) {
                drawRect(Color(0xff30383c))
                drawRect(P.cyan,size=androidx.compose.ui.geometry.Size(
                    size.width*(s.guideStep+1f)/guideSteps.size,size.height))
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("跳过",Modifier.clickable { send(Action.Change("guideSkip")) }
                    .padding(horizontal=8.dp,vertical=8.dp),color=quiet,fontSize=14.sp)
                Spacer(Modifier.weight(1f))
                if(s.guideStep>0) Text("上一步",Modifier.clickable {
                    send(Action.Change("guidePrevious"))
                }.padding(horizontal=10.dp,vertical=8.dp),color=P.white,fontSize=14.sp)
                Text(if(s.guideStep==guideSteps.lastIndex) "完成" else "下一步",
                    Modifier.background(P.cyan,RectangleShape).clickable {
                        send(Action.Change("guideNext"))
                    }.padding(horizontal=16.dp,vertical=9.dp),color=P.ink,fontSize=14.sp,fontWeight=FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun AlertModes(s:Screen,send:Send) {
    val distance=fields.getValue("lead").options[s.value("lead")]
    val timing=fields.getValue("timeLead").options[s.value("timeLead")]
    Text("选择提醒依据",Modifier.padding(top=12.dp,bottom=8.dp),color=P.cyan,fontSize=P.label)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        listOf(
            Triple(0,"距离模式","剩余沿线距离 · $distance"),
            Triple(1,"时间模式","预计到达时间 · 前 $timing")
        ).forEach { (value,title,summary)->
            val selected=s.value("alertMode")==value
            Column(Modifier.weight(1f).heightIn(min=86.dp)
                .background(if(selected) active else surface,RectangleShape)
                .border(if(selected) 2.dp else 1.dp,if(selected) P.cyan else hair,RectangleShape)
                .clickable { send(Action.Change("alertMode",value)) }
                .padding(horizontal=12.dp,vertical=10.dp)) {
                Text(if(selected) "● $title" else title,color=if(selected) P.cyan else P.white,
                    fontSize=16.sp,fontWeight=FontWeight.Bold)
                Text(summary,Modifier.padding(top=5.dp),color=quiet,fontSize=12.sp,
                    maxLines=2,overflow=TextOverflow.Ellipsis)
                if(selected) Text("当前使用",Modifier.padding(top=4.dp),color=P.green,fontSize=11.sp)
            }
        }
    }
}

@Composable
private fun Info(lines:List<String>) {
    lines.filter { it.isNotBlank() }.forEach { Text(it,Modifier.padding(vertical=6.dp),
        color=quiet,fontSize=P.small,lineHeight=19.sp) }
}

@Composable
private fun Header(s:Screen,wide:Boolean,send:Send,guided:Boolean=false) {
    val parent=subpageParents[s.page]
    val title=if(parent!=null) s.page.title else if(wide && s.page in categories) "设置中心" else s.page.title
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(horizontal=16.dp),
        verticalAlignment=Alignment.CenterVertically) {
        if(wide) Text(title,fontWeight=P.strong,color=P.white,fontSize=20.sp)
        val duration=if(s.value("reduce")==1) 0 else 145
        Crossfade(s.notice,Modifier.weight(1f).padding(start=if(wide)12.dp else 0.dp,end=12.dp),
            animationSpec=tween(duration),label="操作反馈") { notice->
            Box(Modifier.fillMaxWidth(),contentAlignment=if(wide) Alignment.CenterEnd else Alignment.CenterStart) {
                when {
                    notice!=null->NoticeBadge(notice)
                    wide->Text(s.read.time,color=quiet,fontFamily=P.number,fontSize=P.label)
                    else->Text(title,fontWeight=P.strong,color=P.white,fontSize=20.sp)
                }
            }
        }
        if(guided) Text("导览中",color=P.cyan,fontSize=P.label)
        else Text(if(parent!=null) "返回${parent.title}" else if(!wide && s.page in categories)"返回设置" else "返回终端",
            Modifier.clickable { send(Action.Back) }.padding(vertical=12.dp),color=P.cyan,fontSize=P.label)
    }
    HorizontalDivider(color=hair)
}

@Composable
private fun NoticeBadge(notice:Notice) {
    val accent=if(notice.warning) Color(0xffffc363) else Color(0xff58df9f)
    val shape=RectangleShape
    Row(Modifier.semantics { liveRegion=LiveRegionMode.Polite }
        .background(Color(0xff161b20),shape).border(1.dp,accent.copy(alpha=.65f),shape)
        .padding(horizontal=11.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(16.dp)){
            val d=size.width
            val stroke=d*.095f
            val cap=StrokeCap.Round
            drawCircle(accent,d*.45f,style=androidx.compose.ui.graphics.drawscope.Stroke(stroke))
            if(notice.warning) {
                drawLine(accent,Offset(d*.5f,d*.27f),Offset(d*.5f,d*.53f),stroke,cap)
                drawCircle(accent,d*.06f,Offset(d*.5f,d*.72f))
            } else {
                drawLine(accent,Offset(d*.27f,d*.5f),Offset(d*.43f,d*.65f),stroke,cap)
                drawLine(accent,Offset(d*.43f,d*.65f),Offset(d*.74f,d*.34f),stroke,cap)
            }
        }
        Text(notice.text,color=P.white,fontWeight=FontWeight.Medium,fontSize=14.sp,
            lineHeight=18.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
private fun BoxScope.Detail(r:Readout,wide:Boolean) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.72f)))
    val missing=r.phase in setOf(Phase.IDLE,Phase.DATA_STALE,Phase.UNAVAILABLE)
    val columns=if(wide) 4 else 2
    val compact=wide && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp<360
    val rowPadding=if(compact) 2.dp else 6.dp
    val cells=listOf(
        (if(r.atStation) "预计到站" else "预计通过") to r.arrival,
        "倒计时" to r.eta,
        "沿线距离" to r.distance,
        "估算速度" to r.speed,
        (if(r.source=="SIM") "模拟时钟" else if(r.atStation) "图定到站" else "图定推算") to r.planned,
        (if(r.source=="SIM") "回放倍速" else "预计偏差") to r.adjustment,
        "公里标" to r.km,
        "距离进度" to (r.progress?.let { "${(100*it).roundToInt()}%" }?:"--"),
        "车型" to r.model,
        "类型" to r.kind,
        "方向" to r.direction,
        "当前 / 候选" to r.candidates
    )
    Column(Modifier.align(Alignment.Center).widthIn(max=660.dp).fillMaxWidth(.94f)
        .background(P.black).border(P.line,hair)) {
        Row(Modifier.fillMaxWidth().background(surface),verticalAlignment=Alignment.CenterVertically) {
            Text(r.train,Modifier.background(if(missing) active else P.green).padding(horizontal=14.dp,vertical=7.dp),
                color=P.white,fontFamily=P.number,fontSize=21.sp,fontWeight=P.strong,maxLines=1)
            Text(r.line,Modifier.weight(1f).padding(horizontal=12.dp),color=P.white,
                fontSize=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(r.source,Modifier.padding(end=12.dp),color=P.cyan,fontSize=14.sp)
        }
        if(r.section.isNotBlank()) Text(r.section,Modifier.padding(horizontal=14.dp,vertical=5.dp),
            color=quiet,fontSize=P.small,maxLines=1,overflow=TextOverflow.Ellipsis)
        cells.chunked(columns).forEachIndexed { row,pair->
            HorizontalDivider(color=hair)
            Row(Modifier.fillMaxWidth()){
                pair.forEachIndexed { col,(name,value)->
                    val unavailable=value in listOf("--","--:--","未修正")
                    Column(Modifier.weight(1f).padding(horizontal=12.dp,vertical=rowPadding)){
                        Text(name,color=P.cyan,fontSize=13.sp,lineHeight=16.sp,maxLines=1)
                        Text(if(value=="--" && name=="车型") "未提供" else value,
                            color=when {unavailable->quiet;row==0 && col<2->P.amber;else->P.white},
                            fontFamily=if(value.any { it.isDigit() }) P.number else P.face,
                            fontSize=if(value.length>11) 13.sp else 17.sp,lineHeight=22.sp,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
        val unavailableFields=cells.filter { it.second in setOf("--","--:--") }.map { it.first }
        if(!missing && unavailableFields.isNotEmpty())
            Text("未提供：${unavailableFields.joinToString("、")} · 当前数据源无法确认",
                Modifier.padding(horizontal=12.dp,vertical=5.dp),color=quiet,fontSize=P.small,
                maxLines=2,overflow=TextOverflow.Ellipsis)
        if(r.window.isNotBlank()) Text("条件界限 ${r.window} · 固定到发时刻与假设限值",
            Modifier.padding(horizontal=12.dp,vertical=4.dp),color=quiet,fontSize=P.small,maxLines=2)
        Row(Modifier.fillMaxWidth().background(active).padding(horizontal=12.dp,vertical=8.dp)){
            Text(r.basis.ifEmpty { if(missing) "数据状态" else r.phase.caption },Modifier.weight(1f),color=P.white,fontSize=P.small,maxLines=1)
            Text(r.dataNote,color=if(missing || r.dataNote.contains("失败")) P.amber else P.cyan,fontSize=P.small)
        }
    }
}

@Composable
private fun Quick(s:Screen,wide:Boolean,send:Send) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=18.dp)) {
        quickFields.filter { it.key!="pause" || s.value("source")==0 }.chunked(if(wide)2 else 1).forEach { items->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(28.dp)) {
                items.forEach { f->Column(Modifier.weight(1f)) { Control(f,s,send,quick=true) } }
            }
        }
    }
}

@Composable
private fun Chevron(expanded:Boolean?=null) {
    Canvas(Modifier.padding(start=10.dp).size(12.dp)){
        val d=size.width
        val (start,mid,end)=when(expanded){
            null->Triple(Offset(.35f,.15f),Offset(.7f,.5f),Offset(.35f,.85f))
            true->Triple(Offset(.15f,.67f),Offset(.5f,.33f),Offset(.85f,.67f))
            false->Triple(Offset(.15f,.33f),Offset(.5f,.67f),Offset(.85f,.33f))
        }
        drawLine(quiet,start*d,mid*d,1.5.dp.toPx(),StrokeCap.Round)
        drawLine(quiet,mid*d,end*d,1.5.dp.toPx(),StrokeCap.Round)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Control(field:Field,s:Screen,send:Send,quick:Boolean=false) {
    val f=when(field.key) {
        "voiceCn"->field.copy(options=s.chineseVoices)
        "voiceEn"->field.copy(options=s.englishVoices)
        else->field
    }
    val i=f.range?.let { s.value(f.key).coerceIn(it) }
        ?:f.optionValues?.indexOf(s.value(f.key))?.takeIf { it>=0 }
        ?:if(f.options.isEmpty()) 0 else s.value(f.key).coerceIn(f.options.indices)
    val binary=f.options==listOf("关","开")
    var expanded by remember(f.key) { mutableStateOf(false) }
    var numericDraft by remember(f.key) { mutableStateOf(i.toString()) }
    var numericEditing by remember(f.key) { mutableStateOf(false) }
    var numericError by remember(f.key) { mutableStateOf(false) }
    LaunchedEffect(i) { if(!numericEditing) numericDraft=i.toString() }
    val title=when(f.key){
        "pause"->if(s.read.paused)"恢复模拟" else "暂停模拟"
        else->f.title
    }
    fun choose(j:Int){ expanded=false;send(Action.Change(f.key,f.optionValues?.getOrNull(j)?:j)) }
    val tap=when {
        f.key=="play" || f.key=="level" || f.range!=null->Modifier
        else->Modifier.semantics {
                if(binary) {
                    role=Role.Switch
                    toggleableState=if(i==1) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off
                }
            }.clickable {
            when {
                f.options.isEmpty()->choose(0)
                f.options.size==2->choose(1-i)
                else->expanded=!expanded
            }
        }
    }
    val rowShape=RoundedCornerShape(13.dp)
    Column(Modifier.fillMaxWidth().padding(bottom=if(quick) 0.dp else 8.dp)
        .background(if(quick) surface else Color(0xff171b1d),rowShape)
        .border(1.dp,if(quick) hair else Color(0xff252c30),rowShape)) {
    Row(Modifier.fillMaxWidth().then(tap).heightIn(min=if(quick) 62.dp else 58.dp)
        .padding(horizontal=if(quick) 8.dp else 14.dp,vertical=if(quick) 0.dp else 3.dp),
        verticalAlignment=Alignment.CenterVertically) {
        val command=f.options.isEmpty() && f.key!="play" && f.range==null
        Text(title,Modifier.weight(1f),color=when {
            f.key in listOf("defaults","clear","erase")->P.amber
            command->P.cyan
            else->P.white
        },fontSize=P.label)
        when {
            f.key=="play"->Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                Chime.entries.chunked(4).forEach { group->
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                group.forEach { sound->
                    Text(sound.label,Modifier.clickable { choose(sound.ordinal) }.padding(vertical=6.dp)
                        .background(active,RectangleShape).padding(horizontal=12.dp,vertical=8.dp),
                        color=P.cyan,fontSize=15.sp)
                }
                }
                }
            }
            f.range!=null->{
                val limits=requireNotNull(f.range)
                val step=f.step.coerceAtLeast(1)
                fun snap(value:Int)=((value-limits.first+step/2)/step*step+limits.first).coerceIn(limits)
                Column(Modifier.weight(1.7f).padding(vertical=7.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Slider(value=i.toFloat(),onValueChange={
                            numericEditing=false
                            val value=snap(it.roundToInt())
                            numericDraft=value.toString()
                            choose(value)
                        },modifier=Modifier.weight(1f),valueRange=limits.first.toFloat()..limits.last.toFloat(),
                            steps=((limits.last-limits.first)/step-1).coerceAtLeast(0),
                            thumb={ Box(Modifier.size(6.dp,22.dp).background(P.white,RectangleShape)) })
                        BasicTextField(value=numericDraft,onValueChange={
                            numericDraft=it.filter { ch->ch.isDigit() }.take(3)
                            numericEditing=true
                            numericError=false
                        },modifier=Modifier.width(38.dp).background(surface).padding(4.dp),
                            singleLine=true,textStyle=TextStyle(color=P.white,fontFamily=P.number,fontSize=14.sp),
                            keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),
                            keyboardActions=androidx.compose.foundation.text.KeyboardActions(onDone={
                                val n=numericDraft.toIntOrNull()
                                if(n!=null && n in limits && (n-limits.first)%step==0){numericEditing=false;choose(n)} else numericError=true
                            }))
                        Text(f.suffix,color=quiet,fontSize=13.sp)
                    }
                    if(numericError) Text("请输入 ${limits.first}–${limits.last}${f.suffix}，步长 $step",
                        color=P.amber,fontSize=11.sp)
                }
            }
            binary->{
                val on=i==1
                Text(f.options[i],color=if(on) P.green else quiet,fontSize=14.sp)
                Box(Modifier.padding(start=10.dp).size(38.dp,20.dp)
                    .background(if(on) P.green else Color(0xff444b50),RectangleShape).padding(3.dp)) {
                    Box(Modifier.align(if(on) Alignment.CenterEnd else Alignment.CenterStart)
                        .size(14.dp).background(P.white,RectangleShape))
                }
            }
            command->Chevron()
            else->{
                Text(f.options[i],color=P.cyan,fontSize=P.label,fontWeight=P.strong)
                Chevron(if(f.options.size==2) null else expanded)
            }
        }
    }
    if(expanded) {
        Column(Modifier.fillMaxWidth().padding(start=14.dp,end=14.dp,bottom=8.dp)){
            HorizontalDivider(color=hair)
            f.options.forEachIndexed { j,t->
                Text(t,Modifier.fillMaxWidth().background(if(j==i) active else Color.Transparent,rowShape)
                    .clickable { choose(j) }.padding(horizontal=12.dp,vertical=11.dp),
                    color=if(j==i) P.cyan else P.white)
            }
        }
    }
    }
}

@Composable
private fun StationPicker(s:Screen,send:Send) {
    var show by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { show=true }.heightIn(min=52.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text("推算到站",Modifier.weight(1f),color=P.white)
        Text(s.stations[s.station]?:"选择车站",color=P.cyan,fontWeight=P.strong)
        Chevron()
    }
    HorizontalDivider(color=hair)
    if(show) Dialog(onDismissRequest={show=false}) {
        var query by remember { mutableStateOf("") }
        val choices=remember(query,s.stations){
            val hot=listOf("VNP","AOH","GZQ","IOQ","WHN","ZAF","ICW","BJP","BXP","OHH")
            val q=query.trim()
            s.stations.entries.filter { it.value.contains(q) || it.key.contains(q,true) }.sortedBy {
                hot.indexOf(it.key).takeIf { n->n>=0 }?:100
            }
        }
        Column(Modifier.background(surface).imePadding().padding(16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                BasicTextField(query,{query=it.take(32)},Modifier.weight(1f).padding(vertical=10.dp),
                    singleLine=true,textStyle=TextStyle(color=P.white,fontSize=17.sp),cursorBrush=SolidColor(P.cyan),
                    decorationBox={ input->
                        Box { if(query.isEmpty()) Text("站名或电报码",color=quiet);input() }
                    })
                Text("取消",Modifier.clickable { show=false }.padding(8.dp),color=P.cyan)
            }
            HorizontalDivider(color=P.cyan)
            if(choices.isEmpty()) Info(listOf("没有匹配车站"))
            LazyColumn(Modifier.heightIn(max=320.dp)) {
                items(choices,key={it.key}) { entry->
                    Row(Modifier.fillMaxWidth().clickable { send(Action.Station(entry.key));show=false }
                        .padding(vertical=12.dp)){
                        Text(entry.value,Modifier.weight(1f),color=if(entry.key==s.station) P.cyan else P.white,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(entry.key,color=quiet,fontFamily=P.number)
                    }
                }
            }
        }
    }
}

@Composable
private fun TemplateEditor(s:Screen,send:Send) {
    var editing by remember { mutableStateOf<String?>(null) }
    Text("语音内容",Modifier.padding(top=16.dp,bottom=6.dp),color=P.cyan,fontSize=P.label)
    templateKeys.forEach { key->
        Row(Modifier.fillMaxWidth().clickable { editing=key }.padding(vertical=12.dp)){
            Checkbox(checked=s.value("voiceRule"+key)==1,onCheckedChange={
                send(Action.Change("voiceRule"+key,if(it) 1 else 0))
            })
            Text(templateLabel(key),Modifier.weight(1f),color=P.white,fontSize=15.sp)
            Text(if(s.templates[key].isNullOrBlank()) "默认" else "已自定义",color=P.cyan,fontSize=14.sp)
        }
        HorizontalDivider(color=hair)
    }
    editing?.let { key->
        var text by remember(key) { mutableStateOf(s.templates[key]?:defaultTemplate(key)) }
        AlertDialog(onDismissRequest={editing=null},shape=RectangleShape,containerColor=surface,
            title={Text(templateLabel(key),color=P.white)},
            text={
                Column {
                    Text("可用 {车次}、{方向}、{倒计时}",color=quiet,fontSize=13.sp)
                    OutlinedTextField(value=text,onValueChange={text=it.take(160)},modifier=Modifier.fillMaxWidth(),
                        textStyle=TextStyle(color=P.white,fontSize=16.sp),maxLines=4)
                }
            },
            confirmButton={TextButton(onClick={send(Action.Template(key,text));editing=null}){Text("保存",color=P.cyan)}},
            dismissButton={TextButton(onClick={send(Action.Template(key,""));editing=null}){Text("恢复默认",color=quiet)}})
    }
}
