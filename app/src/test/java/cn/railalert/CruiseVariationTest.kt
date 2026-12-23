package cn.railalert

import org.junit.Assert.*
import org.junit.Test

class CruiseVariationTest {
    @Test fun cruiseIsSmoothAndIntegrated() {
        val curve=RunningCurve.fit(70000.0,1200.0,"G123")!!
        val samples=(300..900).map { curve.at(it.toDouble()) }
        assertTrue(samples.maxOf { it.speed }-samples.minOf { it.speed }>0.5)
        for(t in 300..900 step 3) {
            val m=curve.at(t.toDouble())
            val derivative=(curve.at(t+.001).distance-curve.at(t-.001).distance)/.002
            assertEquals(m.speed,derivative,1e-5)
            assertTrue(kotlin.math.abs(m.acceleration)<=.141)
        }
        assertEquals(70000.0,curve.at(1200.0).distance,1e-6)
        assertEquals(0.0,curve.at(1200.0).speed,1e-6)
    }
}
