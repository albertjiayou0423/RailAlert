# 结构

单 app 模块，代码在 app/src/main/java/cn/railalert。Engine.kt 和 Timetable.kt 不依赖 Android 界面。TrainDataProvider 给出各线路事件，MultiLineEventManager 保留独立事件，ActiveEventSelector 每次选一项。WarningMachine 和 AlertLedger 对全部候选计算状态和提醒。TerminalModel 用 StateFlow 发布 Screen，接收 Action，短时设备指令走 Channel。

模拟使用单调时钟，每 100 ms 采样。后台停止终端渲染和提醒，返回时按已流逝时间重新计算。持续定位另由 LocationService 显式启动，进程被杀不会自动重启。设备页检查请求标记与实际服务状态。传感器和麦克风离开前台时停止。位置仅存内存，不上传。

导入在 IO 协程解析，成功后用同目录临时文件替换私有缓存，时刻表插值在 Default 调度器按秒运行。偏好通过 DataStore 保存。诊断与错误记录各保留最近 60 条内存记录。进程重启重新开始所选场景。

终端逻辑画布取自 16:9 设计稿。布局与字体适配在 Terminal.kt，设置组件在 Settings.kt，样式在 Style.kt。数据不经绘制代码反推。SIM 水印只在模拟模式绘制。


StationFileProvider 在 IO 协程中读取用户通过系统文件选择器授权的修正文件，以独立的 StationBoard 校验并合并版本，成功后整体替换。TerminalModel 控制前台轮询、单次在途读取和指数退避。失联时终端隐藏读数。应用不保存同步文件路径，也不向服务器发送信息。
