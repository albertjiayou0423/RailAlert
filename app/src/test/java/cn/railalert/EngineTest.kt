package cn.railalert

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.*
import java.time.LocalDate

class EngineTest {
    @Test fun allScenariosRunToCompletion(){
        for(scene in scenes.indices) {
            val provider=DemoTrainDataProvider(scene)
            val manager=MultiLineEventManager()
            val selector=ActiveEventSelector()
            val last=mutableMapOf<String,Float>()
            var passed=false
            for(step in 0..1500){
                val now=step/10.0
                val candidates=manager.candidates(provider.events(now),now)
                val active=selector.select(candidates,now)
                assertEquals(candidates.isEmpty(),active==null)
                for(e in candidates){
                    assertTrue(e.train.speedMetersPerSecond>=0)
                    val state=WarningMachine.state(e,now,3000.0)
                    assertNotEquals(Phase.PASSED_CONFIRMED,state)
                    if(state==Phase.PASSED_ESTIMATED) passed=true
                    e.progress?.let { v->
                        assertTrue(v in 0f..1f)
                        assertTrue(v>=(last[e.eventId]?:0f))
                        last[e.eventId]=v
                    }
                }
            }
            assertTrue("scene $scene",passed)
            assertNull(selector.active)
        }
    }
    private val demo=DemoTrainDataProvider(3)
    private val all=demo.events(0.0)
    private val g=all.first()
    private fun near(a:Double,b:Double)=assertEquals(a,b,1e-5)
    @Test fun demoUnits(){
        near(2640.0,g.remainingDistance!!)
        near(38.016,g.estimatedArrivalTime!!)
        near(250.0,g.train.speedMetersPerSecond*3.6)
        assertEquals("K125+600",kilometer(g.train.positionMeters))
        assertEquals("00:38",formatTime(g.estimatedArrivalTime))
        assertEquals("01:00:00",formatTime(3600.0))
        assertEquals("00:00",formatTime(-1.0))
    }
    @Test fun velocityCurve(){
        val p=listOf(10.0 to 20.0,10.0 to 0.0,20.0 to 0.0,10.0 to 10.0)
        fun at(t:Int)=PredictionEngine.motion(t.toDouble(),0.0,p)
        near(25.0,at(5).distance);near(10.0,at(15).speed)
        near(200.0,at(30).distance);near(0.0,at(35).speed)
        near(350.0,at(60).distance)
        near(60.0,PredictionEngine.crossing(350.0,0.0,p)!!)
        near(70.0,PredictionEngine.motion(10.0,90.0,p,7.0).distance)
        assertNull(PredictionEngine.crossing(20.0,0.0,emptyList()))
    }
    @Test fun clockContinuity(){
        var ms=0L
        val clock=SimulationClock {ms}
        ms=1000;clock.rate=5.0;ms=2000;clock.paused=true
        ms=12000;near(6.0,clock.sample())
        val a=demo.events(clock.sample())
        ms=20000;assertEquals(a,demo.events(clock.sample()))
        clock.paused=false;clock.rate=.5;ms=24000;near(8.0,clock.sample())
        clock.reset();near(0.0,clock.sample())
    }
    @Test fun progressAndCorrection(){
        assertTrue(g.right);assertFalse(all[1].right)
        assertEquals(0f,g.progress)
        assertEquals(0f,g.copy(remainingDistance=3000.0).progress)
        assertEquals(.5f,g.copy(remainingDistance=1320.0).progress)
        assertEquals(1f,demo.events(39.0).first().progress)
        assertNull(g.copy(qualityState=Quality.STALE).progress)
        assertTrue(demo.events(43.0).first().remainingDistance!!<0)
    }
    @Test fun states(){
        assertEquals(Phase.IDLE,WarningMachine.state(null,0.0,3000.0))
        assertEquals(Phase.EXPECTED,WarningMachine.state(g,0.0,2000.0))
        assertEquals(Phase.APPROACHING,WarningMachine.state(g,11.0,3000.0))
        assertEquals(Phase.PASSED_ESTIMATED,WarningMachine.state(g.copy(measuredPass=true,remainingDistance=-1.0),39.0,3000.0))
        assertEquals(Phase.PASSED_CONFIRMED,WarningMachine.state(g.copy(measuredPass=true,qualityState=Quality.AUTHORIZED_OBSERVED,observedAt=39.0),39.0,3000.0))
        assertEquals(Phase.DATA_STALE,WarningMachine.state(DemoTrainDataProvider(7).events(8.0).first(),8.0,3000.0))
        assertEquals(Phase.UNAVAILABLE,WarningMachine.state(DemoTrainDataProvider(8).events(8.0).first(),8.0,3000.0))
    }
    @Test fun multipleLines(){
        val m=MultiLineEventManager()
        val c=m.candidates(all.reversed()+all,0.0)
        assertEquals(3,c.size);assertEquals(c,m.candidates(all,0.0))
        assertEquals(3,c.map { it.line.topology }.distinct().size)
        assertEquals(2,m.candidates(DemoTrainDataProvider(1).events(1.0),1.0).size)
        assertEquals(1,m.candidates(all,43.0).size)
    }
    @Test fun hysteresisAndManual(){
        val s=ActiveEventSelector()
        assertEquals(g,s.select(all,0.0))
        val second=all[1].copy(estimatedArrivalTime=37.0)
        assertEquals(g,s.select(listOf(second,g),0.0))
        s.step(all,1)
        assertEquals(all[1],s.select(all,0.0))
        s.manual=false
        assertEquals(g,s.select(listOf(g,second.copy(qualityState=Quality.STALE)),0.0))
        assertEquals(all[2],s.select(all.drop(2),43.0))
    }
    @Test fun noDuplicateAlerts(){
        val a=AlertLedger()
        assertTrue(a.accept("g",Phase.APPROACHING,0.0,15))
        repeat(14){assertFalse(a.accept("g",Phase.APPROACHING,it.toDouble(),15))}
        assertTrue(a.accept("g",Phase.APPROACHING,15.0,15))
        assertTrue(a.accept("g",Phase.DATA_STALE,17.0,0))
        assertFalse(a.accept("g",Phase.DATA_STALE,25.0,0))
        assertTrue(a.accept("k",Phase.APPROACHING,20.0,0))
    }
    @Test fun injectedStopDoesNotJump(){
        val before=demo.events(5.0).first()
        demo.inject(3,5.0,before.eventId)
        near(before.progress!!.toDouble(),demo.events(5.0).first().progress!!.toDouble())
        near(0.0,demo.events(18.0).first().train.speedMetersPerSecond)
        assertTrue(demo.events(50.0).first().train.speedMetersPerSecond>0)
    }
    private val csv="""trip_id,stop_sequence,arrival_time,departure_time,meters,observe,service_date,cancelled
G,1,23:58,23:59,1000,0,2026-01-02,0
G,2,00:01,00:03,3000,0,2026-01-02,0
G,3,24:05,24:05,5000,1,2026-01-02,0"""
    private val midnight=LocalDate.parse("2026-01-03").atStartOfDay(china).toEpochSecond().toDouble()
    @Test fun midnightAndDwell(){
        val p=LocalTimetableProvider.parse(csv.toByteArray())
        near(2000.0,p.events(midnight).single().train.positionMeters)
        near(0.0,p.events(midnight+120).single().train.speedMetersPerSecond)
        near(176400.0,secondsOfDay("49:00:00").toDouble())
    }
    @Test fun unknownAndCancelled(){
        val unknown=LocalTimetableProvider.parse(csv.replace("3000","").toByteArray()).events(midnight).single()
        assertNotNull(unknown.progress)
        assertNotNull(unknown.remainingDistance)
        assertTrue(unknown.markerEstimated)
        assertTrue(unknown.train.speedMetersPerSecond>0.0)
        assertEquals(midnight+300,unknown.estimatedArrivalTime!!,.001)
        assertTrue(LocalTimetableProvider.parse(csv.replace("02,0","02,1").toByteArray()).trips.isEmpty())
    }
    @Test(expected=IllegalArgumentException::class) fun invalidTime(){secondsOfDay("15:75:00")}
    @Test(expected=IllegalArgumentException::class) fun invalidSequence(){LocalTimetableProvider.parse(csv.replace("G,3","G,2").toByteArray())}
    @Test fun json(){
        val data="""[{"trip_id":"T","stop_sequence":1,"arrival_time":"12:00","meters":5},{"trip_id":"T","stop_sequence":2,"arrival_time":"12:05","meters":8,"observe":1}]"""
        assertEquals(1,LocalTimetableProvider.parse(data.toByteArray()).trips.size)
    }
    @Test fun gtfs(){
        val bytes=ByteArrayOutputStream()
        ZipOutputStream(bytes).use { z->
            fun file(name:String,text:String){z.putNextEntry(ZipEntry(name));z.write(text.toByteArray());z.closeEntry()}
            file("trips.txt","trip_id,service_id,route_id\nG,S,R")
            file("calendar_dates.txt","service_id,date,exception_type\nS,20260102,1")
            file("stop_times.txt","trip_id,stop_sequence,arrival_time,shape_dist_traveled\nG,1,23:59:00,0\nG,2,24:01:00,1000")
        }
        val p=LocalTimetableProvider.parse(bytes.toByteArray(),midnight)
        near(500.0,p.events(midnight).single().remainingDistance!!)
    }
}
