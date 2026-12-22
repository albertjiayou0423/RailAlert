package cn.railalert

data class HapticWave(val times:LongArray,val amplitudes:IntArray) {
    companion object {
        fun build(pattern:Int,duration:Int,gap:Int,strength:Int):HapticWave {
            val d=listOf(50L,100L,200L,400L,800L)[duration.coerceIn(0,4)]
            val g=listOf(50L,100L,200L,400L,800L)[gap.coerceIn(0,4)]
            val a=listOf(85,170,255)[strength.coerceIn(0,2)]
            val pulses=when(pattern){
                1->listOf(d,d)
                2,3->listOf(d,d,d)
                4->listOf(d*2,d)
                5->listOf(d*3)
                else->listOf(d)
            }
            val times=mutableListOf(0L)
            val amps=mutableListOf(0)
            pulses.forEachIndexed { i,t->
                if(i>0){times.add(g);amps.add(0)}
                times.add(t)
                amps.add(if(pattern==3) (a*(i+1)/3).coerceAtLeast(1) else a)
            }
            return HapticWave(times.toLongArray(),amps.toIntArray())
        }
    }
}
