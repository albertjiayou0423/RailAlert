package cn.railalert

import org.junit.Assert.assertEquals
import org.junit.Test

class TrainSpeechTest {
    @Test fun newPassengerPrefixes(){
        assertEquals("普速旅客列车",passengerTrainType("V1559"))
        assertEquals("普通旅客快车",passengerTrainType("V6101"))
        assertEquals("普通旅客慢车",passengerTrainType("V7101"))
        assertEquals("快速旅客列车",passengerTrainType("N123"))
        assertEquals("维一五五九",spokenTrainNumber("V1559"))
        assertEquals("恩一二三",spokenTrainNumber("N123"))
    }
    @Test fun customSpeech(){
        assertEquals("高一二零三上行，剩余五秒",
            expandTemplate("{车次}{方向}，剩余{倒计时}秒","G1203","上行",5.0))
        assertEquals("动二二八",expandTemplate("{车次}{方向}","D228","--",0.0))
    }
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
        assertEquals("高一二三",spokenTrainNumber("G123"))
        assertEquals("动二二八斜杠二二九",spokenTrainNumber("D228/229"))
        assertEquals("城一 直二特三快四市五游六临七",spokenTrainNumber("C1 Z2T3K4S5Y6L7"))
        assertEquals("X一二三",spokenTrainNumber("X123"))
    }
}
