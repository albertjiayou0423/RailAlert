package cn.railalert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import cn.railalert.Panel as P
import kotlin.math.roundToInt

@Composable
fun RailScreen(s:Screen=Screen(),input:Modifier=Modifier,pulse:Float=0f,feedback:Float=0f,send:(Action)->Unit={}) {
    MaterialTheme(colorScheme=darkColorScheme(primary=P.cyan,background=P.black,surface=P.inset)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(P.black).displayCutoutPadding()) {
            val wide=maxWidth>=maxHeight
            val page=s.page
            if(page==Page.HOME || page==Page.DETAIL) Terminal(s,input,pulse,feedback)
            if(page==Page.QUICK) {
                QuickControls(s,wide,send)
            } else if(page==Page.DETAIL) {
                val r=s.read
                Column(Modifier.align(Alignment.Center).fillMaxWidth(if(wide) .72f else .95f)
                    .background(P.black).border(P.line,P.cyan).padding(P.gap)) {
                    Text("${r.train}   ${r.line}   ${r.direction}",color=P.green,fontWeight=P.strong)
                    listOf("车型" to "${r.model}   ${r.kind}","沿线距离" to r.distance,
                        "估算速度" to r.speed,"预计经过" to r.arrival,"数据来源" to r.source,"数据更新" to r.updated).forEach { (k,v)->
                        Row(Modifier.fillMaxWidth().padding(vertical=3.dp)) {
                            Text(k,Modifier.weight(1f),color=P.cyan)
                            Text(v,color=P.white)
                        }
                    }
                }
            } else if(page!=Page.HOME) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().background(P.blue),verticalAlignment=Alignment.CenterVertically) {
                        Text("  RAIL  /  ${page.title}",Modifier.weight(1f),color=P.white,fontWeight=P.strong)
                        TextButton(onClick={send(Action.Back)}) { Text(if(page==Page.MENU || wide) "返回终端" else "返回",color=P.white) }
                    }
                    Row(Modifier.weight(1f)) {
                        if(wide || page==Page.MENU) {
                            Column(Modifier.fillMaxWidth(if(wide) .25f else 1f).background(P.inset).verticalScroll(rememberScrollState())) {
                                categories.forEach { item->
                                    val chosen=item==page || (wide && page==Page.MENU && item==Page.DISPLAY)
                                    Text(item.title,Modifier.fillMaxWidth().background(if(chosen) P.blue else P.inset)
                                        .clickable { send(Action.Open(item)) }.padding(P.gap),color=if(chosen) P.white else P.cyan,fontSize=P.label)
                                    HorizontalDivider(color=P.black)
                                }
                            }
                        }
                        if(wide || page!=Page.MENU) key(page) {
                            Column(Modifier.weight(1f).padding(horizontal=P.gap).verticalScroll(rememberScrollState())) {
                                if(page==Page.HAPTIC) Text(s.info.firstOrNull().orEmpty(),color=P.cyan)
                                if(page==Page.DEBUG || page==Page.DEVICE || page==Page.DATA || page==Page.SYSTEM)
                                    s.info.forEach { Text(it,Modifier.padding(vertical=4.dp),color=P.white,fontSize=P.small) }
                                val list=pages[page]?:pages.getValue(Page.DISPLAY)
                                list.forEach { f->
                                    val title=if(f.key=="pause") (if(s.read.paused) "恢复模拟" else "暂停模拟") else f.title
                                    Row(Modifier.fillMaxWidth().heightIn(min=P.control),verticalAlignment=Alignment.CenterVertically) {
                                        if(f.options.isEmpty()) {
                                            Text(title,Modifier.fillMaxWidth().clickable { send(Action.Change(f.key)) }.padding(vertical=13.dp),
                                                color=if(f.key=="defaults") P.amber else P.white)
                                        } else {
                                            val i=s.value(f.key)
                                            Text(title,Modifier.weight(1f),color=P.cyan)
                                            IndustrialSelector(f,i,send)
                                        }
                                    }
                                    HorizontalDivider(color=P.rule.copy(alpha=.35f))
                                }
                                Text("仅供模拟与辅助观测 · 不可据此进入或穿越铁路\n无候选事件不代表附近没有列车",Modifier.padding(vertical=P.gap),color=P.amber,fontSize=P.small)
                            }
                        }
                    }
                }
            }
            if(s.dialog) AlertDialog(onDismissRequest={send(Action.Back)},shape=RectangleShape,
                title={Text("恢复默认设置？")},text={Text("重置参数并重新开始模拟，保留导入文件。")},
                confirmButton={TextButton({send(Action.Change("confirm"))}){Text("确认恢复")}},
                dismissButton={TextButton({send(Action.Back)}){Text("取消")}})
        }
    }
}

@Composable
private fun RowScope.IndustrialSelector(f:Field,i:Int,send:(Action)->Unit) {
    if(f.key=="level") Slider(i.toFloat(),{send(Action.Change(f.key,it.roundToInt()))},
        Modifier.weight(1f),valueRange=0f..10f,steps=9)
    var show by remember { mutableStateOf(false) }
    Box {
        val toggle=f.options.size==2
        Text(f.options[i],Modifier.background(if(toggle && i==1) P.green else P.inset)
            .border(P.line,if(toggle && i==1) P.green else P.cyan)
            .clickable { if(toggle) send(Action.Change(f.key,1-i)) else show=true }
            .padding(horizontal=18.dp,vertical=8.dp),color=P.white,fontWeight=P.strong)
        DropdownMenu(show,{show=false}) {
            f.options.forEachIndexed { j,t->
                DropdownMenuItem(text={Text(t,color=if(i==j) P.cyan else P.white)},onClick={
                    show=false
                    send(Action.Change(f.key,j))
                })
            }
        }
    }
}

@Composable
private fun QuickControls(s:Screen,wide:Boolean,send:(Action)->Unit) {
    val r=s.read
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().background(P.blue).padding(horizontal=P.gap),verticalAlignment=Alignment.CenterVertically) {
            Text("快捷控制",Modifier.weight(1f),fontWeight=P.strong,color=P.white)
            Text(r.source+"    "+r.time,color=P.white,fontFamily=P.number)
            TextButton({send(Action.Back)}) { Text("关闭",color=P.white) }
        }
        Column(Modifier.padding(P.gap),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            quickFields.chunked(if(wide)2 else 1).forEach { items->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    items.forEach { f->
                        val toggle=f.options.isNotEmpty()
                        val i=if(toggle) s.value(f.key) else 0
                        val label=if(f.key=="pause") (if(r.paused)"恢复模拟" else "暂停模拟") else f.title
                        val color=when {
                            f.key=="lock"->P.amber
                            f.key=="settings"->P.cyan
                            toggle && i==1->P.green
                            else->P.white
                        }
                        Row(Modifier.weight(1f).heightIn(min=55.dp).background(P.inset)
                            .border(P.line,P.rule.copy(alpha=.42f))
                            .clickable { send(Action.Change(f.key,if(toggle)1-i else 0)) }
                            .padding(P.gap),verticalAlignment=Alignment.CenterVertically) {
                            Text(label,Modifier.weight(1f),color=if(toggle)P.cyan else color)
                            if(toggle) Text(f.options[i],color=color,fontWeight=P.strong)
                        }
                    }
                }
            }
        }
    }
}
