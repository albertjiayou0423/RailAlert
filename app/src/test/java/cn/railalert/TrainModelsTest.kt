package cn.railalert

import org.junit.Assert.*
import org.junit.Test

class TrainModelsTest {
    @Test fun exactDayAndNumber(){
        val body="""[{"date":"2026-12-21 19:25","emu_no":"CR400BFGS5444","train_no":"G123"},
            {"date":"2026-12-20 19:25","emu_no":"CR400AF1234","train_no":"G123"}]"""
        val record=TrainModels.parse(body,ModelKey("G123","2026-12-21"))!!
        assertEquals("CR400BFGS",record.model)
        assertNull(TrainModels.parse(body,ModelKey("G124","2026-12-21")))
        assertNull(TrainModels.parse(body,ModelKey("G123","2026-12-22")))
    }
    @Test fun ambiguous(){
        val body="""[{"date":"2026-12-21","emu_no":"CR400AF1234","train_no":"G1"},
            {"date":"2026-12-21","emu_no":"CR400BF1235","train_no":"G1"}]"""
        assertNull(TrainModels.parse(body,ModelKey("G1","2026-12-21")))
    }
}
