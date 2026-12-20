# RailAlert

Android 单车全屏终端，用于离线模拟和辅助观测。主屏默认横屏，采用设计稿的黑底、绿底车次、黄底倒计时、红蓝方向进度条和蓝色时钟。浅色 SIM 水印覆盖模拟画面。所有演示车次和数值均为虚构。

**没有铁路安全防护认证。不得依据本应用进入或穿越铁路。** 无候选事件不代表附近没有列车。图定资料可能遗漏货车、临客、停运和调度变更。只能在合法公共区域观测。

## 构建与安装

当前开发路径为 `C:\railalert`，开发分支为 `featdev1`。使用 Android Studio 打开工程，或在 JDK 17、Android SDK Platform 35 和 Build Tools 35.0.0 环境下执行以下 PowerShell 命令。最低版本 Android 8.0。

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
.\gradlew.bat connectedDebugAndroidTest
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

设备测试使用专用模拟器，会改动测试安装的偏好和本地缓存。首次构建需要下载依赖。APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。仓库不包含 APK、密钥、演示文稿和验证截图。

## 终端操作

- 点底部时钟进入设置。长按车次以外的区域打开快捷控制，长按车次查看距离、预计时间和来源，松开恢复。
- 默认场景只有 G123。在「模拟控制」切换至「三线重叠」或「手动切车」再操作。音量加或向左滑动切下一趟，音量减或向右滑动切上一趟。避开系统边缘。手动切车后在快捷面板切回 AUTO。
- 快捷控制可锁定触摸，长按右下角“锁定”解锁。锁定期间仍可用音量键。系统返回手势可正常退出。
- 九个场景包含单车、上下行、双线、三线、手动切车、停车重启、晚点、数据中断和定位失效。开始会重新回放，重置停在起点。支持暂停、0.5/1/2/5/10 倍和循环。诊断页可注入故障或新车。
- 顶部红色沿当前事件的屏幕方向增长。到达端点仅说明预计到达。数据失效时隐藏精确读数。低亮脉冲仍可能引起不适，可改用文字或关闭视觉提醒。
- 「设备」按需启动 GNSS、传感器和麦克风，再点停止。GNSS 测量手机位置，传感器数据只用于实验。声音仅求均方根，不保存录音。持续定位需精确位置与通知权限，系统终止后需手动重启。定位不会自动选择铁路。

## 范围与限制

内置离线模拟和[本地时刻表子集](docs/data_sources.md)。没有接入实时服务，没有联网权限。非模拟模式需要用户提供可靠的沿线里程和观测点。后台多车处理指终端前台运行时并行管理候选，离开应用不持续发出列车提醒。语音依赖设备离线中文 TTS 引擎。当前无全路网拓扑匹配、自动定位选线或实测判定链路。

[架构](docs/architecture.md) · [预测模型](docs/prediction_model.md) · [测试](docs/testing.md) · [网页研究](docs/reference_research.md) · [开源核查](docs/open_source_review.md) · [字体和依赖](LICENSES.md)

