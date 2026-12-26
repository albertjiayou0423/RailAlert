# 数据接口探索

## 2026-12-22 实测

通过无登录请求进行小规模查询。结果受网络、服务版本和查询日期影响。

| 来源 | 实测 | 可用范围 |
| --- | --- | --- |
| [12306 车站大屏](https://mobile.12306.cn/) | 北京 BJP 当日返回 169 条，HTTP 200 | 车次、服务日、到发时刻、交路、车型参考字段。已接入 train_style。 |
| [Open CRH Tracker](https://crh.lihugang.top/docs/api/) | V1559 时刻、G123 历史担当均返回 200，每次成本 1 点 | 时刻、参考车型、历史担当。匿名额度有限。 |
| [rail.re](https://rail.re/) | G123 返回列表，V1559 返回 404 | 动车组担当记录，覆盖有限。 |
| [12306 搜索](https://search.12306.cn/) | V1559 返回 200，列表为空 | 本次无法用于补全。 |
| [12306 开行计划](https://github.com/RailGoApps/RailGo-Parser) | V1559 返回 200，running_list 有日期和 flag | 可核对开行计划。 |
| [12306 经停站](https://github.com/RailGoApps/RailGo-Parser) | V1559 返回 200，含站码和跨日时刻 | 可核对停站顺序。 |
| [国铁吉讯时刻](https://github.com/RailGoApps/RailGo-Parser) | V1559 返回 200，6 站中 5 站 miles 大于零，实时到时均为零 | 可研究站间里程补全，需交叉验证。 |
| [Overpass](https://overpass-api.de/) | 小范围请求返回 502；Kumi 镜像返回 HTML | 此次未取得有效地理 JSON，公共服务可用性不稳定。 |
| [Geofabrik](https://download.geofabrik.de/asia/china.html) | 下载目录返回 200 | 中国 OSM PBF 与分区文件，适合离线加工。数据遵循 [ODbL](https://www.openstreetmap.org/copyright)。 |

## 12306 字段观察

北京南 VNP 样本返回 502 条，其中 502 条的 train_style 非空，498 条的 jiaolu_train_style 非空。北京 BJP 样本中 train_style 有 92 条非空。样本统计不代表全国覆盖率。

- train_style 常见 CR400BF 等动车组标识，也可能包含普速机车担当型号。按车次、车站运营日期和站码精确匹配后作为当日担当车型；跨午夜区间查询时不能把本站日期误当成列车始发服务日。
- jiaolu_train_style 可为 25G、25GDC600V 等客车编组标识，不能据此确认本务机车。V1559 的北京样本只有 25G，train_style 为空；主屏显示“车厢编组 25G”，不把它当作机车型号。
- jiaolu_train 包含交路车次、起终站和时刻，可能包含多趟车。字段不能证明当前车辆位置。
- update_arrive_time、update_start_time 有时等于图定时刻。未验证为实测到发前，不将其作为实时位置或晚点修正。
- base_datetime 是响应中的时间字段，不能代替每趟车的观测时间。

## 里程交叉核对

V1559 在 2026-12-22 的国铁吉讯响应中，北京至四合永的 miles 为 243，后续区间为 150、116、69、165。Open CRH Tracker 的对应累计距离为 0、327、477、593、662、827。12306 四合永站屏的 distance 为 327。首段存在明显差异，后续区间一致。吉讯的 miles 暂不自动用于预测，需确认路径和单位。

## 后续方向

优先用站屏补全参考车型和交路。线路几何可从 Geofabrik 分区 PBF 离线提取，仍需验证轨道连通、坐标系、线路名称及行车路径。OSM 数据需署名并遵循衍生数据库许可要求。几何数据不包含列车实时坐标。

使用 `python tools/probe_data_sources.py --date 2026-12-22` 重跑小规模探测。脚本仅报告状态和结构，不保存完整响应。

# 12306 车次详情车型接口

2026-12-26 对公开小程序接口 `POST https://mobile.12306.cn/wxxcx/wechat/main/travelServiceQrcodeTrainInfo` 做无密钥探测，参数为 `trainCode` 和 `startDay`。G123 当日详情返回 `train_style=CR400AF-S`；Z225 返回空 `train_style`、`jiaolu_train_style=25TAC380V`。因此直接 `train_style` 作为当天担当车型；`jiaolu_train_style` 标成“车厢编组”，说明它描述客车编组，不等同牵引机车担当。请求按车次和始发服务日缓存，异常或空结果不影响其他车型来源。

公开实现也使用该接口读取普通列车车次详情和编组信息：[nonebot-plugin-railwaytools](https://github.com/leaf2006/nonebot-plugin-railwaytools/blob/main/nonebot_plugin_railwaytools/train_info.py)。接口是未公开承诺 SLA 的 12306 小程序接口，响应结构和可访问性可能变化。
