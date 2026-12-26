package cn.railalert

import org.junit.Assert.*
import org.junit.Test

class StationModelsTest {
    @Test fun matchesServiceDayAndStation() {
        val body="""{"status":true,"data":[{"station_train_code":"G123","station_telecode":"BJP",
            "start_train_date":"20261222","train_style":"CR400BF","jiaolu_train_style":"25G"}]}"""
        val key=ModelKey("G123","2026-12-22")
        val result=StationModels.parse(body,key,"BJP")!!
        assertEquals("CR400BF",result.model)
        assertFalse(result.reference)
        assertNull(StationModels.parse(body,key,"VNP"))
        assertNull(StationModels.parse(body,ModelKey("G123","2026-12-21"),"BJP"))
    }
    @Test fun coachIsNotLocomotive() {
        val body="""{"status":true,"data":[{"station_train_code":"V1559","station_telecode":"BJP",
            "start_train_date":"20261222","train_style":null,"jiaolu_train_style":"25G"}]}"""
        val result=StationModels.parse(body,ModelKey("V1559","2026-12-22"),"BJP")!!
        assertEquals("25G",result.model)
        assertEquals("12306 交路车体",result.source)
        assertTrue(result.reference)
    }
}
