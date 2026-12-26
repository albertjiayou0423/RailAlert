package cn.railalert

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import org.junit.*
import org.junit.Assert.*

class TerminalTest {
    @get:Rule val rule=createAndroidComposeRule<MainActivity>()
    private val vm get()=ViewModelProvider(rule.activity)[TerminalModel::class.java]
    private val s get()=vm.screen.value
    private fun change(k:String,v:Int=0)=rule.runOnIdle { vm.send(Action.Change(k,v)) }
    private fun volume(){
        rule.runOnIdle {
            for(i in 0..3) rule.activity.dispatchKeyEvent(KeyEvent(1L,2L,KeyEvent.ACTION_DOWN,24,i))
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,24))
        }
    }
    @Before fun init(){
        rule.waitUntil(8000){s.read.id!="demo"}
        check(rule.activity.packageName=="cn.railalert.qa") { "Use -PisolatedQa" }
        change("confirm")
        change("scene",3);change("pause")
    }
    @Test fun offTrackWarning(){
        rule.runOnIdle { vm.send(Action.Open(Page.DATA)) }
        change("source",4)
        rule.waitUntil(8000){s.info.contains("设定观测点需要精确位置")}
        rule.waitForIdle()
        rule.runOnIdle {
            vm.observeHere(android.location.Location("test").apply {
                latitude=0.0
                longitude=0.0
                accuracy=5f
                elapsedRealtimeNanos=android.os.SystemClock.elapsedRealtimeNanos()
            })
        }
        rule.waitUntil(15000){s.notice?.text==OFF_TRACK || s.info.contains(OFF_TRACK)}
        rule.runOnIdle { vm.send(Action.Open(Page.HOME)) }
        rule.onNodeWithText(OFF_TRACK).assertIsDisplayed()
        assertEquals("--:--",s.read.eta)
    }
    @Test fun settingsNavigation(){
        rule.runOnIdle { vm.send(Action.Open(Page.MENU)) }
        for(item in categories){
            rule.onNodeWithText(item.title).performScrollTo().performClick()
            rule.waitUntil(3000){s.page==item}
            if(item==Page.AUDIO) for(child in subpages){
                rule.onNodeWithText(child.title).performScrollTo().performClick()
                rule.waitUntil(3000){s.page==child}
                rule.onNodeWithText("返回声音").performClick()
                rule.waitUntil(3000){s.page==Page.AUDIO}
            }
        }
    }
    @Test fun keysSwipeAndLock(){
        val first=s.read.id
        volume()
        assertTrue(s.read.mode.contains("2/3"))
        rule.onRoot().performTouchInput { swipe(percentOffset(.2f,.6f),percentOffset(.8f,.6f),200) }
        rule.waitUntil(3000){s.read.id==first}
        rule.onRoot().performTouchInput { swipe(percentOffset(.8f,.6f),percentOffset(.2f,.6f),200) }
        assertNotEquals(first,s.read.id)
        change("lock")
        val old=s.read.id
        rule.onRoot().performTouchInput { swipe(percentOffset(.8f,.6f),percentOffset(.2f,.6f),200) }
        assertEquals(old,s.read.id)
        volume()
        assertNotEquals(old,s.read.id)
        rule.onRoot().performTouchInput {
            val panelWidth=minOf(width.toFloat(),height*16f/9f)
            val panelHeight=panelWidth*9/16
            down(androidx.compose.ui.geometry.Offset((width-panelWidth)/2+panelWidth*.89f,
                (height-panelHeight)/2+panelHeight*.83f))
        }
        rule.waitUntil(4000){!s.read.locked}
        rule.onRoot().performTouchInput { up() }
    }
    @Test fun quickAndRelease(){
        rule.onRoot().performTouchInput { longClick(center) }
        rule.onNodeWithText("完整设置").assertIsDisplayed().performClick()
        rule.onNodeWithText("屏幕方向").assertIsDisplayed()
        rule.runOnIdle { vm.send(Action.Back) }
        rule.onRoot().performTouchInput { down(percentOffset(.22f,.10f));advanceEventTime(700);moveBy(androidx.compose.ui.geometry.Offset.Zero) }
        rule.waitUntil(3000){s.page==Page.DETAIL}
        rule.onNodeWithText("当前 / 候选").assertIsDisplayed()
        rule.onNodeWithText("车型").assertIsDisplayed()
        rule.onNodeWithText("类型").assertIsDisplayed()
        rule.onRoot().performTouchInput { up() }
        rule.waitUntil(3000){s.page==Page.HOME}
        change("scene",7)
        change("rate",4)
        rule.waitUntil(5000){s.read.phase==Phase.DATA_STALE}
        assertEquals("--:--",s.read.eta)
        assertNull(s.read.progress)
    }
    @Test fun importFailureKeepsCache() {
        val data="trip_id,stop_sequence,arrival_time,meters,observe\nA,1,00:00,0,0\nA,2,24:00,8000,1"
        rule.runOnIdle {
            vm.send(Action.Open(Page.DATA))
            vm.load(true){data.toByteArray()}
        }
        rule.waitUntil(5000){s.read.train=="A"}
        rule.runOnIdle { vm.load(true){"not a timetable".toByteArray()} }
        rule.waitUntil(5000){s.info.any { it.contains("导入失败") }}
        assertEquals("A",s.read.train)
        change("clear")
        change("source",0)
    }
    @Test fun selectBundledStation() {
        change("source",3)
        rule.runOnIdle {vm.send(Action.Open(Page.DATA))}
        rule.waitUntil(10000){s.stations["VNP"]=="北京南"}
        rule.onNodeWithText("推算到站").performClick()
        rule.onNodeWithText("上海虹桥").performClick()
        rule.waitUntil(5000){s.station=="AOH" && s.read.source=="图定推算" && s.read.updated!="--"}
        assertTrue(s.read.reason.isEmpty() || s.read.reason=="超出图定日期")
        change("source",0)
    }
    @Test fun previewAllSignals(){
        rule.runOnIdle {vm.send(Action.Open(Page.AUDIO))}
        for(sound in Chime.entries) {
            rule.onNodeWithText(sound.label).performClick()
            Thread.sleep(580)
        }
        assertEquals(Page.AUDIO,s.page)
    }
    @Test fun speechLanguageRatePitchAndInstalledVoices(){
        Thread.sleep(13000)
        assertTrue("已枚举音色：${s.chineseVoices} / ${s.englishVoices}",s.chineseVoices.size>1 || s.englishVoices.size>1 ||
            s.chineseVoices.firstOrNull()?.startsWith("无离线")==true ||
            s.englishVoices.firstOrNull()?.startsWith("无离线")==true ||
            s.chineseVoices.firstOrNull()?.contains("暂不可用")==true)
        assertTrue(s.chineseVoices.isNotEmpty())
        assertTrue(s.englishVoices.isNotEmpty())
        val cnIndex=if(s.chineseVoices.size>1) 1 else 0
        val enIndex=if(s.englishVoices.size>1) 1 else 0
        change("voiceCn",cnIndex)
        change("voiceEn",enIndex)
        change("speechLanguage",1)
        change("speechRate",125)
        change("speechPitch",110)
        rule.waitUntil(5000){s.value("speechLanguage")==1 && s.value("speechRate")==125 && s.value("speechPitch")==110}
        assertEquals(cnIndex,s.value("voiceCn"))
        assertEquals(enIndex,s.value("voiceEn"))
    }
    @Test fun feedbackHasOneSlotAndClearsOnNavigation(){
        rule.runOnIdle {vm.send(Action.Open(Page.SYSTEM))}
        change("erase")
        rule.onNodeWithText("已清空日志").assertIsDisplayed()
        rule.runOnIdle {vm.send(Action.Open(Page.AUDIO));vm.error("请检查文件格式");vm.error("请检查文件格式")}
        rule.waitUntil(3000){s.notice?.warning==true}
        rule.onAllNodesWithText("请检查文件格式").assertCountEquals(1)
        rule.runOnIdle {vm.send(Action.Open(Page.DISPLAY))}
        assertNull(s.notice)
    }
    @Test fun syncRecoversWithoutRestart(){
        rule.runOnIdle {vm.send(Action.Open(Page.DATA))}
        rule.waitUntil(10000){s.stations.containsKey("VNP")}
        change("source",2)
        var payload="malformed"
        rule.runOnIdle {vm.watch {payload.byteInputStream()}}
        rule.waitUntil(5000){s.syncFailed}
        assertEquals("--:--",s.read.eta)
        payload="""{"mode":"snapshot","station":"北京南","revision":1,"changes":{}}"""
        change("retry")
        rule.waitUntil(5000){!s.syncFailed && s.info.any {it.startsWith("版本 1")}}
        change("unwatch")
        assertFalse(s.watching)
        assertNull(s.read.progress)
        change("source",0)
    }
    @Test fun disabledControlsAndReset(){
        change("keys",0)
        change("swipe",0)
        val id=s.read.id
        rule.onRoot().performTouchInput { swipe(percentOffset(.8f,.6f),percentOffset(.2f,.6f),200) }
        assertEquals(id,s.read.id)
        change("defaults")
        rule.onNodeWithText("取消").performClick()
        assertEquals(0,s.value("keys"))
        change("defaults")
        rule.onNodeWithText("确认恢复").performClick()
        assertEquals(1,s.value("keys"))
        assertEquals(1,s.value("swipe"))
    }
}
