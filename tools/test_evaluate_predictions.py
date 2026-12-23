import io
import unittest
from evaluate_predictions import evaluate, load_rows, metrics


class EvaluationTest(unittest.TestCase):
    def test_rejects_future_observation(self):
        data = ("run_id,issued_at,last_observed_at,predicted_at,baseline_at,actual_at\n"
                "A,2026-01-01T10:00:00Z,2026-01-01T10:01:00Z,"
                "2026-01-01T11:00:00Z,2026-01-01T11:00:00Z,2026-01-01T11:00:00Z\n")
        with self.assertRaises(ValueError):
            load_rows(io.StringIO(data))

    def test_grouped_split_and_insufficient_coverage(self):
        import datetime as dt
        origin = dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc)
        rows = []
        for i in range(10):
            issued = origin + dt.timedelta(days=i)
            actual = issued + dt.timedelta(hours=1)
            rows.extend([(str(i), issued, actual, 2.0, 4.0)] * 2)
        result = evaluate(rows)
        self.assertEqual(6, result["calibration_runs"])
        self.assertEqual(4, result["test_runs"])
        self.assertIsNone(result["radius_s"])
        self.assertEqual(2.0, metrics([2.0, -2.0])["mae_s"])


if __name__ == "__main__":
    unittest.main()
