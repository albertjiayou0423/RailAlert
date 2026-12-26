"""Train a small ridge-regression correction for RailAlert ETA forecasts.

Input CSV requires run_id,issued_at,last_observed_at,predicted_at,baseline_at,
actual_at,distance_m,speed_mps,planned_delay_s. Keep one actual outcome per
run in the holdout decision; repeated forecasts are grouped by run_id.
"""
import argparse
import csv
import datetime as dt
import json
import math
import os
import statistics
from collections import defaultdict
from zoneinfo import ZoneInfo

FEATURES = ["bias", "distance_10km", "speed_50mps", "delay_10min",
            "lead_10min", "hour_sin", "hour_cos"]


def stamp(value):
    result = dt.datetime.fromisoformat(value.replace("Z", "+00:00"))
    if result.tzinfo is None:
        raise ValueError("timestamps require timezone offsets")
    return result


def load(stream):
    rows = []
    for row in csv.DictReader(stream):
        issued, observed, predicted, baseline, actual = (
            stamp(row[k]) for k in ("issued_at", "last_observed_at", "predicted_at", "baseline_at", "actual_at"))
        if not row["run_id"].strip() or observed > issued or issued >= actual:
            raise ValueError("invalid run id or timestamp ordering")
        distance, speed, delay = (float(row[k]) for k in ("distance_m", "speed_mps", "planned_delay_s"))
        if not all(math.isfinite(x) for x in (distance, speed, delay)) or distance < 0 or speed < 0:
            raise ValueError("distance and speed must be finite and non-negative; delay finite")
        local = issued.astimezone(ZoneInfo("Asia/Shanghai"))
        hour = local.hour + local.minute / 60 + local.second / 3600
        rows.append({"run": row["run_id"].strip(), "issued": issued,
                     "x": [1.0, distance / 10000, speed / 50, delay / 600,
                           (baseline - issued).total_seconds() / 600,
                           math.sin(2 * math.pi * hour / 24), math.cos(2 * math.pi * hour / 24)],
                     "y": (actual - baseline).total_seconds(),
                     "baseline_error": (baseline - actual).total_seconds()})
    return rows


def solve(a, b):
    n = len(b)
    m = [list(a[i]) + [b[i]] for i in range(n)]
    for col in range(n):
        pivot = max(range(col, n), key=lambda r: abs(m[r][col]))
        if abs(m[pivot][col]) < 1e-12:
            raise ValueError("singular fit; collect more varied observations")
        m[col], m[pivot] = m[pivot], m[col]
        div = m[col][col]
        m[col] = [v / div for v in m[col]]
        for row in range(n):
            if row == col:
                continue
            factor = m[row][col]
            m[row] = [u - factor * v for u, v in zip(m[row], m[col])]
    return [m[i][-1] for i in range(n)]


def fit(rows, ridge):
    p = len(FEATURES)
    a = [[0.0] * p for _ in range(p)]
    b = [0.0] * p
    for row in rows:
        x, y = row["x"], row["y"]
        for i in range(p):
            b[i] += x[i] * y
            for j in range(p):
                a[i][j] += x[i] * x[j]
    for i in range(1, p):
        a[i][i] += ridge
    return solve(a, b)


def mae(values):
    return statistics.mean(abs(v) for v in values)


def train(rows, ridge=10.0):
    groups = defaultdict(list)
    for row in rows:
        groups[row["run"]].append(row)
    ordered = sorted(groups.values(), key=lambda group: min(r["issued"] for r in group))
    if len(ordered) < 12:
        raise ValueError("need at least 12 independent train runs for a chronological holdout")
    split = max(1, int(len(ordered) * .7))
    train_rows = [r for group in ordered[:split] for r in group]
    test_rows = [r for group in ordered[split:] for r in group]
    test_start = min(r["issued"] for r in test_rows)
    train_rows = [r for r in train_rows if r["issued"] < test_start]
    weights = fit(train_rows, ridge)
    errors = [r["y"] - sum(w * x for w, x in zip(weights, r["x"])) for r in test_rows]
    baseline = [r["baseline_error"] for r in test_rows]
    before, after = mae(baseline), mae(errors)
    if after >= before:
        raise ValueError(f"holdout failed: corrected MAE {after:.1f}s is not below baseline {before:.1f}s")
    model = {"schema": 1, "feature_names": FEATURES, "weights": weights,
             "max_correction_s": 300.0, "runs": len({r["run"] for r in train_rows}),
             "holdout_runs": len({r["run"] for r in test_rows}),
             "baseline_mae_s": before, "corrected_mae_s": after}
    return model


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("csv")
    parser.add_argument("output")
    parser.add_argument("--ridge", type=float, default=10.0)
    args = parser.parse_args()
    if args.ridge < 0 or not math.isfinite(args.ridge):
        parser.error("--ridge must be finite and non-negative")
    with open(args.csv, encoding="utf-8-sig", newline="") as stream:
        model = train(load(stream), args.ridge)
    output_dir = os.path.dirname(args.output)
    if output_dir:
        os.makedirs(output_dir, exist_ok=True)
    with open(args.output, "w", encoding="utf-8") as stream:
        json.dump(model, stream, ensure_ascii=False, indent=2)
        stream.write("\n")
    print(json.dumps({k: model[k] for k in ("runs", "holdout_runs", "baseline_mae_s", "corrected_mae_s")}, indent=2))
