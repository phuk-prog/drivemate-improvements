import sys
from pathlib import Path
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from make_traces import move
from make_traces import candidates, departure_ok


class Detours(unittest.TestCase):
    def setUp(self):
        self.points = [move([51, -1], 0, m) for m in range(0, 1100, 100)]
        # A single long instruction can contain several viable intersections.
        self.route = {"legs": [{"steps": [{"intersections": [
            {"location": p[::-1], "entry": [True, True, False, False],
             "bearings": [0, 90, 180, 270], "out": 0, "in": 2} for p in self.points[1:-1]]}]}]}

    def test_distinct_intersections_within_step(self):
        one = next(candidates(self.route, self.points, .35, []))
        two = next(candidates(self.route, self.points, .70, [one]))
        self.assertEqual(one["wrong_bearing"], 90)
        self.assertGreaterEqual(abs(one["at_m"] - two["at_m"]), 150)
        self.assertNotEqual(one["junction"], two["junction"])

    def test_no_second_junction(self):
        self.route["legs"][0]["steps"][0]["intersections"] = self.route["legs"][0]["steps"][0]["intersections"][4:5]
        one = next(candidates(self.route, self.points, .35, []))
        self.assertFalse(list(candidates(self.route, self.points, .7, [one])))

    def test_require_continuous_departure_and_deviation(self):
        w = next(candidates(self.route, self.points, .35, []))
        p = w["junction"]
        self.assertFalse(departure_ok(w, [p, move(p, 0, 80)], self.points))
        self.assertFalse(departure_ok(w, [move(p, 90, 50), move(p, 90, 100)], self.points))
        self.assertFalse(departure_ok(w, [p, move(p, 90, 10), p], self.points))
        self.assertTrue(departure_ok(w, [p, move(p, 90, 100)], self.points))
