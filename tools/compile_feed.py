"""Compile Chinese Railway GTFS into station-indexed arrival segments.
Run with Python 3 + NumPy. See docs/data_sources.md for attribution.
"""
import csv
import io
import itertools
import json
from statistics import median
import sys
import zipfile
from collections import defaultdict
from pathlib import Path

import numpy as np


def seconds(time):
    h, m, s = map(int, time.split(':'))
    return h * 3600 + m * 60 + s


def match_station(lat, lon, lengths, chain, stop):
    """Project onto a local polyline segment, rejecting ambiguous loop crossings."""
    if not stop or not stop['stop_lat'] or not stop['stop_lon']:
        return None
    x, y = np.radians([float(stop['stop_lat']), float(stop['stop_lon'])])
    north = (lat - x) * 6371000
    east = (lon - y) * (6371000 * np.cos(x))
    dn, de = np.diff(north), np.diff(east)
    frac = np.clip(-(north[:-1]*dn + east[:-1]*de) / np.maximum(dn*dn + de*de, 1e-8), 0, 1)
    err = np.hypot(north[:-1] + frac*dn, east[:-1] + frac*de)
    i = int(err.argmin())
    if err[i] > 1200 or lengths[i] > 10000:
        return None
    positions = chain[:-1] + frac*lengths
    if np.any((err < err[i]+100) & (abs(positions-positions[i]) > 2500)):
        return None
    return i, positions[i]


def consensus(samples, duration):
    """Only borrow from consistent, independently numbered services on the same leg."""
    compatible = [meters for seconds, meters in samples if .8 <= duration/seconds <= 1.25]
    if len(compatible) < 3:
        return None
    middle = round(median(compatible))
    if max(compatible)-min(compatible) > middle*.025 or middle*3.6/duration > 380:
        return None
    return middle


def compile_feed(source, dest, geometry=None):
    from contextlib import ExitStack
    with ExitStack() as stack:
        feed = stack.enter_context(zipfile.ZipFile(source))
        paths = stack.enter_context(zipfile.ZipFile(geometry)) if geometry else feed
        def rows(table, archive=feed):
            with archive.open(table + '.txt') as data:
                yield from csv.DictReader(io.TextIOWrapper(data, encoding='utf-8-sig'))

        info = next(rows('feed_info'))
        stops = {s['stop_id']: s for s in rows('stops')}
        dates = defaultdict(list)
        for d in rows('calendar_dates'):
            if d['exception_type'] == '1':
                dates[d['service_id']].append(d['date'])
        trips = defaultdict(list)
        all_trips = list(rows('trips'))
        for t in all_trips:
            if t['shape_id']:
                trips[t['shape_id']].append(t)
        times = defaultdict(list)
        for s in rows('stop_times'):
            times[s['trip_id']].append(s)
        arrivals = defaultdict(list)
        distances = {}
        paths_by_station = defaultdict(dict)
        samples = defaultdict(list)
        for calls in times.values():
            calls.sort(key=lambda s: int(s['stop_sequence']))
        if geometry:
            from datetime import datetime
            version = next(rows('feed_info', paths))['feed_version']
            date = lambda v: datetime.strptime(v, '%Y%m%d')
            if trips or (date(info['feed_version'])-date(version)).days != 1:
                raise ValueError('Use previous-day geometry only for a shapeless feed')
            info['geometry_version'] = version
            previous = defaultdict(list)
            for call in rows('stop_times', paths):
                previous[call['trip_id']].append((int(call['stop_sequence']), call['stop_id']))
            matches = defaultdict(set)
            for t in rows('trips', paths):
                key = t['trip_short_name'], tuple(s for _, s in sorted(previous[t['trip_id']]))
                matches[key].add(t['shape_id'])
            for t in all_trips:
                key = t['trip_short_name'], tuple(c['stop_id'] for c in times[t['trip_id']])
                candidates = matches.get(key)
                if candidates and len(candidates) == 1 and '' not in candidates:
                    trips[next(iter(candidates))].append(t)
        for shape, group in itertools.groupby(rows('shapes', paths), key=lambda r: r['shape_id']):
            if shape not in trips:
                continue
            path = sorted(group, key=lambda p: int(p['shape_pt_sequence']))
            if len(path) < 3:
                continue
            lat, lon = np.radians([[float(p['shape_pt_lat']), float(p['shape_pt_lon'])] for p in path]).T
            # Great-circle lengths along sequential points, never a station-to-station shortcut.
            a = np.sin(np.diff(lat)/2)**2 + np.cos(lat[:-1])*np.cos(lat[1:])*np.sin(np.diff(lon)/2)**2
            lengths = 12742000*np.arcsin(np.sqrt(a))
            chain = np.r_[0, np.cumsum(lengths)]
            projections = {}
            for trip in trips[shape]:
                calls = times[trip['trip_id']]
                last = None
                for i, call in enumerate(calls):
                    sid = call['stop_id']
                    if sid not in projections:
                        projections[sid] = match_station(lat, lon, lengths, chain, stops.get(sid))
                    start, last = last, projections[sid]
                    if start is None or last is None:
                        continue
                    if last[0] <= start[0] or lengths[start[0]:last[0]+1].max() > 10000:
                        continue
                    prev = calls[i-1]
                    end_time = call['arrival_time'] or call['departure_time']
                    start_time = prev['departure_time'] or prev['arrival_time']
                    if not end_time or not start_time:
                        continue
                    dep, arr = seconds(start_time), seconds(end_time)
                    distance = round(last[1]-start[1])
                    if not 0 <= dep < arr < 86400*4 or not 0 < distance*3.6/(arr-dep) <= 380:
                        continue
                    distances[trip['trip_id'], i] = distance
                    # Uniform arc-length samples, shared between identical inbound legs.
                    points = np.linspace(start[1],last[1],int(np.ceil(distance/250))+1)
                    coords = np.column_stack([np.interp(points,chain,v) for v in (lat,lon)])
                    packed = np.rint(np.degrees(coords)*100000).astype('>i4').tobytes()
                    paths_by_station[sid].setdefault(packed,[]).append(trip['trip_id']+'@'+str(arr))
                    samples[prev['stop_id'], sid, trip['trip_short_name'][:1]].append((trip['trip_short_name'],arr-dep,distance))
        counts = defaultdict(int)
        for trip in all_trips:
            calls = times[trip['trip_id']]
            for i in range(1, len(calls)):
                prev, call = calls[i-1], calls[i]
                origin, sid = prev['stop_id'], call['stop_id']
                if sid not in stops or origin not in stops or origin == sid:
                    continue
                dep = seconds(prev['departure_time'] or prev['arrival_time'])
                arr = seconds(call['arrival_time'] or call['departure_time'])
                if not 0 <= dep < arr < 86400*4:
                    continue
                distance = distances.get((trip['trip_id'], i))
                method = 'previous' if geometry else 'shape'
                if distance is None:
                    peers = {n:(d,m) for n,d,m in samples[origin, sid, trip['trip_short_name'][:1]]
                             if n != trip['trip_short_name']}
                    distance = consensus(peers.values(), arr-dep)
                    method = 'peers' if distance else 'schedule'
                counts[method] += 1
                arrivals[sid].append([trip['trip_id'], trip['trip_short_name'], trip['service_id'],
                                      stops[origin]['stop_name'], dep, arr, distance, method])
        print(dict(counts))
        dest.mkdir(parents=True, exist_ok=True)
        def write(name, obj):
            (dest/name).write_text(json.dumps(obj, ensure_ascii=False, separators=(',', ':')), encoding='utf8')
        write('index.json', dict(feed=info, dates=dates, stations={s:stops[s]['stop_name'] for s in sorted(arrivals)}))
        import gzip
        import struct
        with (dest/'tracks.bin').open('wb') as tracks:
            catalog = {}
            for sid,paths in sorted(paths_by_station.items()):
                raw = io.BytesIO()
                for points,keys in paths.items():
                    names = ','.join(keys).encode()
                    raw.write(struct.pack('>ii',len(names),len(points)//8)+names+points)
                data = gzip.compress(raw.getvalue(),compresslevel=4,mtime=0)
                catalog[sid] = [tracks.tell(),len(data),float(stops[sid]['stop_lat']),float(stops[sid]['stop_lon'])]
                tracks.write(data)
            write('tracks.json',catalog)
        with gzip.GzipFile(str(dest/'segments.bin'), 'wb', mtime=0) as out:
            for sid, segments in sorted(arrivals.items()):
                out.write((sid+'\t'+json.dumps(segments, ensure_ascii=False, separators=(',', ':'))+'\n').encode())
        print(len(arrivals), 'stations', sum(map(len,arrivals.values())), 'segments')


if __name__ == '__main__':
    compile_feed(sys.argv[1], Path(sys.argv[2]), *sys.argv[3:])
