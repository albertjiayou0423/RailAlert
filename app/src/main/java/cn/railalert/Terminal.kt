package cn.railalert

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.*
import cn.railalert.Panel as P
import kotlin.math.min

@Composable
fun Terminal(s:Screen, modifier:Modifier=Modifier, pulse:Float=0f, feedback:Float=0f) {
    val r=s.read
    val p=remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val font=listOf(.88f,1f,1.12f)[s.value("font")]
    val bg=listOf(P.black,Color.Black,Color(0xff050a0c))[s.value("theme")]
    val warning=r.phase==Phase.APPROACHING
    val accent=if(warning) P.red else P.amber
    Canvas(modifier.fillMaxSize().background(bg).semantics {
        contentDescription=listOf(r.train,r.line,r.distance,r.eta,r.direction,r.phase.caption,r.mode,r.source,if(r.locked)"锁定" else "").joinToString(" ")
    }) {
        val portrait=size.height>size.width
        val w=if(portrait) P.portraitWidth else P.width
        val h=if(portrait) P.portraitHeight else P.height
        val x=size.width/w
        val y=size.height/h
        val base=min(x,y)
        fun box(a:Float,b:Float,c:Float,d:Float,color:Color,radius:Float=0f) {
            drawContext.canvas.nativeCanvas.drawRoundRect(a*x,b*y,c*x,d*y,radius*base,radius*base,
                p.apply { this.color=color.toArgb() })
        }
        fun run(t:String,a:Float,b:Float,c:Float,d:Float,sz:Float,color:Color=P.white,
                align:Int=0,bold:Boolean=false,mono:Boolean=false) {
            p.color=color.toArgb()
            p.typeface=Typeface.create(if(mono) Typeface.MONOSPACE else Typeface.SANS_SERIF,
                if(bold) Typeface.BOLD else Typeface.NORMAL)
            p.textAlign=when(align){1->Paint.Align.RIGHT;2->Paint.Align.CENTER;else->Paint.Align.LEFT}
            p.textSize=min(sz*base*font,(d-b)*y*.88f)
            val width=p.measureText(t)
            if(width>(c-a)*x) p.textSize*=(c-a)*x/width
            val xx=when(align){1->c;2->(a+c)/2;else->a}
            drawContext.canvas.nativeCanvas.drawText(t,xx*x,(b+d)*y/2-(p.ascent()+p.descent())/2,p)
        }
        fun approachProgressBar() {
            box(0f,0f,w,P.rail,if(r.progress==null) P.rule else P.blue)
            r.progress?.let {
                val n=w*it.coerceIn(0f,1f)
                if(r.right) box(0f,0f,n,P.rail,P.red) else box(w-n,0f,w,P.rail,P.red)
                val end=if(r.right) w-2 else 0f
                box(end,0f,end+2,P.rail+2,P.white)
            }
            }
        val left=if(portrait) 184f else P.left
        val head=if(portrait) 119f else P.header
        val timer=if(portrait) 335f else P.timerBottom
        box(0f,P.rail,left,head,P.green)
        run(r.train,6f,P.rail,left-5,head,P.title,bold=true,mono=true)
        run(r.line,left+6,P.rail,w-7,head,P.title,align=1)
        box(0f,head,if(portrait) w else left,timer,if(warning) P.red else P.amber)
        run(r.eta,6f,head,if(portrait) w-6 else left-6,timer,if(portrait) 118f else P.digits,mono=true,align=2)
        box(0f,head-.5f,w,head+.5f,P.white)
        val tag=listOf(r.source,r.mode,if(r.paused)"暂停" else "",if(r.locked)"锁定" else "").filter { it.isNotEmpty() }.joinToString("  ")
        val status=r.reason.ifEmpty { r.phase.caption }
        val statusColor=if(warning || r.phase in listOf(Phase.UNAVAILABLE,Phase.DATA_STALE)) P.red else P.amber
        if(portrait) {
            run(tag,10f,340f,w-12,388f,22f,P.cyan,1,true)
            run(status,10f,390f,w-10,435f,28f,statusColor,2,true)
        } else {
            run(tag,200f,68f,391f,96f,16f,P.cyan,bold=true)
            run(status,200f,100f,391f,135f,21f,statusColor,bold=true)
        }
        fun metricReadout(name:String,value:String,end:Boolean,row:Int) {
            val top=if(portrait) 451f+row*119 else listOf(66f,148f,235f)[row]
            val a=if(end) w/2+6 else 10f
            val c=if(end) w-9 else w/2-3
            val split=top+if(portrait) 44 else 37
            val align=if(end) 1 else 0
            run(name,a,top,c,split,P.metric,P.cyan,align,true)
            run(value,a,split,c,split+if(portrait) 54 else 36,if(portrait) 35f else P.metric,align=align,mono=value==r.speed || value==r.km)
        }
        metricReadout("公里标",r.km,!portrait,if(portrait) 2 else 0)
        metricReadout("车型",r.model,false,1)
        metricReadout("类型",r.kind,true,1)
        metricReadout("速度",r.speed,portrait,if(portrait) 0 else 2)
        if(portrait) metricReadout("沿线距离",r.distance,false,0)
        else {
            run("沿线距离",w/2+8,230f,w-151,267f,21f,P.cyan,2,true)
            run(r.distance,w/2+8,266f,w-151,304f,26f,align=2,mono=true)
        }
        val dirTop=if(portrait) 715f else 273f
        val dirWidth=if(portrait) 170f else 102f
        val dirHeight=if(portrait) 67f else 49f
        box(w-18-dirWidth,dirTop,w-18,dirTop+dirHeight,P.red,32f)
        run(r.direction,w-13-dirWidth,dirTop,w-23,dirTop+dirHeight,31f,P.ink,2,true)
        val ft=if(portrait) 825f else 310f
        box(w*.338f,ft,w*.686f,h,P.blue,10f)
        box(0f,h-15,w,h,P.blue)
        run(r.time,w*.34f,ft,w*.682f,h,if(portrait) 38f else 30f,align=2,mono=true)
        approachProgressBar()
        drawRect(P.rule,style=Stroke(1f))
        if(feedback>0) drawRect(P.cyan.copy(alpha=feedback),style=Stroke(4*base))
        if(pulse>0) when(if(s.value("reduce")==1) 2 else s.value("effect")){
            0->drawRect(accent.copy(alpha=pulse),style=Stroke(10*base))
            1->drawRect(accent.copy(alpha=pulse*.12f))
            else->drawRect(P.white.copy(alpha=pulse),size=androidx.compose.ui.geometry.Size(left*x,head*y),style=Stroke(6*base))
        }
        if(s.value("theme")==2) drawRect(P.ink.copy(alpha=.27f))
    }
}


