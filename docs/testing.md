# 2026-12-20 验证

Windows，Corretto 17，Gradle 8.10.2，AGP 8.8.2，SDK 35。Android 11 API 30 x86_64 AOSP 模拟器，1080×1920，420 dpi，WHPX。

- assembleDebug 成功。apksigner verify 验证 APK v2 签名通过，adb install -r 成功，最终包冷启动 Status ok。
- testDebugUnitTest 共 15 项，失败、错误与跳过均为 0。覆盖单位、匀加减速、停站重启、暂停倍速、修正与进度限制、状态机和实测门槛、多线去重、选择迟滞、提醒去重、故障注入和三种导入格式。
- connectedDebugAndroidTest 共 3 项，失败、错误与跳过均为 0。覆盖重复按键、左右滑动、锁定与解锁、快捷面板和设置、按住详情及释放、过期读数、损坏导入保留原缓存。
- lintDebug 成功，0 错误和 12 警告，涉及依赖版本、Compose 参数命名、默认方向和旧版备份配置。
- 迭代时人工检查模拟器横屏、竖屏、模式切换、重启恢复设置和快捷控制。最后一轮字体及水印检查使用横屏。检查用图片已删除。

尚未在真机验证音量键厂商差异、扬声器、勿扰、中文离线语音、振感、GNSS、后台省电和权限组合。未穷举屏幕比例、长文本、字体缩放、极端负载或超大输入。模拟场景不构成真实线路和安全系统验证。


## 0.2.0 · Android 17

2026-12-20 使用 AOSP x86_64 Android 17 API 37 模拟器。应用仍以 SDK 35 编译和作为 target，运行系统为 17。更新仅测试使用的 Espresso 版本以兼容新系统的输入接口。

- assembleDebug、assembleDebugAndroidTest、testDebugUnitTest 和 lintDebug 均通过。20 项 JVM 测试全部通过，含三类提示音的两种音色、曲线连续性和边界、跨午夜、真实打包数据读取、正晚点修正与撤销。Lint 0 错误、9 警告。APK v2 签名校验通过。
- Android 17 上 connectedDebugAndroidTest 的 5 个用例通过。接入增量修正后的最终包在独立 Qa17 模拟器用 AndroidJUnitRunner 再跑相同 5 个用例，全部通过。含站点选择和三项试听按钮。人工复核了主屏、声音设置、站点选择和北京南图定推算，检查图仅在内存处理。
- 试听了由应用合成器生成的 6 段 PCM。自动化测试验证波形边界与按钮响应，未验证实体手机扬声器、蓝牙输出和中文引擎。图定推算未与现场轨迹校准。
