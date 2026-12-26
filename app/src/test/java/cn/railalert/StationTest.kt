package cn.railalert

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.math.abs

class StationTest {
    @Test fun synchronizedInputAndRecovery()=kotlinx.coroutines.runBlocking {
        val day=LocalDate.of(2026,12,20)
        val time=day.atStartOfDay(china).toEpochSecond()+120
        val board=StationBoard("观测",listOf(Segment("G","G1",setOf("20261220"),"上站",0,600,12000.0,"peers")),day)
        var text="""{"station":"观测","mode":"snapshot","revision":12,"changes":{"20261220/G1":{"observed":"${java.time.Instant.ofEpochSecond(time)}","arrive_s":30}}}"""
        val provider=StationFileProvider(board,{text.byteInputStream()},{time})
        assertTrue(provider.events(time.toDouble()).isEmpty())
        assertEquals(12L,provider.refresh(0))
        assertEquals(12L,provider.refresh(12))
        text=text.replace("30}","40}")
        assertTrue(runCatching {provider.refresh(12)}.isFailure)
        val event=provider.events(time.toDouble()).single()
        assertEquals("同区间估算",event.basis)
        assertEquals(Quality.DELAY_ADJUSTED,event.qualityState)
        text="""{"station":"观测","mode":"patch","revision":13,"base":11,"changes":{}}"""
        assertTrue(runCatching {provider.refresh(12)}.isFailure)
        assertEquals(12L,provider.revision)
        text="""{"station":"观测","mode":"patch","revision":13,"base":12,"changes":{"20261220/G1":null}}"""
        assertEquals(13L,provider.refresh(12))
        assertEquals(Quality.SCHEDULE_ESTIMATED,provider.events(time.toDouble()).single().qualityState)
        assertEquals(900,provider.retrySeconds(20))
    }

    @Test fun timeOnlyService() {
        val day=LocalDate.of(2026,12,20)
        val now=day.atStartOfDay(china).toEpochSecond()+10.0
        val event=StationBoard("观测",listOf(Segment("A","G1",setOf("20261220"),"前站",0,120,null,"schedule")),day)
            .events(now).single()
        assertEquals(110.0,event.estimatedArrivalTime!!-now,.001)
        assertNotNull(event.progress)
        assertNotNull(event.remainingDistance)
        assertTrue(event.train.speedMetersPerSecond>0.0)
        assertTrue(event.markerEstimated)
        assertEquals("按图定时长和车次速度等级估算区间距离",event.basis)
    }
    @Test fun versionedStationChanges(){
        val date=LocalDate.of(2026,12,20)
        val original=StationBoard("测试站",listOf(Segment("A","G1",setOf("20261220"),"上站",0,3600,60000.0)),date)
        val now=date.atStartOfDay(china).toEpochSecond()+1200
        val stamp=java.time.Instant.ofEpochSecond(now)
        val snapshot="""{"station":"测试站","mode":"snapshot","revision":1,"changes":{"20261220/G1":{"observed":"$stamp","arrive_s":180}}}"""
        val board=original.corrected(snapshot,now)
        fun current(b:StationBoard)=b.events(now.toDouble()).single()
        assertEquals(current(original).eventId,current(board).eventId)
        assertEquals(180.0,current(board).estimatedArrivalTime!!-current(original).estimatedArrivalTime!!,.001)
        assertEquals(Quality.DELAY_ADJUSTED,current(board).qualityState)
        assertEquals(Quality.STALE,board.events(now+901.0).single().qualityState)
        val cancel="""{"station":"测试站","mode":"patch","revision":2,"base":1,"changes":{"20261220/G1":{"observed":"$stamp","cancelled":true}}}"""
        assertTrue(runCatching { original.corrected(cancel,now) }.isFailure)
        assertTrue(runCatching { board.corrected(cancel.replace("测试站","其他站"),now) }.isFailure)
        val next=board.corrected(cancel,now)
        assertTrue(next.events(now.toDouble()).isEmpty())
        assertEquals(next.updates,next.corrected(cancel,now).updates)
        val clear="""{"station":"测试站","mode":"patch","revision":3,"base":2,"changes":{"20261220/G1":null}}"""
        assertEquals(current(original),current(next.corrected(clear,now)))
    }
    @Test fun signalAssets(){
        val hashes=Chime.entries.map {
            val bytes=File("src/main/assets/chimes",it.asset+".pcm").readBytes()
            assertTrue(bytes.size in 1000..96000 && bytes.size%2==0)
            bytes.contentHashCode()
        }
        assertEquals(Chime.entries.size,hashes.distinct().size)
        assertEquals(Chime.UNKNOWN,Chime.forState(Phase.DATA_STALE))
        assertEquals(Chime.PASS,Chime.forState(Phase.PASSED_ESTIMATED))
    }

    @Test fun smoothBoundedTrajectory(){
        val curve=RunningCurve.fit(70000.0,1200.0,"G123")!!
        assertEquals(0.0,curve.at(0.0).speed,1e-6)
        assertEquals(0.0,curve.at(1200.0).speed,1e-6)
        assertEquals(70000.0,curve.at(1200.0).distance,1e-6)
        val samples=(0..1200).map { curve.at(it.toDouble()) }
        assertTrue(samples.subList(300,900).map { it.speed }.distinct().size>20)
        for(t in 200..1000 step 7){
            val v=(curve.at(t+.001).distance-curve.at(t-.001).distance)/.002
            assertEquals(curve.at(t.toDouble()).speed,v,1e-5)
            assertEquals(t.toDouble(),curve.secondsAt(curve.at(t.toDouble()).distance/curve.length),1e-5)
        }
        assertTrue(samples.zipWithNext().all { (a,b)->b.distance>=a.distance })
        assertTrue(samples.all { it.acceleration in -.92.. .82 && it.speed in 0.0..100.0 })
        assertNull(RunningCurve.fit(75000.0,400.0,"G123"))
        assertNull(RunningCurve.fit(2500.0,20.0,"K123"))
    }

    @Test fun midnightAndServiceDays(){
        val date=LocalDate.of(2026,12,20)
        val board=StationBoard("测试站",listOf(Segment("A","G123",setOf("20261219"),"上站",85500,87300,60000.0)),date)
        val midnight=date.atStartOfDay(china).toEpochSecond().toDouble()
        val e=board.events(midnight).single()
        assertEquals(900.0,e.estimatedArrivalTime!!-midnight,.001)
        assertTrue(e.progress!! in .4f.. .6f)
        assertEquals(Quality.SCHEDULE_ESTIMATED,e.qualityState)
        assertTrue(board.events(midnight+904).isEmpty())
        assertTrue(board.events(midnight+86400).isEmpty())
    }

    @Test fun overnightMileageFallback(){
        val index=StationIndex { File("src/main/assets/rail",it).inputStream() }
        val board=index.load("NMD")
        val leg=board.segments.single { it.number=="V1559" }
        assertTrue(leg.method in setOf("pair","mileage"))
        val day=LocalDate.parse(leg.dates.first(),java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
        val now=day.atStartOfDay(china).toEpochSecond()+leg.depart+600.0
        val event=board.events(now).single { it.train.trainNumber=="V1559" }
        assertTrue(event.train.speedMetersPerSecond>0)
        assertNotNull(event.marker)
        assertTrue(event.remainingDistance!!>0)
        assertEquals("京通铁路",event.line.name)
    }

    @Test fun packagedSchedule(){
        val index=StationIndex { File("src/main/assets/rail",it).inputStream() }
        assertTrue(index.stations.size>2000)
        val board=index.load("VNP")
        assertEquals("北京南",board.station)
        assertTrue(index.valid(board.edition))
        assertFalse(index.valid(board.edition.plusYears(2)))
        val noon=board.edition.atTime(12,0).atZone(china).toEpochSecond().toDouble()
        assertTrue(board.events(noon).any { it.progress!=null })
    }
}
