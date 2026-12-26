package cn.railalert

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PredictionBoundsTest {
    @Test fun accelerationAndCruise() {
        assertEquals(10.0,PredictionBounds.minimumTime(50.0,1.0,20.0),1e-9)
        assertEquals(50.0,PredictionBounds.minimumTime(800.0,1.0,20.0),1e-9)
        assertNull(PredictionBounds.atFraction(10000.0,1.0,.5,MotionLimits(1.0,1.0,20.0)))
    }
    @Test fun fittedCurveInsideConditionalBounds() {
        val length=70000.0
        val duration=1200.0
        val curve=RunningCurve.fit(length,duration,"G123")!!
        for(i in 0..100) {
            val f=i/100.0
            val bounds=PredictionBounds.atFraction(length,duration,f,MotionLimits.forService("G123"))!!
            val t=curve.secondsAt(f)
            assertTrue(t>=bounds.earliest-1e-5 && t<=bounds.latest+1e-5)
        }
    }
    @Test fun infeasibleCurveFallsBackToTimeBasedEstimates() {
        val date=LocalDate.of(2026,12,20)
        val board=StationBoard("定位观测",listOf(Segment("A","G123",setOf("20261220"),
            "上站",0,20,75000.0)),date,TrackPoint("X",mapOf("A@20" to .5)))
        val now=date.atStartOfDay(china).toEpochSecond().toDouble()+1
        val e=board.events(now).single()
        assertNotNull(e.estimatedArrivalTime)
        assertNotNull(e.arrivalWindow)
        assertNotNull(e.remainingDistance)
        assertTrue(e.train.speedMetersPerSecond.isFinite())
        assertEquals(Phase.APPROACHING,WarningMachine.state(e,now,3000.0))
    }
}
