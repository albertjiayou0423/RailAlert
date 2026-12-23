"""Small, read-only availability probes for public railway data sources."""
import argparse
import concurrent.futures
import datetime as dt
import json
import time
import urllib.error
import urllib.parse
import urllib.request


def probes(day):
    query = urllib.parse.urlencode({
        "train_start_date": day.replace("-", ""), "train_station_code": "BJP"
    })
    osm = urllib.parse.urlencode({
        "data": "[out:json][timeout:15];way[railway=rail](39.90,116.40,39.91,116.42);out geom 3;"
    })
    return [
        ("tracker-timetable", "https://crh.lihugang.top/api/v2/timetable/train/V1559/current", "GET"),
        ("tracker-history", "https://crh.lihugang.top/api/v2/history/train/G123?limit=3", "GET"),
        ("rail-re", "https://api.rail.re/train/G123", "GET"),
        ("12306-station", "https://mobile.12306.cn/wxxcx/wechat/bigScreen/queryTrainByStation?" + query, "POST"),
        ("12306-search", "https://search.12306.cn/search/v1/train/search?" +
         urllib.parse.urlencode({"keyword": "V1559", "date": day}), "GET"),
        ("12306-operating-days", "https://mobile.12306.cn/wxxcx/wechat/bigScreen/queryTrainDiagram", "POST",
         urllib.parse.urlencode({"queryDate": day.replace("-", ""), "trainCode": "V1559"}).encode(),
         "application/x-www-form-urlencoded"),
        ("12306-train-stops", "https://mobile.12306.cn/weixin/wxcore/queryByTrainNo?" +
         urllib.parse.urlencode({"train_no": "24000V155900", "depart_date": day}), "GET"),
        ("ccrgt-schedule", "https://tripapi.ccrgt.com/crgt/trip-server-app/wx/train/getTrainInfoNode", "POST",
         json.dumps({"params": {"trainNumber": "V1559", "date": day}, "isSign": 0,
                     "token": "", "cguid": "", "sign": ""}).encode(), "application/json"),
        ("overpass-de", "https://overpass-api.de/api/interpreter?" + osm, "GET"),
        ("overpass-kumi", "https://overpass.kumi.systems/api/interpreter?" + osm, "GET"),
        ("geofabrik", "https://download.geofabrik.de/asia/china.html", "GET"),
    ]


def probe(item):
    name, url, method = item[:3]
    payload = item[3] if len(item) > 3 else (b"" if method == "POST" else None)
    headers = {
        "User-Agent": "RailAlert-data-research/1.0", "Accept": "application/json, text/html;q=0.8"
    }
    if len(item) > 4:
        headers["Content-Type"] = item[4]
    request = urllib.request.Request(url, method=method, headers=headers, data=payload)
    started = time.monotonic()
    result = {"name": name, "method": method, "url": url}
    try:
        with urllib.request.urlopen(request, timeout=22) as response:
            body = response.read(2_000_001)
            result.update(status=response.status, bytes=len(body),
                          content_type=response.headers.get("Content-Type"),
                          quota_cost=response.headers.get("x-api-cost"))
            if len(body) > 2_000_000:
                result["truncated"] = True
            else:
                try:
                    data = json.loads(body)
                    result["shape"] = list(data)[:15] if isinstance(data, dict) else type(data).__name__
                    if isinstance(data, dict):
                        for key in ("data", "elements"):
                            value = data.get(key)
                            if isinstance(value, dict):
                                result[key + "_keys"] = list(value)[:20]
                                if isinstance(value.get("trainScheduleList"), list):
                                    stops = value["trainScheduleList"]
                                    result["schedule_count"] = len(stops)
                                    result["positive_miles_count"] = sum(
                                        isinstance(s.get("miles"), (int, float)) and s["miles"] > 0 for s in stops)
                                    result["real_time_count"] = sum(bool(s.get("realArriveTimeStamp")) for s in stops)
                            elif isinstance(value, list):
                                result[key + "_count"] = len(value)
                except (ValueError, UnicodeError):
                    pass
    except urllib.error.HTTPError as exc:
        result["status"] = exc.code
    except (OSError, ValueError) as exc:
        result["error"] = str(exc)[:180]
    result["seconds"] = round(time.monotonic() - started, 2)
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--date", default=dt.datetime.now(dt.timezone(dt.timedelta(hours=8))).date().isoformat())
    args = parser.parse_args()
    dt.date.fromisoformat(args.date)
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as executor:
        print(json.dumps(list(executor.map(probe, probes(args.date))), ensure_ascii=False, indent=2))
