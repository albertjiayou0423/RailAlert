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
import kotlin.math.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.*

@Composable
fun Terminal(s:Screen, modifier:Modifier=Modifier, pulse:Float=0f, feedback:Float=0f, unlockProgress:Float=0f) {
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
        val w=P.width
        val h=P.height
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
                mono && sz==P.digits -> 1.15f
                mono && sz==P.title -> 1.08f
                mono && sz==P.metric -> .94f
                else -> 1f
            }
            p.textAlign=when(align){1->Paint.Align.RIGHT;2->Paint.Align.CENTER;else->Paint.Align.LEFT}
            p.textSize=min(sz*base*font,(d-b)*y*.88f)
            val width=p.measureText(t)
            if(width>(c-a)*x) p.textSize*=(c-a)*x/width
            val xx=when(align){1->c;2->(a+c)/2;else->a}
            val bounds=android.graphics.Rect()
            p.getTextBounds(t,0,t.length,bounds)
            val baseline=(b+d)*y/2-bounds.exactCenterY()
            drawContext.canvas.nativeCanvas.drawText(t,xx*x,baseline,p)
        }
        fun approachProgressBar() {
            box(0f,0f,w,P.rail,P.blue)
            r.warningBar?.let {
                val n=w*it.coerceIn(0f,1f)
                if(r.right) box(0f,0f,n,P.rail,P.red) else box(w-n,0f,w,P.rail,P.red)
            }
        }
        val left=P.left
        val head=P.header
        val timer=P.timerBottom
        box(0f,P.rail,left,head,P.green)
        run(r.train,6f,P.rail,left-5,head,P.title,bold=true,mono=true)
        run(r.line,left+6,P.rail,w-7,head,P.title,align=1)
        box(0f,head,left,timer,P.amber)
        run(r.eta,6f,head,left-6,timer,P.digits,mono=true)
        box(0f,head-.5f,w,head+.5f,P.white)
        fun metricReadout(name:String,value:String,end:Boolean,row:Int) {
            val top=listOf(69f,151f,239f)[row]
            val a=if(end) w/2+6 else 10f
            val c=if(end) w-9 else w/2-3
            val split=top+37
            val align=if(end) 1 else 0
            run(name,a,top,c,split,P.metric,P.cyan,align,true)
            run(value,a,split,c,split+36,P.metric,align=align,mono=value==r.speed || value==r.km)
        }
        metricReadout("公里标",r.km,true,0)
        metricReadout("车型",r.model,false,1)
        metricReadout("类型",r.kind,true,1)
        metricReadout("速度",r.speed,false,2)
        val dirTop=273f
        val dirWidth=102f
        val dirHeight=49f
        box(w-18-dirWidth,dirTop,w-18,dirTop+dirHeight,P.red,32f)
        if(r.locked && unlockProgress>0f){
            val canvas=drawContext.canvas.nativeCanvas
            val save=canvas.save()
            canvas.clipRect((w-18-dirWidth)*x,dirTop*y,(w-18-dirWidth+dirWidth*unlockProgress)*x,(dirTop+dirHeight)*y)
            box(w-18-dirWidth,dirTop,w-18,dirTop+dirHeight,Color(0xffffa043),32f)
            canvas.restoreToCount(save)
        }
        run(r.direction,w-13-dirWidth,dirTop,w-23,dirTop+dirHeight,
            31f,P.ink,2,false)
        val ft=310f
        box(w*.338f,ft,w*.686f,h,P.blue,10f)
        box(0f,h-15,w,h,P.blue)
        run(r.time,w*.34f,ft,w*.682f,h,29f,align=2,mono=true,clock=true)
        p.isFakeBoldText=false
        if(r.source=="SIM") {
            val canvas=drawContext.canvas.nativeCanvas
            p.typeface=Typeface.create(Typeface.SANS_SERIF,Typeface.BOLD)
            p.color=P.white.copy(alpha=.048f).toArgb()
            p.textSize=34f*base
            p.textAlign=Paint.Align.CENTER
            val columns=4
            val rows=3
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

        drawRect(P.rule,style=Stroke(1f))
        if(pulse>0){
            val reduced=s.value("reduce")==1
            val intensity=listOf(.72f,.88f,1f)[s.value("intensity")]
            val strength=if(reduced) intensity else pulse.coerceIn(0f,1f)
            val hot=if(warning) Color(0xffff392d) else Color(0xffffb21b)
            val borderLevel=s.value("borderBrightness")/100f
            val glowLevel=s.value("glowBrightness")/100f
            val outline=hot.copy(alpha=(.9f*strength*borderLevel).coerceIn(0f,1f))
            val stroke=s.value("borderWidth").coerceIn(5,30)*base
            val sw=size.width
            val sh=size.height
            when(s.value("effect")){
                0->{
                    drawRect(outline,style=Stroke(stroke))
                    val inset=stroke*1.65f
                    drawRect(hot.copy(alpha=.28f*strength*borderLevel),
                        topLeft=Offset(inset,inset),size=Size(sw-2*inset,sh-2*inset),
                        style=Stroke(1.5f*base))
                    val marker=34f*base
                    for(cx in listOf(0f,sw)) for(cy in listOf(0f,sh)){
                        drawLine(outline,Offset(cx,cy),Offset(if(cx==0f) marker else sw-marker,cy),stroke)
                        drawLine(outline,Offset(cx,cy),Offset(cx,if(cy==0f) marker else sh-marker),stroke)
                    }
                }
                1->{
                    drawRect(hot.copy(alpha=.34f*strength*glowLevel))
                    drawRect(outline,style=Stroke(stroke))
                    drawRect(Brush.verticalGradient(
                        listOf(hot.copy(alpha=.42f*strength*glowLevel),hot.copy(alpha=.08f*strength*glowLevel),Color.Transparent),
                        startY=0f,endY=sh*.62f),size=Size(sw,sh*.62f))
                }
                2->{
                    val t=if(reduced) .62f else (1f-pulse).coerceIn(0f,1f)
                    val rise=sh*(.22f+.76f*t)
                    val top=sh-rise
                    val glow=hot
                    drawRect(Brush.verticalGradient(
                        listOf(Color.Transparent,glow.copy(alpha=.16f*strength*glowLevel),
                            glow.copy(alpha=.40f*strength*glowLevel),glow.copy(alpha=.56f*strength*glowLevel)),
                        startY=top,endY=sh),topLeft=Offset(0f,top),size=Size(sw,rise))
                    repeat(3){layer->
                        val y=top+rise*(.16f+layer*.24f)
                        val wave=Path().apply {
                            moveTo(0f,y)
                            for(i in 0..64){
                                val xx=sw*i/64f
                                val yy=y+sin(i/64f*PI.toFloat()*2.5f+t*4.5f+layer*.62f)*s.value("waveHeight").coerceIn(5,30)*base
                                lineTo(xx,yy)
                            }
                        }
                        drawPath(wave,Color(0xffffefc7).copy(alpha=(.88f-layer*.14f)*strength*glowLevel),
                            style=Stroke((3.4f-layer*.55f)*base))
                    }
                    drawRect(outline,style=Stroke(stroke))
                }
            }
        }
        approachProgressBar()
        if(s.value("theme")==2) drawRect(P.ink.copy(alpha=.27f))
    }
}


