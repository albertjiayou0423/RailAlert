package cn.railalert

import org.junit.Assert.*
import org.junit.Test

class DistanceWarningTest {
    private val base=DemoTrainDataProvider(0).events(0.0).first()
    @Test fun thresholdsAndBar() {
        fun at(d:Double)=base.copy(remainingDistance=d)
        assertEquals(Phase.EXPECTED,WarningMachine.state(at(3001.0),100.0,3000.0))
        assertEquals(Phase.APPROACHING,WarningMachine.state(at(3000.0),0.0,3000.0))
        assertEquals(0f,DistanceWarning.progress(at(4000.0),3000.0)!!,0f)
        assertEquals(.5f,DistanceWarning.progress(at(1500.0),3000.0)!!,0f)
        assertEquals(1f,DistanceWarning.progress(at(0.0),3000.0)!!,0f)
        assertEquals(Chime.EARLY,DistanceWarning.stage(at(3000.0),3000.0))
        assertEquals(Chime.SOON,DistanceWarning.stage(at(1500.0),3000.0))
        assertEquals(Chime.NEAR,DistanceWarning.stage(at(750.0),3000.0))
        assertEquals(Chime.IMMINENT,DistanceWarning.stage(at(300.0),3000.0))
    }
    @Test fun stoppedAndUnknown() {
        val stopped=base.copy(remainingDistance=1200.0,estimatedArrivalTime=10000.0,
            train=base.train.copy(speedMetersPerSecond=0.0))
        assertEquals(Phase.APPROACHING,WarningMachine.state(stopped,5000.0,3000.0))
        assertEquals(DistanceWarning.progress(stopped,3000.0),DistanceWarning.progress(stopped.copy(estimatedArrivalTime=20000.0),3000.0))
        val unknown=base.copy(remainingDistance=null)
        assertEquals(Phase.UNAVAILABLE,WarningMachine.state(unknown,0.0,3000.0))
        assertNull(DistanceWarning.progress(unknown,3000.0))
        assertNull(DistanceWarning.stage(base.copy(qualityState=Quality.STALE),3000.0))
    }
}
