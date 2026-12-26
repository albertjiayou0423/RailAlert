package cn.railalert

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.LocalDate

class PublicDelayTest {
    @Test fun matchAndExpire(){
        val date=LocalDate.of(2026,12,21)
        val now=date.atStartOfDay(china).toEpochSecond()+500
        val board=StationBoard("北京南",listOf(Segment("1","G1",setOf("20261221"),"上站",0,3600,60000.0)),date)
        val body="""{"date":"$date","ts":$now,"rev":1,"mode":"full","v":1,"runs":{"G1|$date":{"stop":0,"s":[["上站",null,1,2,"",$now],["北京南",2,null,1,"",$now]]}}}"""
        fun read(s:String)=PublicDelay.parse(board,s.byteInputStream(),now)
        val next=read(body)
        assertEquals(Adjustment(60,120,false,now),next.updates.entries.values.single())
        val event=next.events(now.toDouble()).single()
        assertEquals(120.0,event.estimatedArrivalTime!!-event.planned!!,.001)
        assertTrue(runCatching { next.fromPublic(StationUpdates(0),now+1) }.isFailure)
        assertEquals(Quality.STALE,next.events(now+901.0).single().qualityState)
        assertTrue(read(body.replace("G1|","G2|")).updates.entries.isEmpty())
        assertTrue(runCatching {read(body.replace("$now","${now-901}"))}.isFailure)
        assertTrue(runCatching {read(body.replace("full","patch"))}.isFailure)
    }
    @Test fun previousDayDeparture(){
        val day=LocalDate.of(2026,12,21)
        val now=day.atStartOfDay(china).toEpochSecond()+100
        val board=StationBoard("乙",listOf(Segment("1","G1",setOf("20261220"),"甲",86000,87000,12000.0)),day)
        val body="""{"date":"$day","ts":$now,"rev":1,"mode":"full","v":1,"runs":{"G1|2026-12-20":{"s":[["甲",null,1.5,2,"",$now]]}}}"""
        val next=PublicDelay.parse(board,body.byteInputStream(),now)
        assertEquals(Adjustment(90,90,false,now,arrivalObserved=false),next.updates.entries["20261220/G1"])
        assertEquals("余票网推算",next.events(now.toDouble()).single().dataSource)
    }
    @Test fun capturedFeed(){
        val file=System.getenv("RAIL_SNAPSHOT")?.let(::File)?:return
        val index=StationIndex { File("src/main/assets/rail",it).inputStream() }
        val board=PublicDelay.parse(index.load("VNP"),file.inputStream(),requireNotNull(System.getenv("RAIL_NOW")).toLong())
        println("Matched "+board.updates.entries.size)
        assertTrue(board.updates.entries.isNotEmpty())
    }
}
