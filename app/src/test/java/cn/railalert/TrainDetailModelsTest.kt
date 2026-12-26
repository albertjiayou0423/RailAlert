package cn.railalert

import org.junit.Assert.*
import org.junit.Test

class TrainDetailModelsTest {
    @Test fun assignedModelWinsAndFormationIsClearlySeparate() {
        val key=ModelKey("G123","2026-12-26")
        val assigned="""{"status":true,"data":{"trainDetail":{"stationTrainCodeAll":"G123","stopTime":[{"stationTrainCode":"G123","train_style":"CR400AF_S","jiaolu_train_style":"25T"}]}}}"""
        val model=TrainDetailModels.parse(assigned,key)!!
        assertEquals("CR400AF_S",model.model)
        assertFalse(model.reference)
        assertEquals("CR400AF S",displayModelLabel(model,null))

        val formation="""{"status":true,"data":{"trainDetail":{"stationTrainCodeAll":"Z225/Z228","stopTime":[{"stationTrainCode":"Z225","train_style":"","jiaolu_train_style":"25TAC380V"}]}}}"""
        val coach=TrainDetailModels.parse(formation,ModelKey("Z225","2026-12-26"))!!
        assertEquals("25TAC380V",coach.model)
        assertTrue(coach.reference)
        assertEquals("车厢编组 25TAC380V",displayModelLabel(coach,null))
    }

    @Test fun refusesWrongTrainAndAmbiguousModels() {
        val wrong="""{"status":true,"data":{"trainDetail":{"stationTrainCodeAll":"Z225","stopTime":[{"stationTrainCode":"Z225","train_style":"CR400AF"}]}}}"""
        assertNull(TrainDetailModels.parse(wrong,ModelKey("Z226","2026-12-26")))
        val ambiguous="""{"status":true,"data":{"trainDetail":{"stationTrainCodeAll":"G123","stopTime":[{"stationTrainCode":"G123","train_style":"CR400AF"},{"stationTrainCode":"G123","train_style":"CR400BF"}]}}}"""
        assertNull(TrainDetailModels.parse(ambiguous,ModelKey("G123","2026-12-26")))
    }
}
