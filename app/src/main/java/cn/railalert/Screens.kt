package cn.railalert

enum class Phase(val caption:String) {
    IDLE("暂无已知接近事件"), EXPECTED("预计接近"), APPROACHING("列车接近"),
    PASSED_ESTIMATED("预计已经过"), PASSED_CONFIRMED("实测经过"),
    DATA_STALE("数据已过期"), UNAVAILABLE("无法估算")
}

data class Readout(
    val id:String="demo", val train:String="G123", val line:String="京广高速铁路",
    val model:String="CRH300BF", val kind:String="高速动车组", val direction:String="上行",
    val distance:String="2.64 KM", val speed:String="250 KM/H", val km:String="K125+600",
    val eta:String="00:38", val time:String="18:42:16", val arrival:String="18:42:54",
    val source:String="SIM", val updated:String="18:42:16", val mode:String="AUTO",
    val phase:Phase=Phase.EXPECTED, val reason:String="", val right:Boolean=true,
    val progress:Float?=.57f, val locked:Boolean=false, val paused:Boolean=false,val basis:String="",val section:String="",
    val planned:String="--",val adjustment:String="未修正",val candidates:String="--",
    val atStation:Boolean=false,val dataNote:String="",val warningBar:Float?=null,
    val window:String=""
)

val examples = Phase.entries.map {
    val bad = it in listOf(Phase.UNAVAILABLE,Phase.DATA_STALE,Phase.IDLE)
    val past = it.name.startsWith("PASSED")
    Readout(phase=it, eta=if(bad) "--:--" else if(past) "00:00" else "00:38",
        progress=if(bad) null else if(past) 1f else .57f)
}

enum class Page(val title:String) {
    HOME("终端"), DETAIL("车次详情"), QUICK("快捷控制"), MENU("设置中心"),
    WORDS("播报文案"), SOUNDS("提示音"), ALERT("预警"), ALERT_MORE("提醒细节"),
    DATA("数据来源"), DATA_MORE("数据管理"), DISPLAY("显示"), AUDIO("声音"),
    HAPTIC("振动"), INPUT("操作"), SIM("模拟"), DEVICE("设备"), GUIDE("新手引导"),
    SYSTEM("关于与帮助"), DEBUG("诊断")
}
data class SettingsGroup(val title:String,val pages:List<Page>)
val settingGroups=listOf(
    SettingsGroup("提醒与数据",listOf(Page.ALERT,Page.DATA)),
    SettingsGroup("显示与操作",listOf(Page.DISPLAY,Page.INPUT)),
    SettingsGroup("声音与振动",listOf(Page.AUDIO,Page.HAPTIC)),
    SettingsGroup("帮助与维护",listOf(Page.SYSTEM))
)
data class GuideStep(val page:Page,val title:String,val body:String)
val guideSteps=listOf(
    GuideStep(Page.HOME,"主页终端","查看车次、线路、倒计时、公里标、车型、类型、速度、方向、时钟和顶部进度。所有读数随当前数据源变化。"),
    GuideStep(Page.DETAIL,"车次详情","长按车次打开详情。这里查看区间、距离、速度、预计时间、车型类型、候选次序、数据来源和推算依据；缺项会说明，不用猜测值填补。"),
    GuideStep(Page.QUICK,"快捷控制","长按终端空白处打开快捷面板。可切 AUTO/MANUAL、控制提示音/振动/视觉提醒、锁定终端或进入完整设置；左右滑动和音量键可切换车次。"),
    GuideStep(Page.MENU,"设置导航","设置分为提醒与数据、显示与操作、声音与振动、帮助与维护。下面会逐页走过可用设置。"),
    GuideStep(Page.ALERT,"预警","选择距离或时间模式并分别设阈值。可开关视觉提醒，选择边框/辉光/涌动，再调整亮度、宽度、速度和幅度；数值步长为 5 且自动保存。提醒细节在下一页。"),
    GuideStep(Page.ALERT_MORE,"提醒细节","设置两种模式各阶段提醒，重复间隔、提醒对象、切车反馈、预计经过提醒和数据异常提醒。"),
    GuideStep(Page.DATA,"数据来源","选择本地时刻表、授权文件同步、车站推算或定位观测。可切混合/直连/仅图定、联网更新、刷新间隔、车型显示和重新定位。"),
    GuideStep(Page.DATA_MORE,"数据管理","手动刷新正晚点、选择或重读授权修正文件、停止同步、导入时刻表/GTFS，或清除导入数据。"),
    GuideStep(Page.DISPLAY,"显示","调整横竖屏、终端字号、日夜模式、应用亮度、保持亮屏、视觉强度和减少动态效果。"),
    GuideStep(Page.INPUT,"操作","设置音量键切车、左右滑动、长按车次详情、长按快捷控制、AUTO/MANUAL 跟踪和手动选择后的恢复时间。"),
    GuideStep(Page.AUDIO,"声音与语音","开关提示音和中文语音，调整音量、语速、音调与语音频率；可进入阶段音色和播报文案分别设置页，也可试听。"),
    GuideStep(Page.SOUNDS,"阶段音色","距离和时间模式的各阶段、经过及异常提示音独立选择。选择试听音色后点试听提示音。"),
    GuideStep(Page.WORDS,"播报文案","逐项编辑阶段、列车接近、经过和异常播报。可使用车次、方向和倒计时占位符。"),
    GuideStep(Page.HAPTIC,"振动","开关振动，设置节奏、时长、间隔和强度，再用测试振动检查设备效果。"),
    GuideStep(Page.SYSTEM,"帮助与维护","这里可以重新运行本导览或恢复默认设置。完成导览不会改动你的设置。")
)
val categories=settingGroups.flatMap { it.pages }
val subpageParents=mapOf(
    Page.SOUNDS to Page.AUDIO,Page.WORDS to Page.AUDIO,
    Page.ALERT_MORE to Page.ALERT,Page.DATA_MORE to Page.DATA,Page.GUIDE to Page.SYSTEM
)
val subpages=subpageParents.keys
val scenes = listOf("单车接近","上下行交替","双线同时","三线重叠","手动切车","停车重启","列车晚点","数据中断","定位失效")
data class Field(val key:String,val title:String,val options:List<String> = emptyList(),val initial:Int=0,
    val range:IntRange?=null,val suffix:String="",val step:Int=1,val optionValues:List<Int>?=null)
private fun flag(key:String,title:String,on:Boolean=true) = Field(key,title,listOf("关","开"),if(on) 1 else 0)
private fun pick(key:String,title:String,choices:String,i:Int=0)=Field(key,title,choices.split("|"),i)
private fun cmd(key:String,title:String)=Field(key,title)
val transport = listOf(cmd("start","开始回放"),cmd("pause","暂停 / 恢复"),cmd("reset","重置"),
    pick("rate","模拟倍速","0.5×|1×|2×|5×|10×",1),flag("loop","循环播放"))
val soundChoices="关闭|接近钟声|玻璃音|通知音|木块音|低击音|结束音|数字音|清脆音"
val pages = mapOf(
    Page.DISPLAY to listOf(pick("orientation","屏幕方向","横屏|竖屏|自动",0),pick("font","终端字号","小|标准|大",0),
        pick("theme","显示模式","标准|日间|夜间",0),
        pick("brightness","应用亮度","跟随系统|40%|60%|80%|100%"),flag("awake","保持亮屏",false),
        pick("intensity","视觉强度","明显|强|极强",2),flag("reduce","减少动态效果",false)),
    Page.INPUT to listOf(flag("keys","音量键切车"),flag("swipe","左右滑动"),flag("detail","长按车次详情"),
        flag("quick","长按快捷控制"),pick("follow","跟踪方式","AUTO|MANUAL"),
        pick("return","手动后恢复 AUTO","从不|15 秒|30 秒|60 秒",1)),
    Page.AUDIO to listOf(flag("tone","提示音"),cmd("soundPage","分阶段提示音"),
        Field("level","应用内音量",initial=50,range=0..100,suffix="%",step=5),
        flag("voice","中文语音",true),
        pick("speechLanguage","播报语言","中文|English"),
        cmd("speechPacks","管理语音包"),cmd("speechSettings","系统语音设置"),cmd("moreVoices","更多英语音色"),
        pick("voiceCn","中文音色","自动|音色 1|音色 2|音色 3|音色 4"),
        pick("voiceEn","英文音色","自动|音色 1|音色 2|音色 3|音色 4"),
        Field("speechRate","语速",initial=100,range=60..160,suffix="%",step=5),
        Field("speechPitch","音调",initial=100,range=80..120,suffix="%",step=5),
        cmd("words","播报内容"),pick("frequency","语音播报","仅接近|状态变化|含定时提醒",1),cmd("play","试听")),
    Page.HAPTIC to listOf(flag("vibrate","振动"),pick("pattern","振动模式","单次|双次|三次|渐强|长短|长振",4),
        pick("buzzDuration","单次振动时长","50 ms|100 ms|200 ms|400 ms|800 ms",2),
        pick("buzzGap","振动间隔","50 ms|100 ms|200 ms|400 ms|800 ms",0),
        pick("buzzStrength","振动强度","明显|强|极强",2),cmd("buzz","测试振动")),
    Page.SOUNDS to listOf(
        pick("sound60","距离模式 · 第一阶段",soundChoices,2),pick("sound30","距离模式 · 第二阶段",soundChoices,3),
        pick("sound15","距离模式 · 第三阶段",soundChoices,4),pick("sound5","距离模式 · 第四阶段",soundChoices,5),
        pick("timeSound60","时间模式 · 进入预警范围",soundChoices,2),pick("timeSound30","时间模式 · 剩余 50%",soundChoices,3),
        pick("timeSound15","时间模式 · 剩余 25%",soundChoices,4),pick("timeSound5","时间模式 · 剩余 10%",soundChoices,5),
        pick("soundPass","经过提示音",soundChoices,6),pick("soundFault","异常提示音",soundChoices,7),
        pick("previewSound","试听音色","接近钟声|玻璃音|通知音|木块音|低击音|结束音|数字音|清脆音",7),cmd("playAlert","试听提示音")),
    Page.ALERT to listOf(pick("alertMode","预警模式","距离模式|时间模式"),
        pick("lead","距离模式阈值","0.5 km|1 km|3 km|5 km|10 km",1),
        pick("timeLead","时间模式阈值","10 秒|20 秒|30 秒|60 秒|120 秒",2),
        flag("visual","视觉提醒"),pick("effect","视觉样式","工业边框|全屏辉光|底部涌动",1),
        Field("borderBrightness","边框亮度",initial=100,range=10..100,suffix="%",step=5),
        Field("borderWidth","边框宽度",initial=15,range=5..30,suffix=" px",step=5),
        Field("glowBrightness","辉光亮度",initial=80,range=10..100,suffix="%",step=5),
        Field("waveSpeed","涌动速度",initial=25,range=5..50,suffix="%",step=5),
        Field("waveHeight","涌动幅度",initial=10,range=5..30,suffix=" px",step=5),
        cmd("alertMore","提醒细节")),
    Page.ALERT_MORE to listOf(
        flag("stage60","距离模式 · 进入预警范围"),
        flag("stage30","距离模式 · 剩余 50%",true),
        flag("stage15","距离模式 · 剩余 25%",false),
        flag("stage5","距离模式 · 剩余 10%",true),
        flag("timeStage60","时间模式 · 进入预警范围",true),
        flag("timeStage30","时间模式 · 剩余 50%",false),
        flag("timeStage15","时间模式 · 剩余 25%",false),
        flag("timeStage5","时间模式 · 剩余 10%",false),
        pick("repeat","重复提醒间隔","关闭|15 秒|30 秒|60 秒"),
        pick("alertScope","提醒对象","全部车次|当前车次"),
        flag("switch","切换车次反馈"),flag("passed","预计经过提醒",true),
        flag("faultAlert","数据异常提醒")),
    Page.WORDS to
        listOf("60","30","15","5","T60","T30","T15","T5","Pass","Fault","Approach")
            .map { flag("voiceRule"+it,"语音",it in listOf("60","T60","Approach")) },
    Page.DATA to listOf(Field("source","数据来源",listOf("本地时刻表","授权文件同步","车站推算","定位观测"),
            initial=3,optionValues=listOf(1,2,3,4)),
        pick("feedMode","推算数据模式","混合模式|余票网直连|仅图定"),
        flag("online","自动更新正晚点"),pick("refreshRate","刷新间隔","5 分钟|10 分钟|15 分钟"),
        flag("showModel","显示车型",true),cmd("point","重新定位观测点"),
        cmd("dataMore","数据与文件管理")),
    Page.DATA_MORE to listOf(cmd("public","刷新正晚点"),cmd("watch","选择修正文件"),
        cmd("retry","重新读取文件"),cmd("unwatch","停止文件同步"),
        cmd("import","导入时刻表 / GTFS"),cmd("clear","清除导入数据")),
    Page.SIM to listOf(Field("scene","演示场景",scenes))+transport,
    Page.DEVICE to listOf(cmd("gps","持续定位 / 停止"),cmd("sensors","实验传感器 / 停止"),cmd("mic","实验音量 / 停止")),
    Page.SYSTEM to listOf(cmd("guide","新手引导"),cmd("defaults","恢复默认设置")),
    Page.DEBUG to listOf("新增列车","多线来车","列车晚点","停车","数据过期","定位失效","网络断开").mapIndexed { i,s->cmd("inject$i","注入 · $s") }+cmd("erase","清空日志")
)
val fields = pages.values.flatten().associateBy { it.key }
val quickFields = listOf("follow","tone","vibrate","visual","pause").map { fields.getValue(it) }+
    listOf(cmd("lock","锁定终端"),cmd("settings","完整设置"))
data class Notice(val text:String,val warning:Boolean)
data class Screen(val read:Readout=Readout(), val page:Page=Page.HOME,
    val prefs:Map<String,Int> = emptyMap(), val info:List<String> = emptyList(),
    val dialog:Boolean=false, val pulse:Long=0, val notice:Notice?=null,
    val stations:Map<String,String> = emptyMap(),val station:String="",
    val watching:Boolean=false,val syncFailed:Boolean=false,val templates:Map<String,String> = emptyMap(),
    val guideActive:Boolean=false,val guideStep:Int=0,
    val chineseVoices:List<String> = listOf("自动"),val englishVoices:List<String> = listOf("自动")) {
    fun value(key:String)=prefs[key]?:fields.getValue(key).initial
}
sealed interface Action {
    data class Station(val code:String):Action
    data class Open(val page:Page):Action
    data class Change(val key:String,val index:Int=0):Action
    data class Template(val key:String,val text:String):Action
    data class Step(val by:Int):Action
    data object Back:Action
}

val templateKeys=listOf("60","30","15","5","T60","T30","T15","T5","Pass","Fault","Approach")
fun templateLabel(key:String)=when(key){
    "Pass"->"预计经过"
    "Fault"->"数据异常"
    "Approach"->"列车接近"
    "60"->"距离模式 · 进入预警范围"
    "30"->"距离模式 · 剩余 50%"
    "15"->"距离模式 · 剩余 25%"
    "5"->"距离模式 · 剩余 10%"
    "T60"->"时间模式 · 进入预警范围"
    "T30"->"时间模式 · 剩余 50%"
    "T15"->"时间模式 · 剩余 25%"
    "T5"->"时间模式 · 剩余 10%"
    else->key
}
fun defaultTemplate(key:String)=when(key){
    "Pass"->"{车次}{方向}，列车预计已经过"
    "Fault"->"{车次}，推算错误"
    "Approach"->"{车次}{方向}，列车接近"
    "T60","T30","T15","T5"->"{车次}{方向}，预计通过，请注意"
    else->"{车次}{方向}，列车接近"
}
fun expandTemplate(text:String,number:String,direction:String,seconds:Double):String =
    text.replace("{车次}",spokenTrainNumber(number))
        .replace("{方向}",direction.takeIf { it in listOf("上行","下行") }?:"")
        .replace("{倒计时}",kotlin.math.ceil(seconds.coerceAtLeast(0.0)).toInt().toString()
            .map { if(it in '0'..'9') "零一二三四五六七八九"[it-'0'].toString() else it.toString() }.joinToString(""))
