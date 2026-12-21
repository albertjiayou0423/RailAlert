# 数据接入

在设置的「数据源状态」中选择导入，成功后切至本地时刻表。使用系统文件选择器，无需全盘访问权限。导入文件须有合法使用权。仅缓存最近一次有效文件，可在同一页删除。「授权文件同步」可持续读取指定的站点修正文件。

## CSV / JSON

UTF-8，CSV 第一行写字段名，JSON 为相同字段对象组成的数组。下例为虚构数据，日期省略时采用导入时的北京时间日期，需在对应时段查看。

```csv
trip_id,number,line,direction,screen,stop_sequence,arrival_time,departure_time,meters,observe,model,type,delay_s,limit_kmh
A1,G123,演示线,上行,right,1,18:42:00,18:42:16,125600,0,CRH300BF,高速动车组,0,300
A1,G123,演示线,上行,right,2,18:42:54,18:43:10,128240,1,CRH300BF,高速动车组,0,300
```

必需 trip_id、stop_sequence、到发时间至少一个、唯一非始发观测站 observe=1。meters 是同一线路基准的单调里程，单位米。缺失时只提供到站倒计时，隐藏速度、距离和进度。screen 可取 left 或 right，缺省向右，与上下行独立。service_date 格式 YYYY-MM-DD，cancelled=1 表示停运，delay_s 是整趟车相对图定的秒数修正。时间支持 HH:MM 和 HH:MM:SS，跨日优先写 24:xx 或 48:xx。也识别 18 点以后至次日 6 点前的回绕。异常站序、倒序时间和非单调里程拒绝导入。

## GTFS ZIP

依据 [GTFS Schedule](https://gtfs.org/documentation/schedule/reference/) 的部分字段。要求 trips.txt、stop_times.txt 以及 calendar.txt 或 calendar_dates.txt，可选 routes.txt。按北京时间导入当日和前两个服务日，换日需重新导入。支持例外增开与停运。默认各车终到站为演示观测点，可在 stop_times.txt 指定 observe=1。请先裁剪到相关班次和同一观测范围。

**仅接受里程单位已确认是米的数据。** 优先 meters，其次直接读取 shape_dist_traveled，标准不统一规定单位。相对累计路径距离不等于线路官方公里标。不得将经纬度直线距离作为该字段。手机导入时未实现 shapes 空间匹配、频率发车展开、多时区转换和实时修正。文件及 ZIP 解压总量各限 8 MiB，适用于小范围数据。


## 0.3 车站推算

在设置中心选择「数据源状态 → 推算到站」，按站名或三位电报码搜索。选择站点后自动切换到车站推算。也可直接选数据来源中的「车站推算」，默认北京南 VNP。只展示图定已从上一停站发出、预计尚未到达本站或刚到达 3 秒内的列车。没有在途候选时显示空闲。本站不停的通过车以及时间无效的区间不在范围内。

内置中国铁路 GTFS 的[12 月 21 日时刻表](https://github.com/wensimehrp/chinese-railway-gtfs/releases/tag/gtfs-20261221-054817)与[12 月 20 日轨迹](https://github.com/wensimehrp/chinese-railway-gtfs/releases/tag/gtfs-20261220-065539)，发布者 wensimehrp (Jeremy Gao)，按 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 使用。上游说明站点坐标来自 [OpenStreetMap 贡献者](https://www.openstreetmap.org/copyright)，时刻表经 RailGo-Parser 获取。已从原包提取服务日和到发时间，匹配站点到轨迹，计算距离，剔除异常并按站重新编码。分发时保留署名、来源、许可与更改说明。数据许可不代表发布者认可本产品。

本版索引含 3314 站、99576 条进站区间记录。feed_info 标注起止日期为 2026-12-06 至 2027-03-12，具体日期以每趟车的 calendar_dates 为准，远期可能稀疏。设备使用系统时间换算北京时间，过期后显示超出图定日期。时钟每秒变化不代表有新观测，未接正晚点或临时停运。车次首字母仅用于概略分类。未提供可靠车型、上下行与官方公里标，使用上站至本站、图定到站时刻、观测站和“到站”标记代替。进度按上站向本站从左到右绘制。

本期时刻包的 shapes.txt 只有表头。仅当前包没有轨迹引用时，可用最后一个参数指定前一天的轨迹包，按车次及完整有序停站表匹配唯一轨迹。若时刻包本身含轨迹，请省略此参数。更新内置包需要安装 Python 3、NumPy 并下载上述项目同结构的 output_gtfs.zip，在项目根目录执行以下命令后重新编译安装。仓库仅保存处理后的索引，并未打包完整原始数据。设备不自动联网更新。

```
python tools/compile_feed.py day21/output_gtfs.zip app/src/main/assets/rail day20/output_gtfs.zip
python tools/verify_feed.py
```

## 0.3 车站修正 JSON

先选定观测站，使用同页「导入 JSON / CSV / GTFS ZIP」。顶层对象用于修正，原时刻表 JSON 数组仍用于自定义班次。只应导入有权使用的信息。示意数据如下，观测时间必须替换成真实有效的 ISO 8601 时间。

```json
{"station":"北京南","mode":"snapshot","revision":1,"changes":{"20261220/G850":{"observed":"2026-12-20T20:39:00+08:00","depart_s":60,"arrive_s":90}}}
```

键为始发服务日 YYYYMMDD 和车次号。depart_s 为上一停站发车偏移秒数，arrive_s 为观测站到达偏移秒数，正数晚点，负数提前。省略到达偏移时与发车偏移相同。cancelled 为 true 则移出候选。数据仅在内存生效，重新选站、重置设置或结束进程会清除。快照替换全部修正，补丁只替换指定项，null 恢复图定。

```json
{"station":"北京南","mode":"patch","base":1,"revision":2,"changes":{"20261220/G850":null}}
```

同版本重复导入无效。旧版、站名不符、车次无法唯一匹配、时间倒序、观测超过 15 分钟或版本断档拒绝整次更新。过期修正不再显示精确预测。补丁断档需新快照。仅接收上述本地格式，未直连任何网站。

## 持续读取授权文件

选择车站，再切换到「授权文件同步 → 选择实时修正文件」。首次需要完整快照。前台每 30 秒重读同一份 UTF-8 JSON，文件上限 1 MiB。修改内容必须提高版本号，包括重新格式化。修正只作用于匹配班次，其他班次仍按图定显示。仅在有外部程序维护该文件时才有新信息。

文件失效、版本冲突或读取失败时暂停显示预测，重试间隔从 30 秒逐步延长到 15 分钟。也可手动重试。切换车站、切换数据源、停止同步或结束进程会解除关联。重启需重新选择文件。
