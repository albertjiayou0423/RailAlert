package cn.railalert

import kotlin.math.*

/** Short, non-looping signals. Two pitches convey direction, a repeated low note signals uncertainty. */
enum class Chime(val label:String, private val notes:List<Double>,private val spacing:Int) {
    APPROACH("接近",listOf(587.33,880.0),145),
    PASS("经过",listOf(783.99,523.25),155),
    UNKNOWN("异常",listOf(440.0,440.0),205);

    fun render(bright:Boolean):ShortArray {
        val attack=if(bright) .007 else .014
        val decay=if(bright) 10.5 else 8.0
        val tail=if(this==UNKNOWN) .17 else .32
        val offset=spacing*RATE/1000
        return ShortArray(offset+(tail*RATE).roundToInt()) { i->
            var sample=0.0
            for((j,hz) in notes.withIndex()) {
                val t=(i-j*offset).toDouble()/RATE
                if(t<0 || t>=tail) continue
                val ramp=min(t/attack,(tail-t)/.04).coerceIn(0.0,1.0)
                val env=.5*(1-cos(PI*ramp))*exp(-decay*t)
                val phase=2*PI*hz*t
                val body=sin(phase)+.14*sin(2*phase)
                val strike=if(bright) .31*sin(3.01*phase)*exp(-19*t) else .08*sin(3*phase)
                sample+=(body+strike)*env
            }
            (sample*15000).roundToInt().coerceIn(-32767,32767).toShort()
        }
    }

    companion object {
        const val RATE=24000
        fun forState(state:Phase)=when(state) {
            Phase.PASSED_CONFIRMED,Phase.PASSED_ESTIMATED->PASS
            Phase.UNAVAILABLE,Phase.DATA_STALE->UNKNOWN
            else->APPROACH
        }
    }
}
