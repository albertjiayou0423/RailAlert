package cn.railalert

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class TrackTest {
    @Test fun projectAndReject(){
        val tracks=TrackIndex { File("src/main/assets/rail",it).inputStream() }
        assertNull(tracks.locate(0.0,0.0))
        val match=requireNotNull(tracks.locate(39.865,116.379))
        assertEquals("VNP",match.code)
        assertTrue(match.fractions.values.all {it in 0.0..1.0})
    }
    @Test fun waysideProjection(){
        val tracks=TrackIndex { File("src/main/assets/rail",it).inputStream() }
        val match=requireNotNull(tracks.locate(34.24605,113.77032))
        assertTrue("WCN" in match.codes)
        assertTrue(match.fractions.values.any { it in .01.. .99 })
    }
    @Test fun lineAndDirection(){
        val index=StationIndex { File("src/main/assets/rail",it).inputStream() }
        val board=index.load("VNP")
        val line=board.segments.first {it.from=="天津南" && it.ref!=null}.ref!!
        assertEquals("京沪高速铁路",line.name)
        assertEquals("上行",line.direction)
        assertEquals("下行",LineRef("京沪高速线",0,122).direction)
    }
    @Test fun crossingTime(){
        val date=LocalDate.of(2026,12,21)
        val now=date.atStartOfDay(china).toEpochSecond().toDouble()
        val leg=Segment("1","G1",setOf("20261221"),"甲",0,1800,50000.0)
        val point=TrackPoint("A",mapOf("1@1800" to .4))
        val board=StationBoard("乙",listOf(leg,leg.copy(id="2")),date,point)
        val event=board.events(now+10).single()
        val crossing=event.estimatedArrivalTime!!
        assertEquals(20000.0,RunningCurve.fit(50000.0,1800.0,"G1")!!.at(crossing-now).distance,.01)
        assertTrue(board.events(crossing+4).isEmpty())
    }
}
