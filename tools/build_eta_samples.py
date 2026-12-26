"""Build ETA training rows from timestamped yupiao stop observations and GTFS."""
import argparse
import csv
import datetime as dt
import json
import zipfile
from collections import defaultdict

CHINA = dt.timezone(dt.timedelta(hours=8))
FIELDS = ["run_id", "issued_at", "last_observed_at", "predicted_at", "baseline_at",
          "actual_at", "planned_delay_s", "train_number", "group_id"]


def epoch(value):
    return dt.datetime.fromtimestamp(value, CHINA)


def iso(value):
    return epoch(value).isoformat(timespec="seconds")


def clock_seconds(value):
    parts = [int(part) for part in value.split(":")]
    if len(parts) not in (2, 3):
        raise ValueError("invalid GTFS time")
    return parts[0] * 3600 + parts[1] * 60 + (parts[2] if len(parts) == 3 else 0)


def load_snapshot(path):
    with open(path, encoding="utf-8-sig") as stream:
        data = json.load(stream)
    if data.get("mode") != "full" or not isinstance(data.get("runs"), dict):
        raise ValueError(f"{path} is not a full yupiao delay snapshot")
    return data


def ordered_match(sequence, observed):
    pos = 0
    count = 0
    for name in observed:
        while pos < len(sequence) and sequence[pos] != name:
            pos += 1
        if pos < len(sequence):
            count += 1
            pos += 1
    return count


def load_timetable(path):
    with zipfile.ZipFile(path) as archive:
        with archive.open("stops.txt") as raw:
            stops = {row["stop_id"]: row["stop_name"] for row in
                     csv.DictReader((line.decode("utf-8-sig") for line in raw))}
        with archive.open("trips.txt") as raw:
            trips = list(csv.DictReader((line.decode("utf-8-sig") for line in raw)))
        with archive.open("stop_times.txt") as raw:
            stop_times = list(csv.DictReader((line.decode("utf-8-sig") for line in raw)))
    by_trip = defaultdict(list)
    for row in stop_times:
        by_trip[row["trip_id"]].append({
            "sequence": int(row["stop_sequence"]), "station": stops.get(row["stop_id"], ""),
            "arrive": clock_seconds(row["arrival_time"]),
            "depart": clock_seconds(row["departure_time"]),
        })
    by_number = defaultdict(list)
    for trip in trips:
        route = sorted(by_trip[trip["trip_id"]], key=lambda stop: stop["sequence"])
        if len(route) >= 2 and all(stop["station"] for stop in route):
            by_number[trip["trip_short_name"]].append((trip["trip_id"], route))
    return by_number


def snapshot_rows(run):
    result = []
    for row in run.get("s", []):
        if len(row) >= 6 and isinstance(row[0], str) and row[5] is not None:
            result.append(row)
    return result


def best_trip(number, service_day, run_snapshots, candidates):
    if not candidates:
        return None
    fullest = max((snapshot_rows(run) for _, run in run_snapshots), key=len, default=[])
    observed = [row[0] for row in fullest]
    scored = [(ordered_match([stop["station"] for stop in route], observed), trip_id, route)
              for trip_id, route in candidates]
    if not scored:
        return None
    maximum = max(item[0] for item in scored)
    if maximum < min(2, len(observed)):
        return None
    winners = [item for item in scored if item[0] == maximum]
    # Multiple GTFS trips with the same displayed number and stop order are normal.
    # Their differing schedules are resolved by proximity to observed stop timestamps.
    def timing_error(item):
        _, _, route = item
        by_name = defaultdict(list)
        for stop in route:
            by_name[stop["station"]].append(stop)
        first = dt.date.fromisoformat(service_day)
        zero = dt.datetime.combine(first, dt.time(), CHINA).timestamp()
        total = 0.0
        count = 0
        for row in fullest:
            choices = by_name.get(row[0], [])
            if not choices:
                continue
            delay = row[2] if row[2] is not None else row[1]
            if delay is None:
                continue
            expected = [abs((zero + stop["depart"] + float(delay) * 60) - row[5]) for stop in choices]
            total += min(expected)
            count += 1
        return total / max(count, 1)
    return min(winners, key=timing_error)


def build(snapshots, timetable):
    all_keys = set().union(*(snapshot["runs"].keys() for snapshot in snapshots))
    samples = []
    matched_runs = 0
    for key in all_keys:
        number, service_day = key.split("|", 1)
        observations = [(snapshot["ts"], snapshot["runs"][key]) for snapshot in snapshots
                        if key in snapshot["runs"]]
        chosen = best_trip(number, service_day, observations, timetable.get(number, []))
        if chosen is None:
            continue
        trip_id, stops = chosen[1], chosen[2]
        matched_runs += 1
        zero = dt.datetime.combine(dt.date.fromisoformat(service_day), dt.time(), CHINA).timestamp()
        for source_index, source in enumerate(stops[:-1]):
            target = stops[source_index + 1]
            if target["arrive"] <= source["depart"]:
                continue
            actual_candidates = []
            for snapshot_no, snapshot in enumerate(snapshots):
                run = snapshot["runs"].get(key)
                if run is None:
                    continue
                for row in snapshot_rows(run):
                    if row[0] == target["station"] and row[1] is not None:
                        actual_candidates.append((float(row[5]), snapshot_no, float(row[1])))
            if not actual_candidates:
                continue
            actual_observed, _, arrival_delay_min = max(actual_candidates)
            choices = []
            for snapshot in snapshots:
                issue = float(snapshot["ts"])
                run = snapshot["runs"].get(key)
                if run is None or issue >= actual_observed:
                    continue
                rows = snapshot_rows(run)
                source_rows = [row for row in rows if row[0] == source["station"]
                               and row[2] is not None and float(row[5]) <= issue]
                if not source_rows:
                    continue
                # If the target observation is already present, it was available to this forecast.
                if any(row[0] == target["station"] and float(row[5]) <= issue for row in rows):
                    continue
                source_row = max(source_rows, key=lambda row: float(row[5]))
                choices.append((issue, source_row))
            if not choices:
                continue
            issue, source_row = max(choices, key=lambda item: item[0])
            departure_delay = float(source_row[2]) * 60
            baseline = zero + target["arrive"] + departure_delay
            actual = zero + target["arrive"] + arrival_delay_min * 60
            if not (float(source_row[5]) <= issue < actual and baseline > issue):
                continue
            samples.append({
                "run_id": f"{key}|{trip_id}|{source['sequence']}-{target['sequence']}",
                "group_id": f"{key}|{trip_id}",
                "issued_at": iso(issue), "last_observed_at": iso(float(source_row[5])),
                "predicted_at": iso(baseline), "baseline_at": iso(baseline),
                "actual_at": iso(actual), "planned_delay_s": f"{departure_delay:.3f}",
                "train_number": number,
            })
    # Multiple snapshots can reproduce the same event. Keep the latest valid forecast per segment.
    unique = {}
    for sample in samples:
        previous = unique.get(sample["run_id"])
        if previous is None or sample["issued_at"] > previous["issued_at"]:
            unique[sample["run_id"]] = sample
    result = sorted(unique.values(), key=lambda row: row["issued_at"])
    return result, matched_runs


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("gtfs_zip")
    parser.add_argument("output_csv")
    parser.add_argument("snapshots", nargs="+")
    args = parser.parse_args()
    snapshots = sorted((load_snapshot(path) for path in args.snapshots), key=lambda item: item["ts"])
    timetable = load_timetable(args.gtfs_zip)
    rows, matched = build(snapshots, timetable)
    with open(args.output_csv, "w", encoding="utf-8", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=FIELDS)
        writer.writeheader()
        writer.writerows(rows)
    print(json.dumps({"snapshots": len(snapshots), "matched_runs": matched,
                      "independent_segments": len(rows)}, ensure_ascii=False, indent=2))
