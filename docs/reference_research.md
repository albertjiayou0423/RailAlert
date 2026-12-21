# 余票网公开页面核查

2026-12-20 只读抽查[首页](https://yupiao.info/)、[日期索引](https://yupiao.info/map_dates.json)、[当日修正](https://yupiao.info/api/delay/live)与页面引用的 [delay.js](https://yupiao.info/map/delay.js) 和 [dates.js](https://yupiao.info/map/dates.js)。各取一次，未执行轮询。没有将响应打包进仓库。

首页将图定模式解释为根据 12306 当日时刻表推算，实况 / 高亮加入车站大屏与正晚点信息。限速参考 OSM 和运营修正，站间用加减速模拟，会让和待避可能是推定。不能视作车载 GPS 或实测通过。

- 日期索引返回 HTTP 200，generated_at 为 2026-12-20T05:34:54+00:00，default 为 2026-12-20。dates 元素包含 date、带版本查询参数的 file、selectable、reason 等。响应给出 ETag、Last-Modified、Cache-Control no-cache。
- 当日修正返回 HTTP 200，v=1、mode=full、rev=29962800、base_rev=0、ts=1797768028.143、bj_time=2026-12-20T20:00:28+08:00。另含 date、stats、stations、runs。HTTP Date 比该业务时间晚约 15 秒。Cache-Control 为 no-cache，X-Delay-Cache 为 MISS。一次样本不能推断稳定延迟。
- 脚本标明当天按 60000 ms 调度，携带 date 和 since 请求增量，合并前比较 base_rev，历史日期优先静态归档。此次未抓增量。客户端逻辑随网站更新可能改变。
- 所查页面未找到允许第三方持续拉取或再分发数据的明确开放条款。CORS 及网页可见性不能代替授权。0.2 版无 INTERNET 权限。未来须先核实授权、限频和缓存条件，再实现版本断档重取、时间校验、退避及失效提示。


## 0.2 前端实现复核

复查公开 [motion.js](https://yupiao.info/map/motion.js) 的 legRun 和 [delay.js](https://yupiao.info/map/delay.js) 的 buildTrainDelay、applyDelayPatch。前者用时间和里程的归一化样本，按时间二分找区间，处理停站平台及进出站过渡。缺曲线时，仍按分段时间和距离计算。未能从客户端确定服务端拟合细节。后者保留图定基线，分别管理到发偏移、停运和观测时刻。增量校验日期、当前修订和基础修订，存在断档时请求重同步。网页还包含推定技术停车的处理。

RailAlert 使用独立的解析速度曲线、按站的本地版本修正，不复制网站代码或数据，不将推定会让或停车当实测。B 站搜索页返回验证码，公开检索未找到可核实的作者算法视频，未将视频作为证据。
