"""Evaluate independently observed passage times and calibrate a held-out interval.

CSV columns: run_id,issued_at,last_observed_at,predicted_at,baseline_at,actual_at
All timestamps must be ISO 8601 with timezone offsets. One row per run and forecast.
"""
import argparse
import csv
import datetime as dt
import json
import math
import statistics


def timestamp(value):
    result = dt.datetime.fromisoformat(value.replace("Z", "+00:00"))
    if result.tzinfo is None:
        raise ValueError("timestamps require a timezone")
    return result


def load_rows(stream):
    rows = []
    for row in csv.DictReader(stream):
        run = row["run_id"].strip()
        if not run:
            raise ValueError("empty run_id")
        issued, observed, predicted, baseline, actual = (
            timestamp(row[k]) for k in
            ("issued_at", "last_observed_at", "predicted_at", "baseline_at", "actual_at")
        )
        if observed > issued or issued >= actual:
            raise ValueError("observation must precede issuance and actual passage must follow it")
        rows.append((run, issued, actual, (predicted-actual).total_seconds(),
                     (baseline-actual).total_seconds()))
    return rows


def metrics(errors):
    values = sorted(abs(x) for x in errors)
    if not values:
        return None
    return {"n": len(values), "mae_s": statistics.mean(values),
            "bias_s": statistics.mean(errors), "p90_abs_s": values[math.ceil(.9*len(values))-1]}


def evaluate(rows, coverage=.9):
    if not 0 < coverage < 1:
        raise ValueError("coverage must be between 0 and 1")
    runs = {}
    for row in rows:
        runs.setdefault(row[0], []).append(row)
    ordered = sorted(runs.values(), key=lambda group: min(r[1] for r in group))
    if len(ordered) < 4:
        raise ValueError("at least four independent runs are required")
    split = max(1, int(len(ordered)*.6))
    test = [row for group in ordered[split:] for row in group]
    test_start = min(r[1] for r in test)
    # Keep only calibration runs whose outcomes were available before test issuance.
    calibration = [group for group in ordered[:split] if max(r[2] for r in group) < test_start]
    # Use the maximum error per run to avoid treating correlated forecasts as independent.
    residuals = sorted(max(abs(r[3]) for r in group) for group in calibration)
    k = math.ceil((len(residuals)+1)*coverage)
    radius = residuals[k-1] if 0 < k <= len(residuals) else None
    test_groups = ordered[split:]
    return {"calibration_runs": len(calibration), "test_runs": len(test_groups),
            "model": metrics([r[3] for r in test]), "baseline": metrics([r[4] for r in test]),
            "target_coverage": coverage, "radius_s": radius,
            "test_run_coverage": (sum(all(abs(r[3]) <= radius for r in group) for group in test_groups)
                                  / len(test_groups) if radius is not None else None)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("csv")
    parser.add_argument("--coverage", type=float, default=.9)
    args = parser.parse_args()
    with open(args.csv, encoding="utf-8-sig", newline="") as stream:
        print(json.dumps(evaluate(load_rows(stream), args.coverage), indent=2))
