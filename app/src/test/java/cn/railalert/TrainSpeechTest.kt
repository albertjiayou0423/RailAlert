package cn.railalert

import org.junit.Assert.assertEquals
import org.junit.Test

class TrainSpeechTest {
    @Test fun soundPalettes(){
        for(chime in Chime.entries) {
            val hashes=(0..5).map { chime.render(it).contentHashCode() }
            assertEquals(6,hashes.distinct().size)
        }
    }
    @Test fun modelValidation(){
        assertEquals("CR400AF",validModel(" CR400AF "))
        assertEquals(null,validModel("高速动车组"))
        assertEquals(null,validModel("<script>"))
    }
    @Test fun prefixes(){
        assertEquals("高123",spokenTrainNumber("G123"))
        assertEquals("动228/229",spokenTrainNumber("D228/229"))
        assertEquals("城1 直2特3快4市5游6临7",spokenTrainNumber("C1 Z2T3K4S5Y6L7"))
        assertEquals("X123",spokenTrainNumber("X123"))
    }
}
