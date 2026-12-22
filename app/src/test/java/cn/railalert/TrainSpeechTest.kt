package cn.railalert

import org.junit.Assert.assertEquals
import org.junit.Test

class TrainSpeechTest {
    @Test fun countdownStages(){
        assertEquals(Chime.EARLY,Chime.countdown(60.0))
        assertEquals(Chime.SOON,Chime.countdown(30.0))
        assertEquals(Chime.NEAR,Chime.countdown(15.0))
        assertEquals(Chime.IMMINENT,Chime.countdown(5.0))
        assertEquals(null,Chime.countdown(61.0))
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
