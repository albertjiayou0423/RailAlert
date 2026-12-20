package cn.railalert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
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
fun RailScreen(s:Screen,modifier:Modifier=Modifier,pulse:Float=0f,feedback:Float=0f,send:Send) {
    MaterialTheme(colorScheme=darkColorScheme(primary=P.cyan,background=P.black,surface=surface)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(P.black).displayCutoutPadding()) {
            val wide=maxWidth>=maxHeight
            val page=s.page
            if(page==Page.HOME || page==Page.DETAIL) {
                Terminal(s,modifier,pulse,feedback)
                if(page==Page.DETAIL) Detail(s.read,wide)
            } else {
                Column(Modifier.fillMaxSize()) {
                    Header(s,wide,send)
                    if(page==Page.QUICK) Quick(s,wide,send)
                    else Row(Modifier.weight(1f)) {
                        val selected=if(wide && page==Page.MENU) Page.DISPLAY else page
                        if(wide || page==Page.MENU) {
                            Column(Modifier.fillMaxWidth(if(wide) .24f else 1f).fillMaxHeight()
                                .background(surface).verticalScroll(rememberScrollState())) {
                                categories.forEach { item->
                                    val on=item==selected
                                    Row(Modifier.fillMaxWidth().background(if(on) active else surface)
                                        .clickable { send(Action.Open(item)) }.heightIn(min=P.control),
                                        verticalAlignment=Alignment.CenterVertically) {
                                        Box(Modifier.size(3.dp,24.dp).background(if(on) P.cyan else Color.Transparent))
                                        Text(item.title,Modifier.padding(horizontal=16.dp),color=if(on) P.cyan else P.white,
                                            fontSize=P.label,fontWeight=if(on) P.strong else null)
                                    }
                                }
                            }
                        }
                        if(wide || page!=Page.MENU) key(selected) {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=18.dp)) {
                                if(selected==Page.DATA) StationPicker(s,send)
                                if(selected==Page.DEVICE || selected==Page.HAPTIC || selected==Page.SYSTEM)
                                    Info(s.info)
                                pages.getValue(selected).forEach { f->
                                    if(selected!=Page.DATA || f.key!="clear" || s.value("source")==1)
                                        Control(f,s,send)
                                }
                                if(selected==Page.DATA || selected==Page.DEBUG) Info(s.info)
                                if(selected==Page.ALERT || selected==Page.SYSTEM || selected==Page.DATA)
                                    Info(listOf("仅供辅助观测，不能据此进入或穿越铁路。"))
                            }
                        }
                    }
                }
                if(s.notice.isNotEmpty()) Text(s.notice,Modifier.align(Alignment.BottomCenter)
                    .background(active).padding(P.gap),color=P.amber)
            }
            if(s.dialog) AlertDialog(onDismissRequest={send(Action.Back)},shape=RectangleShape,
                title={Text("恢复默认设置？")},text={Text("重置参数并重新开始模拟，保留导入文件。")},
                confirmButton={TextButton({send(Action.Change("confirm"))}){Text("确认恢复")}},
                dismissButton={TextButton({send(Action.Back)}){Text("取消")}})
        }
    }
}

@Composable
private fun Info(lines:List<String>) {
    lines.filter { it.isNotBlank() }.forEach { Text(it,Modifier.padding(vertical=6.dp),
        color=quiet,fontSize=P.small,lineHeight=19.sp) }
}

@Composable
private fun Header(s:Screen,wide:Boolean,send:Send) {
    val title=if(wide && s.page in categories) "设置中心" else s.page.title
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).padding(horizontal=16.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),fontWeight=P.strong,color=P.white,fontSize=20.sp)
        if(wide) Text(s.read.time,Modifier.padding(end=22.dp),color=quiet,fontFamily=P.number,fontSize=P.label)
        Text(if(!wide && s.page in categories)"返回" else "返回终端",
            Modifier.clickable { send(Action.Back) }.padding(vertical=12.dp),color=P.cyan,fontSize=P.label)
    }
    HorizontalDivider(color=hair)
}

@Composable
private fun BoxScope.Detail(r:Readout,wide:Boolean) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.56f)))
    Column(Modifier.align(Alignment.Center).fillMaxWidth(if(wide) .69f else .94f)
        .background(surface).border(P.line,hair).padding(horizontal=18.dp,vertical=10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(r.train,Modifier.weight(1f),color=P.green,fontSize=22.sp,fontWeight=P.strong)
            Text(r.line+"  "+r.direction,color=P.white,maxLines=1)
        }
        HorizontalDivider(Modifier.padding(vertical=6.dp),color=hair)
        listOf("车型" to (r.model+"   "+r.kind),"沿线距离" to r.distance,
            "估算速度" to r.speed,"预计经过" to r.arrival,"数据来源" to r.source,
            "数据更新" to r.updated).forEach { (k,v)->
            Row(Modifier.fillMaxWidth().padding(vertical=3.dp)) {
                Text(k,Modifier.weight(1f),color=P.cyan)
                Text(v,color=P.white)
            }
        }
    }
}

@Composable
private fun Quick(s:Screen,wide:Boolean,send:Send) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=18.dp)) {
        quickFields.chunked(if(wide)2 else 1).forEach { items->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(28.dp)) {
                items.forEach { f->Column(Modifier.weight(1f)) { Control(f,s,send,quick=true) } }
            }
        }
    }
}

@Composable
private fun Control(f:Field,s:Screen,send:Send,quick:Boolean=false) {
    val i=if(f.options.isEmpty()) 0 else s.value(f.key)
    val binary=f.options==listOf("关","开")
    var expanded by remember(f.key) { mutableStateOf(false) }
    val title=when(f.key){
        "pause"->if(s.read.paused)"恢复模拟" else "暂停模拟"
        else->f.title
    }
    fun choose(j:Int){ expanded=false;send(Action.Change(f.key,j)) }
    val tap=when(f.key){
        "play","level"->Modifier
        else->Modifier.clickable {
            when {
                f.options.isEmpty()->choose(0)
                f.options.size==2->choose(1-i)
                else->expanded=!expanded
            }
        }
    }
    Row(Modifier.fillMaxWidth().then(tap).heightIn(min=if(quick) 62.dp else 52.dp),
        verticalAlignment=Alignment.CenterVertically) {
        val command=f.options.isEmpty() && f.key!="play"
        Text(title,Modifier.weight(1f),color=when {
            f.key in listOf("defaults","clear","erase")->P.amber
            command->P.cyan
            else->P.white
        },fontSize=P.label)
        when {
            f.key=="play"->Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Chime.entries.forEach { sound->
                    Text(sound.label,Modifier.background(active).clickable { choose(sound.ordinal) }
                        .padding(horizontal=12.dp,vertical=8.dp),color=P.cyan,fontSize=15.sp)
                }
            }
            f.key=="level"->{
                Slider(i.toFloat(),{ choose(it.roundToInt()) },Modifier.weight(1.6f),valueRange=0f..10f,steps=9)
                Text(f.options[i],Modifier.width(50.dp),color=P.white,fontFamily=P.number,
                    textAlign=androidx.compose.ui.text.style.TextAlign.End,fontSize=14.sp)
            }
            binary->{
                val on=i==1
                Text(f.options[i],color=if(on) P.green else quiet,fontSize=14.sp)
                Box(Modifier.padding(start=10.dp).size(38.dp,20.dp)
                    .background(if(on) P.green else Color(0xff444b50)).padding(3.dp)) {
                    Box(Modifier.align(if(on) Alignment.CenterEnd else Alignment.CenterStart)
                        .size(14.dp).background(P.white))
                }
            }
            command->Text("›",color=P.cyan,fontSize=23.sp)
            else->{
                Text(f.options[i],color=P.cyan,fontSize=P.label,fontWeight=P.strong)
                Text(if(f.options.size==2)"  ⇄" else if(expanded)"  −" else "  ﹀",color=quiet,fontSize=P.small)
            }
        }
    }
    if(expanded) {
        Column(Modifier.fillMaxWidth().background(surface)){
            f.options.forEachIndexed { j,t->
                Text(t,Modifier.fillMaxWidth().background(if(j==i) active else surface)
                    .clickable { choose(j) }.padding(horizontal=14.dp,vertical=12.dp),
                    color=if(j==i) P.cyan else P.white)
            }
        }
    }
    HorizontalDivider(color=hair)
}

@Composable
private fun StationPicker(s:Screen,send:Send) {
    var show by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { show=true }.heightIn(min=52.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text("推算到站",Modifier.weight(1f),color=P.white)
        Text((s.stations[s.station]?:"选择车站")+"  ›",color=P.cyan,fontWeight=P.strong)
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
