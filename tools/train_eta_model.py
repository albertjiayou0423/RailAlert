"""Train a small ridge-regression correction for RailAlert ETA forecasts.

Input CSV requires run_id,issued_at,last_observed_at,predicted_at,baseline_at,
actual_at,planned_delay_s,train_number. Rows are paired historical station
departure/arrival observations; repeated segments stay grouped by run_id.
"""
import argparse
import csv
import datetime as dt
import json
import math
import os
import statistics
from collections import defaultdict

FEATURES = ["bias", "delay_10min", "lead_10min", "hour_sin", "hour_cos",
            "high_speed_prefix", "conventional_prefix"]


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
        delay = float(row["planned_delay_s"])
        if not math.isfinite(delay) or not row["train_number"].strip():
            raise ValueError("planned delay must be finite and train_number non-empty")
        local = issued.astimezone(dt.timezone(dt.timedelta(hours=8)))
        hour = local.hour + local.minute / 60 + local.second / 3600
        lead = (baseline - issued).total_seconds()
        prefix = row["train_number"].strip().upper()[:1]
        rows.append({"run": row.get("group_id", "").strip() or row["run_id"].strip(), "issued": issued,
                     "x": [1.0, delay / 600, lead / 600,
                           math.sin(2 * math.pi * hour / 24), math.cos(2 * math.pi * hour / 24),
                           float(prefix in "GCD"), float(prefix in "ZTKVNY")],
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


def raw_prediction(weights, row):
    return sum(w * x for w, x in zip(weights, row["x"]))


def gated_prediction(weights, row, threshold, limit=300.0):
    value = max(-limit, min(limit, raw_prediction(weights, row)))
    return value if abs(value) >= threshold else 0.0


def train(rows, ridge=10.0):
    groups = defaultdict(list)
    for row in rows:
        groups[row["run"]].append(row)
    ordered = sorted(groups.values(), key=lambda group: min(r["issued"] for r in group))
    if len(ordered) < 12:
        raise ValueError("need at least 12 independent train runs for a chronological holdout")
    train_end = max(1, int(len(ordered) * .6))
    validation_end = max(train_end + 1, int(len(ordered) * .8))
    train_groups = ordered[:train_end]
    validation_groups = ordered[train_end:validation_end]
    test_groups = ordered[validation_end:]
    if not validation_groups or not test_groups:
        raise ValueError("not enough independent runs for chronological train/validation/test")
    validation = [r for group in validation_groups for r in group]
    test_rows = [r for group in test_groups for r in group]
    validation_start = min(r["issued"] for r in validation)
    test_start = min(r["issued"] for r in test_rows)
    train_rows = [r for group in train_groups for r in group if r["issued"] < validation_start]
    validation = [r for r in validation if r["issued"] < test_start]
    weights = fit(train_rows, ridge)
    thresholds = (0.0, 30.0, 60.0, 90.0, 120.0, 150.0, 180.0, 210.0, 240.0, 270.0)
    validation_baseline = mae([r["baseline_error"] for r in validation])
    threshold = min(thresholds, key=lambda t: mae([
        r["y"] - gated_prediction(weights, r, t) for r in validation]))
    validation_corrected = mae([r["y"] - gated_prediction(weights, r, threshold) for r in validation])
    if validation_corrected >= validation_baseline:
        raise ValueError("validation did not support a useful correction; refusing to emit a model")

    final_rows = [r for group in ordered[:validation_end] for r in group if r["issued"] < test_start]
    weights = fit(final_rows, ridge)
    errors = [r["y"] - gated_prediction(weights, r, threshold) for r in test_rows]
    baseline = [r["baseline_error"] for r in test_rows]
    before, after = mae(baseline), mae(errors)
    if after >= before:
        raise ValueError(f"final holdout failed: corrected MAE {after:.1f}s is not below baseline {before:.1f}s")
    model = {"schema": 1, "feature_names": FEATURES, "weights": weights,
             "max_correction_s": 300.0, "min_correction_s": threshold,
             "runs": len({r["run"] for r in final_rows}),
             "holdout_runs": len({r["run"] for r in test_rows}),
             "validation_baseline_mae_s": validation_baseline,
             "validation_corrected_mae_s": validation_corrected,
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
    print(json.dumps({k: model[k] for k in ("runs", "holdout_runs", "validation_baseline_mae_s",
        "validation_corrected_mae_s", "baseline_mae_s", "corrected_mae_s", "min_correction_s")}, indent=2))
