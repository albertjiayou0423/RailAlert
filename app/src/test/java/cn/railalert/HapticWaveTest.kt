package cn.railalert

import org.junit.Assert.*
import org.junit.Test

class HapticWaveTest {
    @Test fun patterns(){
        for(p in 0..5) for(d in 0..4) for(g in 0..4) for(a in 0..2){
            val wave=HapticWave.build(p,d,g,a)
            assertEquals(wave.times.size,wave.amplitudes.size)
            assertTrue(wave.times.sum()>0)
            assertTrue(wave.amplitudes.all { it in 0..255 })
        }
        assertEquals(6,HapticWave.build(2,1,2,1).times.size)
    }
}

