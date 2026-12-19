import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from checks import check_replay, check_rows, digest
from score import gate, ranking


class ScoreTests(unittest.TestCase):
    def setUp(self):
        self.emu = {a + "-city-clean": {"app": a, "trace": "city-clean", "valid": True, "restarted": False,
                                      "seconds_played": 5, "delivered": 5, "cold_start_ms": 2100, "trace_sha256": digest("a\n")}
                    for a in ("drivemate", "osmand", "organicmaps")}
        self.dm = self.emu["drivemate-city-clean"]

    def test_only_like_for_like_rankings(self):
        self.assertIn("Cold start", "\n".join(ranking(self.emu)))
        self.emu["osmand-city-clean"]["cold_start_ms"] = None
        self.assertNotIn("Cold start", "\n".join(ranking(self.emu)))
        self.dm["trace_sha256"] = "stale"
        self.assertIn("Unmeasured", "\n".join(ranking(self.emu)))

    def test_no_stale_measurements(self):
        check_replay(self.dm, "drivemate", "city-clean", "a\r\n", {"seconds": 5, "fixes": 5})
        with self.assertRaises(ValueError):
            check_replay(self.dm, "drivemate", "city-clean", "b\n", {"seconds": 5, "fixes": 5})

    def test_gate_detects_restart_and_missing_measurement_within_scope(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / "floors.json"
            p.write_text(json.dumps({"drivemate-city-clean:not_closed": 1, "drivemate-city-clean:memory_max_mb": 200,
                                     "drivemate-rural-clean:memory_max_mb": 300}))
            card = {"expected": ["city-clean"], "emulator": self.emu}
            self.dm["restarted"] = True
            self.assertEqual(len(gate(card, p, d)), 2)
            self.assertFalse(Path(d, "floors-proposed.json").exists())
            self.dm.update(restarted=False, pss_max_mb=211)
            self.assertFalse(gate(card, p, d))

    def test_duplicate_or_missing_journey_is_rejected(self):
        rows = [{"id": i} for i in range(1000)]
        check_rows(rows, rows, "DriveMate")
        with self.assertRaises(ValueError):
            check_rows(rows[1:] + [rows[-1]], rows, "DriveMate")
