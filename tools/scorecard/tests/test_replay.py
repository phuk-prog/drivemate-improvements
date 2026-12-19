import sys
import tempfile
import unittest
from pathlib import Path
from xml.etree import ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "emulator"))
from navigation import action, active
from emulator_score import drive_trace, off_line, problems


class Replay(unittest.TestCase):
    def test_launcher_dialog_is_not_navigation(self):
        root = ET.fromstring("""<hierarchy><node package="android" text="Pixel Launcher isn't responding"/>
            <node package="android" text="Wait" bounds="[1,2][3,4]"/></hierarchy>""")
        self.assertFalse(active(root, "osmand", "net.osmand.plus/.NavigationService isForeground=true"))
        self.assertEqual(action(root, "osmand", True)[0], "wait")

    def test_start_label_is_not_a_control(self):
        root = ET.fromstring("""<hierarchy><node package="app.organicmaps" text="Start" bounds="[1,2][3,4]"/>
            <node package="app.organicmaps" resource-id="app.organicmaps:id/start" text="START"
              enabled="false" bounds="[10,20][30,40]"/></hierarchy>""")
        self.assertIsNone(action(root, "organicmaps", True))
        root[1].set("enabled", "true")
        self.assertEqual(action(root, "organicmaps", True), ("start", "20", "30"))

    def test_long_straight_does_not_count_as_a_wrong_turn(self):
        self.assertLess(off_line((51.001, -1.0), [((51.0, -1.0), 0), ((51.002, -1.0), 222)]), 0.01)

    def test_voice_start_is_joined_to_speech_and_fix(self):
        with tempfile.TemporaryDirectory() as tmp:
            Path(tmp, "drive-trace.csv").write_text(
                "0,ROUTE,51,-1,,,,,,0,,0\n0,ROUTE,51.002,-1,,,,,,222,,1\n"
                "0,ROUTE_INSTRUCTIONS,,,,,,,,180,,turn\n"
                "1,FIX,51.001,-1,5,5,0,MATCHED,yes,111,0,ok\n"
                "1.5,VOICE:SPEAK dm-auto-23,,,,,,,,,,Turn left\n"
                "1.6,VOICE:START,,,,,,,,,,dm-auto-23\n"
                "2,VOICE:SPEAK dm-auto-24,,,,,,,,,,No playback\n")
            info = drive_trace(tmp, {(51.001, -1.0): (51.001, -1.0)})
            self.assertEqual(info["prompt_count"], 1)
            self.assertEqual(info["prompts"][0]["metres_before"], 69)
            self.assertEqual(info["placed_pct"], 100)
            self.assertNotIn("reroute_s", info)

    def test_launcher_or_short_trace_cannot_pass(self):
        feed = {"seconds_played": 10, "delivered": 10, "start_pid": "31", "end_pid": "31",
                "samples": [{"running": True}], "max_lag_ms": 11}
        self.assertTrue(problems("osmand", {}, feed, 10, 10))
        nav = {"app": "osmand", "verified": True}
        self.assertTrue(problems("osmand", nav, feed, 20, 20))
        self.assertFalse(problems("osmand", nav, feed, 10, 10))
        self.assertTrue(problems("drivemate", nav, feed, 10, 10))
