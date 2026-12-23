# 开源项目核查

2026-12-20 通过 GitHub API 读取六个公开仓库的元数据、递归文件树，再按下列提交读取源码。六个仓库都可访问。RailAlert 未复制其代码或图标。0.2 起使用最后一个仓库的公开 GTFS 数据，详见[处理方式与署名](data_sources.md)。下列义务供后续复用前核对。

| 仓库及版本 | 实际检查到的实现与借鉴点 | 许可与数据边界 |
| --- | --- | --- |
| [中国铁路动态地图](https://github.com/Mathewmsj/Dynamic-map-of-China-railways/tree/04235a7) | phase1/time_utils.py 将日期偏移折成累计分钟。phase2/web/app.js 的 segmentFraction 与 interpolatePos 区分区间进度和坐标。采用独立的跨日累计秒，拒绝把站间坐标插值当线路里程。 | MIT，复制时保留版权和许可声明。仓库的列车、地理编码来源需另核。 |
| [Train Radar](https://github.com/sacha9214/train-radar/tree/238d704) | scripts/preprocess-gtfs.ts 整理站时，lib/gtfs.ts 缓存班次并按时间计算区间比例。其 speed 为区间时长倒数，不能当 km/h。 | MIT，保留版权和许可。SNCF 等上游数据独立授权。 |
| [OSRD](https://github.com/OpenRailAssociation/osrd/tree/ced6a54) | core/envelope-sim 的 MRSPEnvelopeBuilder.kt 从重叠速度约束生成最低包络。结合[物理、积分与速度包络说明](https://osrd.fr/en/docs/explanation/running_time_calculation/)区分限速和可达速度。本项目未实现牵引曲线或完整制动模型。 | GitHub 未识别单一许可。REUSE.toml 默认 LGPL-3.0-only，有文件例外，LICENSES 另含 Apache-2.0、GPL-3.0-only。复用须逐文件核对、保留通知并履行对应源码及重链接要求。路网输入另核。 |
| [Transitplotter](https://github.com/alec-savoye/transitplotter/tree/7347e7b) | shared/src/kinematics.ts 的 buildCumMeters 与 trapezoidDistance 分开处理累计路径和加速、巡航、减速。 | 该提交未发现根许可证或明确复用许可。仅研究思路，未引入代码或交通机构数据。 |
| [transittraj](https://github.com/UTEL-UIUC/transittraj/tree/c8a45c1) | R/trajectory_constructors.R 支持线性和样条，trajectory_prediction_calc.R 按车次使用正反函数，trajectory_prediction_setup.R 校验输入。启发在非单调路径时拒绝反算。未验证样条精度。 | GPL-3.0，分发受其约束的衍生作品需提供相应源码及许可。AVL 记录的权限独立。 |
| [中国铁路 GTFS](https://github.com/wensimehrp/chinese-railway-gtfs/tree/a926b75) | gen_gtfs.py 用 24×日偏移写跨日站时，calendar_dates 标记开行。所查 stop_times 表头不含 shape_dist_traveled，不能直接得到可靠里程。README 称日更，仓库本次推送日期为 2026-12-20，未验证每日发布连续性。 | CC BY 4.0，复用注明来源、协议链接及改动。说明列出 OSM 坐标与 RailGo-Parser，需分别核查来源和数据使用条件。 |

