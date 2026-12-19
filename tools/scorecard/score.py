#!/usr/bin/env python3
"""score.py IN_DIR OUT_DIR

Builds the DriveMate scorecard from what the scorecard workflow's jobs wrote into IN_DIR:
  drivemate_journeys.json, osrm.json, graphhopper.json, valhalla.json   the 1,000 journeys, one row each
  drivemate_steps.json, osrm_steps.json, graphhopper_steps.json, valhalla_steps.json   the test routes, with steps
  matching_valhalla.json, traces.json                                    map matching on the replayed traces
  emulator/*.json                                                        app replays, when the emulator job ran
Writes scorecard.json (every number), scorecard.md (the summary) and fixes.md (the gaps, worst first) to OUT_DIR.
Anything missing is reported as not measured, never as a pass.
"""
import json
import math
import os
import statistics
import sys

from checks import COMPARISONS, ENGINES, ROUTES, TRACES, check_replay, check_rows, require
from pathlib import Path
from bisect import bisect_left
from make_traces import dist
from emulator.emulator_score import off_line
SAMPLE_M, NEAR_M, SAME = 50.0, 20.0, 0.90
TURNS = {"turn", "end of road", "fork", "on ramp", "off ramp", "roundabout", "rotary", "merge"}


def load(d, name):
    p = os.path.join(d, name)
    return json.load(open(p)) if os.path.exists(p) else None


def xy(points, lat0):
    import numpy as np
    p = np.asarray(points, dtype=float)
    return np.column_stack((p[:, 1] * math.cos(math.radians(lat0)) * 111320.0, p[:, 0] * 110540.0))


def overlap(a, b):
    """Share of route a's length that lies within NEAR_M of route b."""
    import numpy as np
    import shapely
    if len(a) < 2 or len(b) < 2:
        return 0.0
    lat0 = a[0][0]
    pa, pb = xy(a, lat0), xy(b, lat0)
    run = np.concatenate(([0.0], np.cumsum(np.hypot(*np.diff(pa, axis=0).T))))
    at = np.arange(0.0, run[-1] + SAMPLE_M / 2, SAMPLE_M)
    pts = shapely.points(np.interp(at, run, pa[:, 0]), np.interp(at, run, pa[:, 1]))
    segments = shapely.linestrings(np.stack((pb[:-1], pb[1:]), axis=1))
    hit = shapely.STRtree(segments).query(pts, predicate="dwithin", distance=NEAR_M)[0]
    return float(len(np.unique(hit)) / len(pts))


def median(xs):
    return round(statistics.median(xs), 2) if xs else None


def routing(d):
    dm = load(d, "drivemate_journeys.json")
    if not dm:
        return None
    check_rows(dm["rows"], load(d, "pairs.json"), "DriveMate")
    dm = {r["id"]: r for r in dm["rows"]}
    eng = {e: {r["id"]: r for r in load(d, f"{e}.json")["rows"]} for e in ENGINES}
    res = {"journeys": len(dm), "drivemate": {"routed_pct": round(100 * sum(r["ok"] for r in dm.values()) / len(dm), 2),
                                             "median_ms": median([r["ms"] for r in dm.values() if r["ok"]])}}
    pair = {}
    outliers = []
    for e, rows in eng.items():
        ok = [k for k in dm if dm[k]["ok"] and rows.get(k, {}).get("ok")]
        ov = {k: overlap(dm[k]["geometry"], rows[k]["geometry"]) for k in ok}
        ratio = {k: dm[k]["distance_m"] / rows[k]["distance_m"] for k in ok if rows[k]["distance_m"] > 0}
        res[e] = {"routed_pct": round(100 * sum(r["ok"] for r in rows.values()) / len(rows), 2),
                  "median_ms": median([r["ms"] for r in rows.values() if r["ok"]]),
                  "drivemate_same_route_pct": round(100 * sum(v >= SAME for v in ov.values()) / max(1, len(ov)), 2),
                  "drivemate_distance_within_2pct": round(100 * sum(abs(v - 1) <= 0.02 for v in ratio.values()) / max(1, len(ratio)), 2),
                  "drivemate_distance_ratio_median": median(list(ratio.values()))}
        pair[e] = ov
    # How often the comparison engines agree with each other: the level DriveMate should at least match.
    names = list(eng)
    ee = {}
    for i, a in enumerate(names):
        for b in names[i + 1:]:
            both = [k for k in dm if eng[a].get(k, {}).get("ok") and eng[b].get(k, {}).get("ok")]
            ee[a, b] = {k: overlap(eng[a][k]["geometry"], eng[b][k]["geometry"]) for k in both}
            res[f"{a}_vs_{b}_same_route_pct"] = round(100 * sum(v >= SAME for v in ee[a, b].values()) / max(1, len(both)), 2)
    # Journeys where every comparison engine agrees with the others but DriveMate goes another way: fix these first.
    if len(names) >= 2:
        for k in dm:
            if not dm[k]["ok"] or not all(eng[e].get(k, {}).get("ok") for e in names):
                continue
            agree = all(v.get(k, 0) >= SAME for v in ee.values())
            if agree and all(pair[e].get(k, 1) < SAME for e in names):
                ref = min(eng[e][k]["distance_m"] for e in names)
                outliers.append({"id": k, "band": dm[k]["band"], "drivemate_m": round(dm[k]["distance_m"]),
                                 "engines_m": round(ref), "extra_pct": round(100 * (dm[k]["distance_m"] / ref - 1), 1),
                                 "o": dm[k]["geometry"][0], "d": dm[k]["geometry"][-1]})
        outliers.sort(key=lambda o: -o["extra_pct"])
    res["drivemate_outliers"] = len(outliers)
    return res, outliers


def path_line(row):
    # Engines use different distance models. Place each offset on its own polyline using
    # that engine's total distance. Otherwise the drift on the M4 can exceed 150 metres.
    geometry = row["geometry"]
    along = [0.0]
    for a, b in zip(geometry, geometry[1:]):
        along.append(along[-1] + dist(a, b))
    require(along[-1] > 0 and row["distance_m"] > 0, "Zero length test route")
    return [(p, m * row["distance_m"] / along[-1]) for p, m in zip(geometry, along)]


def point_at(line, metres):
    i = bisect_left(line, metres, key=lambda x: x[1])
    if i == 0 or i == len(line):
        return line[0 if i == 0 else -1][0]
    a, b = line[i-1], line[i]
    t = (metres-a[1]) / (b[1]-a[1])
    return [v+(w-v)*t for v, w in zip(a[0], b[0])]


def shared_turns(steps, line, other):
    # A nearby crossing alone is insufficient. Check both approach and departure as well.
    return [point_at(line, s["at_m"]) for s in steps
            if all(off_line(point_at(line, s["at_m"] + d), other) <= NEAR_M for d in (0, -60, 60))]


def aligned(a, b):
    """Number of ordered one-to-one pairs of turn locations within 40 metres."""
    prev = [0] * (len(b) + 1)
    for p in a:
        cur = [0]
        for j, q in enumerate(b):
            cur.append(max(prev[j+1], cur[j], prev[j] + int(dist(p, q) <= 40)))
        prev = cur
    return prev[-1]


def is_turn(engine, s):
    t = str(s.get("type", "")).lower().replace("_", " ")
    if t in ("exit roundabout", "exit rotary", "roundabout exit"):
        return False
    if t.startswith("roundabout") or t == "rotary":
        return True
    if engine == "drivemate":
        return not any(w in t for w in ("continue", "destination", "depart", "arrive", "straight"))
    if engine == "valhalla":
        return not any(w in t for w in ("depart", "arrive", "becomes", "continue", "stay straight", "exit roundabout"))
    if engine == "osrm":
        return t in TURNS and s.get("modifier") != "straight"
    return t not in ("straight", "arrive", "via")


def guidance(d):
    dm = load(d, "drivemate_steps.json")
    if not dm:
        return None
    require(set(dm) == set(ROUTES), "Incomplete DriveMate guidance")
    out = {}
    for rid, r in dm.items():
        dsteps = [s for s in r.get("steps", []) if is_turn("drivemate", s)]
        row = {"drivemate": {"ok": r.get("ok"), "distance_m": round(r.get("distance_m", 0)),
                             "turns": len(dsteps), "roundabout_exits": [s["exit"] for s in dsteps if s.get("exit")]}}
        if not r.get("ok"):
            out[rid] = row
            continue
        dline = path_line(r)
        for e in ENGINES:
            er = load(d, f"{e}_steps.json")[rid]
            if not er.get("ok"):
                continue
            esteps = [s for s in er["steps"] if is_turn(e, s)]
            eline = path_line(er)
            dpts = shared_turns(dsteps, dline, eline)
            epts = shared_turns(esteps, eline, dline)
            count = aligned(dpts, epts)
            row[e] = {"distance_m": round(er["distance_m"]), "same_route": round(overlap(r["geometry"], er["geometry"]), 3),
                      "turns": len(esteps), "roundabout_exits": [s["exit"] for s in esteps if s.get("exit")],
                      "reference_shared": len(epts), "drivemate_shared": len(dpts), "paired": count,
                      "missed_by_drivemate": len(epts)-count, "extra_in_drivemate": len(dpts)-count}
        out[rid] = row
    return out


def matching(d):
    v = load(d, "matching_valhalla.json")
    return {"valhalla": v, "drivemate": load(d, "matching_drivemate.json")} if v else None


def emulator(d):
    e = os.path.join(d, "emulator")
    if not os.path.isdir(e):
        return None
    return {f[:-5]: json.load(open(os.path.join(e, f))) for f in sorted(os.listdir(e)) if f.endswith(".json")}


RANKED = [("cold_start_ms", "Cold start", " ms"), ("pss_max_mb", "Memory at most", " MB"),
          ("cpu_s_per_hour", "CPU per hour of driving", " s"), ("ui_janky_pct", "Janky UI frames", "%")]


def interrupted(v):
    return bool(v.get("closed") or v.get("restarted") or v.get("fatal_exceptions"))


def ranking(emu):
    """Rank only complete, identical replays. Omit a metric if any corresponding value is absent."""
    apps = ("drivemate", *COMPARISONS)
    by_app = {a: {} for a in apps}
    for v in emu.values():
        if v.get("app") in apps:
            by_app[v["app"]][v["trace"]] = v
    common = sorted(by_app["drivemate"])
    if not common:
        return []
    for t in common:
        row = [by_app[a].get(t, {}) for a in apps]
        if not all(v.get("valid") and v.get("trace_sha256") for v in row) or len({v["trace_sha256"] for v in row}) != 1:
            return ["## Ranking", "", "Unmeasured until every app has completed the same valid traces.", ""]
    md = ["## Ranking against the comparison apps", "",
          f"Compared on {len(common)} identical drives. Resource figures are means. Lower is better.", "",
          "| Measure | " + " | ".join(apps) + " | DriveMate's place |", "| --- |" + " --- |" * (len(apps) + 1)]
    closes = {a: sum(interrupted(by_app[a][t]) for t in common) for a in apps}
    md.append("| Closed, restarted or crashed | " + " | ".join(str(closes[a]) for a in apps) +
              f" | {1 + sum(closes[a] < closes['drivemate'] for a in apps)} of {len(apps)} |")
    for key, label, unit in RANKED:
        if any(by_app[a][t].get(key) is None for a in apps for t in common):
            continue
        avg = {a: round(statistics.mean(by_app[a][t][key] for t in common), 1) for a in apps}
        place = 1 + sum(avg[a] < avg["drivemate"] for a in apps)
        md.append(f"| {label} | " + " | ".join(fmt(avg[a], unit) for a in apps) + f" | {place} of {len(apps)} |")
    return md + [""]


def check_inputs(d, card, expected):
    require(card["routing"] and card["guidance"], "Missing route or guidance results")
    require(len(expected) == len(set(expected)) and set(expected) <= set(TRACES), "Invalid trace selection")
    mine = {k: v for k, v in (card["emulator"] or {}).items() if v.get("app") == "drivemate"}
    require(set(mine) == {f"drivemate-{t}" for t in expected}, "Missing or unexpected DriveMate replays")
    if expected:
        require(set(card["screen"]) == {"home", "preview", "driving"}, "Missing UI evidence")
        meta = {m["trace"]: m for m in card["traces"]}
        for t in expected:
            v = mine[f"drivemate-{t}"]
            check_replay(v, "drivemate", t, Path(d, "traces", t + ".csv").read_text(), meta[t])
            require(v.get("pss_max_mb") is not None, f"Missing memory measurements for {t}")


def screens(d):
    """Home, route preview and driving screens, each measured as screen() does."""
    return {page: screen(d, page) for page in ("home", "preview", "driving") if os.path.exists(os.path.join(d, f"ui-{page}.xml"))}


def screen(d, page="driving", density=2.625):
    """Touch targets and text lines on one screen, in dp, from the drive's layout dump (Pixel 6: 420 dpi)."""
    import re
    p = os.path.join(d, f"ui-{page}.xml")
    if not os.path.exists(p):
        return None
    xml = open(p, errors="replace").read()
    boxes = []
    for m in re.finditer(r'<node ([^>]*)>', xml):
        attrs = m.group(1)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', attrs)
        if not b:
            continue
        x1, y1, x2, y2 = map(int, b.groups())
        w, h = (x2 - x1) / density, (y2 - y1) / density
        boxes.append({"click": 'clickable="true"' in attrs, "text": bool(re.search(r'(?:^|\s)text="[^"]+"', attrs)), "w": w, "h": h})
    targets = [min(b["w"], b["h"]) for b in boxes if b["click"] and b["w"] > 0 and b["h"] > 0]
    texts = [b["h"] for b in boxes if b["text"] and b["h"] > 0]
    return {"targets": len(targets), "smallest_target_dp": round(min(targets)) if targets else None,
            "under_48dp": sum(t < 48 for t in targets), "under_76dp": sum(t < 76 for t in targets),
            "texts": len(texts), "smallest_text_dp": round(min(texts)) if texts else None}


def fmt(v, unit=""):
    return "not measured" if v is None else f"{v}{unit}"


def key_numbers(card):
    """The numbers the gate holds: name -> (value, 'higher' or 'lower' is better)."""
    n = {}
    r = card.get("routing") or {}
    if r:
        n["routed_pct"] = (r["drivemate"]["routed_pct"], "higher")
        n["outliers"] = (r["drivemate_outliers"], "lower")
        for e in ENGINES:
            if e in r:
                n[f"same_route_as_{e}_pct"] = (r[e]["drivemate_same_route_pct"], "higher")
    g = card.get("guidance") or {}
    if g:
        n["turns_missed"] = (sum(row[e]["missed_by_drivemate"] for row in g.values() for e in ENGINES if e in row), "lower")
        n["routes_ok"] = (sum(1 for row in g.values() if row["drivemate"]["ok"]), "higher")
    for k, v in (card.get("emulator") or {}).items():
        if v.get("app") != "drivemate" or not v.get("valid"):
            continue
        dr = v.get("drive") or {}
        n[f"{k}:not_closed"] = (0 if interrupted(v) else 1, "higher")
        if v.get("pss_max_mb") is not None:
            n[f"{k}:memory_max_mb"] = (v["pss_max_mb"], "lower")
        if dr.get("placed_pct") is not None:
            n[f"{k}:placed_pct"] = (dr["placed_pct"], "higher")
        if dr.get("reroute_s") is not None:
            n[f"{k}:reroute_s"] = (dr["reroute_s"], "lower")
    return n


# Small changes are noise, not regressions: memory may move 10%, a reroute 3 s, percentages 0.5 points.
SLACK = {"memory_max_mb": lambda f: f * 0.10, "reroute_s": lambda f: 3.0, "pct": lambda f: 0.5}


def gate(card, floors_path, out):
    now = key_numbers(card)
    if set(card["expected"]) == set(TRACES):
        Path(out, "floors-proposed.json").write_text(json.dumps({k: v[0] for k, v in now.items()}, indent=1, sort_keys=True) + "\n")
    if not floors_path or not os.path.exists(floors_path):
        return []
    floors = json.loads(Path(floors_path).read_text())
    worse = []
    for k, floor in floors.items():
        if k.startswith("drivemate-") and k.split(":")[0][len("drivemate-"):] not in card["expected"]:
            continue
        if k not in now:
            worse.append(f"{k} was not measured")
            continue
        value, better = now[k]
        slack = next((fn(floor) for tag, fn in SLACK.items() if tag in k), 0)
        if (better == "higher" and value < floor - slack) or (better == "lower" and value > floor + slack):
            worse.append(f"{k}: {value} (floor {floor})")
    return worse


def main():
    d, out = sys.argv[1:3]
    floors_path = sys.argv[3] if len(sys.argv) > 3 else None
    os.makedirs(out, exist_ok=True)
    r = routing(d)
    route_res, outliers = r if r else (None, [])
    card = {"routing": route_res, "guidance": guidance(d), "matching": matching(d), "emulator": emulator(d),
            "traces": load(d, "traces.json"), "engine_builds": load(d, "engine_builds.json")}

    emu = card["emulator"] or {}
    mine = {v.get("trace"): v for v in emu.values() if v.get("app") == "drivemate"}
    card["screen"] = screens(d)
    card["expected"] = json.loads(os.environ["EXPECTED_TRACES"]) if "EXPECTED_TRACES" in os.environ else sorted(mine)
    check_inputs(d, card, card["expected"])
    Path(out, "scorecard.json").write_text(json.dumps(card, indent=1))
    md = ["# DriveMate scorecard", "", "Answers to the questions a driver asks, most important first.", ""]

    md += ["## 1. Does it stay open?", ""]
    if mine:
        md += ["| Trace | Driven | Interrupted | Crashes | Memory at most |", "| --- | --- | --- | --- | --- |"]
        md += [f"| {t} | {fmt(v.get('seconds_played'), ' s')} | {'yes' if interrupted(v) else 'no'} | {fmt(v.get('fatal_exceptions'))} | {fmt(v.get('pss_max_mb'), ' MB')} |"
               for t, v in sorted(mine.items())]
    else:
        md += ["Not driven in this run: no app code changed."]
    md.append("")

    md += ["## 2. Does it know where I am?", "", "Within 7 m of the simulated car. Valhalla uses the entire trace. DriveMate uses confident fixes near the original route before departure, so the percentages cannot be ranked.", "",
           "| Trace | Valhalla (reference) | DriveMate |", "| --- | --- | --- |"]
    vm = (card["matching"] or {}).get("valhalla") or {}
    for name in sorted(set(vm) | set(mine)):
        md.append(f"| {name} | {fmt((vm.get(name) or {}).get('placed_pct'), '%')} | {fmt(((mine.get(name) or {}).get('drive') or {}).get('placed_pct'), '%')} |")
    md.append("")

    md += ["## 3. Does it tell me what to do?", ""]
    if card["guidance"]:
        md += ["Turn locations are paired once within 40 m on shared approaches and departures. Counts do not judge wording or instruction correctness.", "",
               "| Route | Engine | Distance | Same road as DriveMate | Turns | Roundabout exits | Unpaired reference / shared | Unpaired DriveMate / shared |",
               "| --- | --- | --- | --- | --- | --- | --- | --- |"]
        for rid, row in card["guidance"].items():
            dmr = row["drivemate"]
            md.append(f"| {rid} | DriveMate | {dmr['distance_m']} m | | {dmr['turns']} | {dmr['roundabout_exits']} | | |")
            for e in ENGINES:
                if e in row:
                    x = row[e]
                    md.append(f"| | {e} | {x['distance_m']} m | {round(100 * x['same_route'])}% | {x['turns']} | {x['roundabout_exits']} | {x['missed_by_drivemate']} / {x['reference_shared']} | {x['extra_in_drivemate']} / {x['drivemate_shared']} |")
    spoken = [(t, p) for t, v in sorted(mine.items()) for p in ((v.get("drive") or {}).get("prompts") or []) if p.get("metres_before") is not None]
    if spoken:
        md += ["", "Confirmed voice playback and estimated distance to the next original route instruction", ""]
        md += [f"- {t}: {p['metres_before']} m, \"{p['text'][:80]}\"" for t, p in spoken[:40]]
    md.append("")

    md += ["## 4. Does it recover when I go wrong?", ""]
    md += ["An off-route match is a proxy. The trace records only the first route, so a different initial route can also trigger this measure.", ""]
    wrong = {t: v for t, v in mine.items() if "wrong" in t}
    md += [f"- {t}: " + ("matched away from the original route after " + fmt(v["drive"]["reroute_s"], " s") if v["drive"].get("rerouted") else "no recovery time measured") for t, v in sorted(wrong.items())] or ["Not driven in this run."]
    md.append("")

    md += ["## 5. Does it take a sensible route?", ""]
    if route_res:
        md += ["| Engine | Routed | Median time per route | Same route as DriveMate | DriveMate distance within 2% |",
               "| --- | --- | --- | --- | --- |",
               f"| DriveMate (phone memory, 192 MB) | {route_res['drivemate']['routed_pct']}% | {fmt(route_res['drivemate']['median_ms'], ' ms')} | | |"]
        for e in ENGINES:
            if e in route_res:
                x = route_res[e]
                md.append(f"| {e} (server) | {x['routed_pct']}% | {fmt(x['median_ms'], ' ms')} | {x['drivemate_same_route_pct']}% | {x['drivemate_distance_within_2pct']}% |")
        agree = [f"{k.replace('_same_route_pct', '').replace('_vs_', ' and ')}: {v}%" for k, v in route_res.items() if k.endswith("_same_route_pct") and "_vs_" in k]
        md += ["", "How often the comparison engines pick the same route as each other: " + ("; ".join(agree) or "not measured") + ".",
               f"Journeys where all comparison engines agree and DriveMate differs: **{route_res['drivemate_outliers']}** (listed worst first in fixes.md)."]
    else:
        md += ["Not measured in this run."]
    md.append("")

    md += ["## 6. Is it easy to read at a glance?", ""]
    if card["screen"]:
        md += ["| Screen | Touch targets | Smallest target | Under 48 dp | Under 76 dp (car rule) | Text items | Shortest text line |",
               "| --- | --- | --- | --- | --- | --- | --- |"]
        md += [f"| {page} | {sc['targets']} | {fmt(sc['smallest_target_dp'], ' dp')} | {sc['under_48dp']} | {sc['under_76dp']} | {sc['texts']} | {fmt(sc['smallest_text_dp'], ' dp')} |"
               for page, sc in card["screen"].items()]
    else:
        md += ["Not measured in this run."]
    md.append("")

    md += ["## 7. Is it smooth, light and quick to start?", ""]
    if emu:
        md += ["| App | Trace | Cold start | CPU per hour | Janky UI frames |", "| --- | --- | --- | --- | --- |"]
        md += [f"| {v.get('app')} | {v.get('trace')} | {fmt(v.get('cold_start_ms'), ' ms')} | {fmt(v.get('cpu_s_per_hour'), ' s')} | {fmt(v.get('ui_janky_pct'), '%')} |"
               for k, v in sorted(emu.items())]
    else:
        md += ["Not measured in this run."]
    md.append("")
    md += ranking(card.get("emulator") or {})
    open(os.path.join(out, "scorecard.md"), "w").write("\n".join(md))

    fixes = ["# Gaps to fix, worst first", "", "## Routes where every comparison engine agrees and DriveMate differs", ""]
    fixes += [f"- {o['id']} ({o['band']}): DriveMate {o['drivemate_m']} m vs {o['engines_m']} m ({o['extra_pct']:+.1f}%), from {o['o']} to {o['d']}" for o in outliers[:100]] or ["- none"]
    if card["guidance"]:
        fixes += ["", "## Unpaired turn locations on shared roads", ""]
        for rid, row in card["guidance"].items():
            for e in ENGINES:
                if e in row and row[e]["missed_by_drivemate"]:
                    fixes.append(f"- {rid}: {row[e]['missed_by_drivemate']} unpaired turns from {e} on shared roads")
    open(os.path.join(out, "fixes.md"), "w").write("\n".join(fixes) + "\n")
    worse = gate(card, floors_path, out)
    baseline = floors_path and Path(floors_path).exists() and json.loads(Path(floors_path).read_text())
    status = "All required measurements are within their floors." if baseline else "Baseline run. No floors set yet."
    gate_md = ["", "## Gate", ""] + ([f"- {w}" for w in worse] or [status])
    open(os.path.join(out, "scorecard.md"), "a").write("\n".join(gate_md) + "\n")
    print("\n".join(md + gate_md))
    sys.exit(1 if worse else 0)


if __name__ == "__main__":
    main()
