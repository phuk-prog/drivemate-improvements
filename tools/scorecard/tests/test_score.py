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


class Locations(unittest.TestCase):
    def test_roundabout_decision_only_counted_once(self):
        from score import is_turn
        self.assertTrue(is_turn("osrm", {"type": "rotary", "modifier": "straight"}))
        self.assertFalse(is_turn("osrm", {"type": "exit rotary", "exit": 4}))
        self.assertFalse(is_turn("drivemate", {"type": "ROUNDABOUT_EXIT"}))
        self.assertTrue(is_turn("drivemate", {"type": "ROUNDABOUT_STRAIGHT"}))

    def test_one_instruction_cannot_cover_two_turns(self):
        from score import aligned
        self.assertEqual(aligned([(51, 0)], [(51, 0), (51.0001, 0)]), 1)
        self.assertEqual(aligned([(51, 0), (52, 0)], [(52, 0), (51, 0)]), 1)

    def test_different_distance_models_and_diverging_paths(self):
        from score import path_line, point_at, shared_turns
        a = path_line({"distance_m": 12000, "geometry": [[51, 0], [51.1, 0]]})
        b = path_line({"distance_m": 12000, "geometry": [[51, 0], [51.05, 0], [51.05, .08]]})
        self.assertAlmostEqual(point_at(a, 6000)[0], 51.05)
        self.assertFalse(shared_turns([{"at_m": 6000}], a, b))
        self.assertTrue(shared_turns([{"at_m": 4000}], a, b))
