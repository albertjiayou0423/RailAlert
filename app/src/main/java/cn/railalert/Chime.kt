package cn.railalert

import kotlin.math.*

/** Short, non-looping signals. Two pitches convey direction, a repeated low note signals uncertainty. */
enum class Chime(val label:String, private val notes:List<Double>,private val spacing:Int) {
    APPROACH("接近",listOf(587.33,880.0),145),
    PASS("经过",listOf(783.99,523.25),155),
    UNKNOWN("异常",listOf(440.0,440.0),205);

    fun render(bright:Boolean):ShortArray = render(if(bright) 1 else 0)

    fun render(timbre:Int):ShortArray {
        val bright=timbre==1
        val palette=listOf(1.0,1.0,0.75,1.25,0.9,1.1)
        val pitches=notes.map { it*palette[timbre.coerceIn(0,5)] }
        val gap=spacing+listOf(0,0,35,-25,15,55)[timbre.coerceIn(0,5)]
        val attack=if(bright) .007 else .014
        val decay=if(bright) 10.5 else 8.0
        val tail=if(this==UNKNOWN) .17 else .32
        val offset=gap*RATE/1000
        return ShortArray(offset+(tail*RATE).roundToInt()) { i->
            var sample=0.0
            for((j,hz) in pitches.withIndex()) {
                val t=(i-j*offset).toDouble()/RATE
                if(t<0 || t>=tail) continue
                val ramp=min(t/attack,(tail-t)/.04).coerceIn(0.0,1.0)
                val env=.5*(1-cos(PI*ramp))*exp(-decay*t)
                val phase=2*PI*hz*t
                val body=sin(phase)+.14*sin(2*phase)
                val strike=if(bright) .31*sin(3.01*phase)*exp(-19*t) else .08*sin(3*phase)
                val color=when(timbre){
                    2->.28*sin(phase*.5)
                    3->.25*sin(phase*2.5)*exp(-8*t)
                    4->.22*sin(phase*4)*exp(-22*t)
                    5->.18*sin(phase*1.5)
                    else->0.0
                }
                sample+=(body+strike+color)*env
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
