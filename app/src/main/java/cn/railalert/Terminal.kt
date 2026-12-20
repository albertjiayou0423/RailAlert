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
    val assets=androidx.compose.ui.platform.LocalContext.current.assets
    val fonts=remember(assets) {
        fun face(file:String, fallback:()->Typeface)=runCatching {
            Typeface.createFromAsset(assets,"licensed/$file.ttf")
        }.getOrElse { fallback() }
        listOf(
            face("LucidaSans"){Typeface.Builder(assets,"OpenSans.ttf").setFontVariationSettings("'wght' 400").build()!!},
            face("LucidaSansBold"){Typeface.Builder(assets,"OpenSans.ttf").setFontVariationSettings("'wght' 700").build()!!},
            face("Deng"){Typeface.SANS_SERIF},
            face("DengBold"){Typeface.DEFAULT_BOLD},
            Typeface.createFromAsset(assets,"CascadiaCode-ExtraLight.ttf")
        )
    }
    val font=listOf(.88f,1f,1.12f)[s.value("font")]
    val bg=listOf(P.black,Color.Black,Color(0xff050a0c))[s.value("theme")]
    val warning=r.phase==Phase.APPROACHING
    val accent=if(warning) P.red else P.amber
    Canvas(modifier.fillMaxSize().background(bg).semantics {
        contentDescription=listOf(r.train,r.line,r.eta,r.direction,r.phase.caption,r.mode,r.source,if(r.locked)"锁定" else "").joinToString(" ")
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
                align:Int=0,bold:Boolean=false,mono:Boolean=false,clock:Boolean=false) {
            p.color=color.toArgb()
            p.typeface=when {
                clock->fonts[4]
                mono || t.all { it.code<128 }->fonts[if(bold) 1 else 0]
                else->fonts[if(bold) 3 else 2]
            }
            p.fontFeatureSettings="'tnum' 1"
            p.isFakeBoldText=clock
            p.textScaleX=when {
                mono && sz==P.digits -> 1.11f
                mono && sz==P.title -> 1.08f
                mono && sz==P.metric -> .94f
                else -> 1f
            }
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
        box(0f,head,if(portrait) w else left,timer,P.amber)
        run(r.eta,6f,head,if(portrait) w-6 else left-6,timer,if(portrait) 118f else P.digits,mono=true,align=2)
        box(0f,head-.5f,w,head+.5f,P.white)
        val status=when(r.phase) {
            Phase.EXPECTED,Phase.APPROACHING->""
            else->r.reason.ifEmpty { r.phase.caption }
        }
        if(status.isNotEmpty()) {
            if(portrait) run(status,12f,346f,w-12,422f,26f,P.amber,2,true)
            else run(status,200f,80f,390f,126f,20f,P.amber,2,true)
        }
        fun metricReadout(name:String,value:String,end:Boolean,row:Int) {
            val top=if(portrait) 395f+row*134 else listOf(66f,148f,235f)[row]
            val a=if(end) w/2+6 else 10f
            val c=if(end) w-9 else w/2-3
            val split=top+if(portrait) 44 else 37
            val align=if(end) 1 else 0
            run(name,a,top,c,split,P.metric,P.cyan,align,true)
            run(value,a,split,c,split+if(portrait) 54 else 36,if(portrait) 35f else P.metric,align=align,mono=value==r.speed || value==r.km)
        }
        if(r.source=="图定推算" || r.source=="修正推算"){
            metricReadout(if(r.source=="图定推算")"图定到站" else "预计到站",r.arrival,true,0)
            metricReadout("观测站",r.line.substringAfter(" → "),false,1)
        } else {
            metricReadout("公里标",r.km,true,0)
            metricReadout("车型",r.model,false,1)
        }
        metricReadout("类型",r.kind,true,1)
        metricReadout("速度",r.speed,false,2)
        val dirTop=if(portrait) 683f else 273f
        val dirWidth=if(portrait) 170f else 102f
        val dirHeight=if(portrait) 67f else 49f
        box(w-18-dirWidth,dirTop,w-18,dirTop+dirHeight,P.red,32f)
        run(r.direction,w-13-dirWidth,dirTop,w-23,dirTop+dirHeight,31f,P.ink,2,false)
        val ft=if(portrait) 825f else 310f
        box(w*.338f,ft,w*.686f,h,P.blue,10f)
        box(0f,h-15,w,h,P.blue)
        run(r.time,w*.34f,ft,w*.682f,h,if(portrait) 38f else 29f,align=2,mono=true,clock=true)
        p.isFakeBoldText=false
        val footLeft=if(r.source=="SIM") (if(r.paused) "暂停" else "") else r.source
        if(footLeft.isNotEmpty()) run(footLeft,8f,h-17,w*.31f,h,13f,P.white,0,true)
        if(r.locked) run("锁定",w*.7f,h-23,w-9,h,16f,P.white,1,true)
        if(r.source=="SIM") {
            val canvas=drawContext.canvas.nativeCanvas
            p.typeface=Typeface.create(Typeface.SANS_SERIF,Typeface.BOLD)
            p.color=P.white.copy(alpha=.048f).toArgb()
            p.textSize=34f*base
            p.textAlign=Paint.Align.CENTER
            val columns=if(portrait) 3 else 4
            val rows=if(portrait) 7 else 3
            repeat(rows) { i->
                repeat(columns) { j->
                    val px=(j+if(i%2==0) .38f else .62f)*size.width/columns
                    val py=(i+.53f)*size.height/rows
                    canvas.save()
                    canvas.rotate(-24f,px,py)
                    canvas.drawText("SIM",px,py-(p.ascent()+p.descent())/2,p)
                    canvas.restore()
                }
            }
        }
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


