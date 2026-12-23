"""Summarize consistent station-pair distances from bundled trajectories."""
from collections import defaultdict
import gzip
import json
from pathlib import Path
from statistics import median

root = Path(__file__).resolve().parents[1] / "app/src/main/assets/rail"
stations = json.loads((root / "index.json").read_text("utf8"))["stations"]
samples = defaultdict(dict)
missing = set()
with gzip.open(root / "segments.bin", "rt", encoding="utf8") as stream:
    for line in stream:
        code, rows = line.split("\t")
        for _, number, _, origin, _, _, distance, method in json.loads(rows):
            pair = "|".join(sorted([origin, stations[code]]))
            if distance is None:
                missing.add(pair)
            elif method in ("previous", "shape"):
                samples[pair].setdefault(number, []).append(distance)
result = {}
for pair in sorted(missing):
    trains = samples[pair]
    if len(trains) < 3:
        continue
    values = [v for distances in trains.values() for v in distances]
    center = median(median(v) for v in trains.values())
    if max(values) - min(values) <= center * .02:
        result[pair] = round(center)
(root / "pairs.json").write_text(json.dumps(result, ensure_ascii=False), "utf8")
print(len(result))
