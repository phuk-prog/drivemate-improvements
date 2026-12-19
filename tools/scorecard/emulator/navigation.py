"""Prepare a fresh emulator, request a route, and require evidence of actual guidance before replay."""
import json
from pathlib import Path
import re
import subprocess
import sys
import time
from xml.etree import ElementTree as ET

PACKAGES = {"drivemate": "com.drivemate.android.mapzoom", "osmand": "net.osmand.plus",
            "organicmaps": "app.organicmaps"}


def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=30)


def labels(node):
    return [node.get(k, "").strip().casefold() for k in ("text", "content-desc")]


def button(root, words, package):
    for word in words:
        for node in root.iter("node"):
            if node.get("package") != package or node.get("enabled") == "false" or word not in labels(node):
                continue
            if package == PACKAGES["organicmaps"] and word == "start" and node.get("resource-id") != package + ":id/start":
                continue  # The origin label can also be named Start.
            coords = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
            if coords:
                l, t, r, b = map(int, coords.groups())
                if r > l and b > t:
                    return word, str((l+r)//2), str((t+b)//2)
    return None


def action(root, app, routing):
    # Only dismiss the hung Pixel Launcher in the disposable emulator, never the app under test.
    words = {s for n in root.iter("node") for s in labels(n)}
    if any("pixel launcher" in s and "responding" in s for s in words):
        return button(root, ["close app", "wait"], "android")
    setup = {"drivemate": [], "osmand": ["keep active", "skip download", "skip", "not now", "got it", "close"],
             "organicmaps": ["download", "use current position", "current location", "continue", "next", "got it", "ok", "yes"]}[app]
    # This is the safety reminder shown after selecting Start, on a disposable simulator.
    if routing and app == "organicmaps" and any("when following the route, please keep in mind" in s for s in words):
        return button(root, ["accept"], PACKAGES[app])
    if routing:
        setup = ["start navigation", "start", "go", "drive", "resume navigation"] + setup
    return button(root, setup, PACKAGES[app])


def active(root, app, services):
    nodes = [n for n in root.iter("node") if n.get("package") == PACKAGES[app]]
    if not nodes or any("responding" in s or "keeps stopping" in s for n in root.iter("node") for s in labels(n)):
        return False
    markers = {"drivemate": ["end navigation"], "osmand": ["stop navigation", "stop route guidance"],
               "organicmaps": ["stop navigation", "end navigation", "stop routing"]}[app]
    if any(s in markers for n in nodes for s in labels(n)):
        return True
    # A navigation foreground service is distinct from location, tile downloads or recording.
    return any("NavigationService" in block and "isForeground=true" in block and PACKAGES[app] in block
               for block in services.split("* ServiceRecord{"))


def screen(out, name):
    (out / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))


def ui(out, name):
    try:
        xml = adb("exec-out", "uiautomator", "dump", "/dev/tty")
        end = xml.index(b"</hierarchy>") + len(b"</hierarchy>")
        xml = xml[xml.index(b"<?xml"):end]
        root = ET.fromstring(xml)
        (out / ("ui-" + name + ".xml")).write_bytes(xml)
        return root
    except (subprocess.SubprocessError, ValueError, ET.ParseError):
        return ET.Element("hierarchy")


def prepare(app, out, lat0, lon0, lat1, lon1):
    pkg = PACKAGES[app]
    uri = {"drivemate": f"geo:{lat1},{lon1}", "osmand": f"google.navigation:q={lat1},{lon1}",
           "organicmaps": f"om://route?sll={lat0},{lon0}&saddr=Origin&dll={lat1},{lon1}&daddr=End&type=vehicle"}[app]
    for value in (lat0, lon0, lat1, lon1):
        if not re.fullmatch(r"-?\d+(?:\.\d+)?", value):
            raise ValueError("Invalid coordinate")
    for phase in ("home", "preview"):
        if phase == "preview":
            # Android's shell parses ampersands a second time unless the entire URI stays quoted.
            print(adb("shell", f"am start -W -a android.intent.action.VIEW -d '{uri}' -p {pkg}").decode(), flush=True)
        idle = 0
        for i in range(90 if phase == "preview" else 24):
            adb("emu", "geo", "fix", lon0, lat0, "60", "12", "0")
            time.sleep(2)
            root = ui(out, phase)
            services = adb("shell", "dumpsys", "activity", "services", pkg).decode(errors="replace")
            (out / "services.txt").write_text(services)
            if phase == "preview" and active(root, app, services):
                screen(out, "01-navigating")
                (out / "ui-driving.xml").write_bytes(ET.tostring(root))
                if (out / "ui-route-ready.xml").exists():
                    (out / "ui-route-ready.xml").replace(out / "ui-preview.xml")
                (out / "navigation.json").write_text(json.dumps({"app": app, "verified": True}))
                print("Active navigation confirmed", app, flush=True)
                return
            tap = action(root, app, phase == "preview")
            if i == 0 or (tap and i < 8):
                screen(out, f"{phase}-{i:02}")
                (out / f"ui-{phase}-{i:02}.xml").write_bytes(ET.tostring(root))
            if tap and phase == "preview" and tap[0] in ("start navigation", "start", "go", "drive"):
                (out / "ui-route-ready.xml").write_bytes(ET.tostring(root))
            if tap:
                print(phase, i, "tap", tap[0], flush=True)
                adb("shell", "input", "tap", *tap[1:])
                idle = 0
            else:
                idle += 1
            if phase == "home" and idle >= 3 and any(n.get("package") == pkg for n in root.iter("node")):
                break
        screen(out, "00-started" if phase == "home" else "00-preview")
    raise SystemExit(f"{app}: no evidence of active navigation. Inspect UI dumps and screenshots.")


if __name__ == "__main__":
    prepare(sys.argv[1], Path(sys.argv[2]), *sys.argv[3:7])
