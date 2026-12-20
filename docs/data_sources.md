# 数据接入

在设置的「数据源状态」中选择导入，成功后切至本地时刻表。使用系统文件选择器，无需全盘访问权限。导入文件须有合法使用权。仅缓存最近一次有效文件，可在同一页删除。授权实时入口目前明确显示未配置，只有接口、修订号参数和退避计算。

## CSV / JSON

UTF-8，CSV 第一行写字段名，JSON 为相同字段对象组成的数组。下例为虚构数据，日期省略时采用导入时的北京时间日期，需在对应时段查看。

```csv
trip_id,number,line,direction,screen,stop_sequence,arrival_time,departure_time,meters,observe,model,type,delay_s,limit_kmh
A1,G123,演示线,上行,right,1,18:42:00,18:42:16,125600,0,CRH300BF,高速动车组,0,300
A1,G123,演示线,上行,right,2,18:42:54,18:43:10,128240,1,CRH300BF,高速动车组,0,300
```

必需 trip_id、stop_sequence、到发时间至少一个、唯一非始发观测站 observe=1。meters 是同一线路基准的单调里程，单位米。缺失时不出精确结果。screen 可取 left 或 right，缺省向右，与上下行独立。service_date 格式 YYYY-MM-DD，cancelled=1 表示停运，delay_s 是整趟车相对图定的秒数修正。时间支持 HH:MM 和 HH:MM:SS，跨日优先写 24:xx 或 48:xx。也识别 18 点以后至次日 6 点前的回绕。异常站序、倒序时间和非单调里程拒绝导入。

## GTFS ZIP

依据 [GTFS Schedule](https://gtfs.org/documentation/schedule/reference/) 的部分字段。要求 trips.txt、stop_times.txt 以及 calendar.txt 或 calendar_dates.txt，可选 routes.txt。按北京时间导入当日和前两个服务日，换日需重新导入。支持例外增开与停运。默认各车终到站为演示观测点，可在 stop_times.txt 指定 observe=1。请先裁剪到相关班次和同一观测范围。

**仅接受里程单位已确认是米的数据。** 优先 meters，其次直接读取 shape_dist_traveled，标准不统一规定单位。相对累计路径距离不等于线路官方公里标。不得将经纬度直线距离作为该字段。无里程时须自行提供经授权的匹配结果。未实现 shapes 空间匹配、频率发车展开、多时区转换和实时修正。文件及 ZIP 解压总量各限 8 MiB，适用于小范围数据。

