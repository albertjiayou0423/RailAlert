"""Compile Chinese Railway GTFS into station-indexed arrival segments.
Run with Python 3 + NumPy. See docs/data_sources.md for attribution.
"""
import csv
import io
import itertools
import json
import sys
import zipfile
from collections import defaultdict
from pathlib import Path

import numpy as np


def seconds(time):
    h, m, s = map(int, time.split(':'))
    return h * 3600 + m * 60 + s


def compile_feed(source, dest):
    with zipfile.ZipFile(source) as feed:
        def rows(table):
            with feed.open(table + '.txt') as data:
                yield from csv.DictReader(io.TextIOWrapper(data, encoding='utf-8-sig'))

        info = next(rows('feed_info'))
        stops = {s['stop_id']: s for s in rows('stops')}
        dates = defaultdict(list)
        for d in rows('calendar_dates'):
            if d['exception_type'] == '1':
                dates[d['service_id']].append(d['date'])
        trips = defaultdict(list)
        for t in rows('trips'):
            if t['shape_id']:
                trips[t['shape_id']].append(t)
        times = defaultdict(list)
        for s in rows('stop_times'):
            times[s['trip_id']].append(s)
        arrivals = defaultdict(list)
        for shape, group in itertools.groupby(rows('shapes'), key=lambda r: r['shape_id']):
            path = sorted(group, key=lambda p: int(p['shape_pt_sequence']))
            if len(path) < 3:
                continue
            lat, lon = np.radians([[float(p['shape_pt_lat']), float(p['shape_pt_lon'])] for p in path]).T
            # Great-circle lengths along sequential points, never a station-to-station shortcut.
            a = np.sin(np.diff(lat)/2)**2 + np.cos(lat[:-1])*np.cos(lat[1:])*np.sin(np.diff(lon)/2)**2
            lengths = 12742000*np.arcsin(np.sqrt(a))
            chain = np.r_[0, np.cumsum(lengths)]
            for trip in trips[shape]:
                calls = sorted(times[trip['trip_id']], key=lambda s: int(s['stop_sequence']))
                last = -1
                for i, call in enumerate(calls):
                    sid = call['stop_id']
                    target = stops.get(sid)
                    if not target or not target['stop_lat'] or not target['stop_lon']:
                        last = -1
                        continue
                    x, y = np.radians([float(target['stop_lat']), float(target['stop_lon'])])
                    errors = (lat-x)**2 + ((lon-y)*np.cos(x))**2
                    idx = int(np.argmin(errors))
                    if np.sqrt(errors[idx])*6371000 > 1800:
                        last = -1
                        continue
                    start, last = last, idx
                    if start < 0 or idx-start < 2 or lengths[start:idx].max() > 10000:
                        continue
                    prev = calls[i-1]
                    end_time = call['arrival_time'] or call['departure_time']
                    start_time = prev['departure_time'] or prev['arrival_time']
                    if not end_time or not start_time:
                        continue
                    dep, arr = seconds(start_time), seconds(end_time)
                    distance = round(chain[idx]-chain[start])
                    if not 0 <= dep < arr < 86400*4 or not 0 < distance*3.6/(arr-dep) <= 380:
                        continue
                    arrivals[sid].append([trip['trip_id'], trip['trip_short_name'], trip['service_id'],
                                          stops[prev['stop_id']]['stop_name'], dep, arr, distance])
        dest.mkdir(parents=True, exist_ok=True)
        def write(name, obj):
            (dest/name).write_text(json.dumps(obj, ensure_ascii=False, separators=(',', ':')), encoding='utf8')
        write('index.json', dict(feed=info, dates=dates, stations={s:stops[s]['stop_name'] for s in sorted(arrivals)}))
        import gzip
        with gzip.GzipFile(str(dest/'segments.bin'), 'wb', mtime=0) as out:
            for sid, segments in sorted(arrivals.items()):
                out.write((sid+'\t'+json.dumps(segments, ensure_ascii=False, separators=(',', ':'))+'\n').encode())
        print(len(arrivals), 'stations', sum(map(len,arrivals.values())), 'segments')


if __name__ == '__main__':
    compile_feed(sys.argv[1], Path(sys.argv[2]))
