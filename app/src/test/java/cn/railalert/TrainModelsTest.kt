package cn.railalert

import org.junit.Assert.*
import org.junit.Test

class TrainModelsTest {
    @Test fun trackerHistory(){
        val day="2026-12-22"
        val body="""{"ok":true,"data":{"trainCode":{"prefix":"G","number":123},
            "items":[{"serviceDay":20809,"emuId":1687}],
            "emuCodeMappings":{"1687":"CR400BF-GS-5355"}}}"""
        val record=TrainModels.parseTrackerHistory(body,ModelKey("G123",day))!!
        assertEquals("CR400BF-GS",record.model)
        assertEquals("Open CRH Tracker",record.source)
        assertNull(TrainModels.parseTrackerHistory(body,ModelKey("G124",day)))
        assertNull(TrainModels.parseTrackerHistory(body,ModelKey("G123","2026-12-23")))
    }
    @Test fun trackerReference(){
        val body="""{"ok":true,"data":{"requestTrainCode":{"prefix":"G","number":123},
            "referenceModels":[{"model":"CR400BF-GS"}]}}"""
        assertTrue(TrainModels.parseTrackerReference(body,ModelKey("G123","2026-12-22"))!!.reference)
        assertNull(TrainModels.parseTrackerReference(body,ModelKey("G124","2026-12-22")))
    }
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
