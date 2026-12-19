#!/usr/bin/env python3
"""engines.py ENGINE URL PAIRS.json OUT.json [ROUTES.json OUT_STEPS.json]

Routes the scorecard journeys through one comparison engine running locally (osrm, graphhopper or valhalla) and
writes rows in the same shape as DriveMate's CoreRunner: id, ok, ms, distance_m, duration_s, geometry [[lat, lon]].
With ROUTES.json it also writes each test route's turn-by-turn steps, normalised to one list of
{at_m, type, modifier, exit, road, lanes} so the scorecard can compare guidance across engines.
"""
import json
import sys
import time
import urllib.request


def get(url, body=None, timeout=120):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json"} if data else {})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.load(r)
    except urllib.error.HTTPError as e:
        return {"_error": f"HTTP {e.code}: {e.read()[:200].decode(errors='replace')}"}
    except Exception as e:  # noqa: BLE001 - any failure is a failed route, recorded in the row
        return {"_error": str(e)[:200]}


def decode_polyline6(s):
    """Valhalla's shape: Google polyline at 1e6 precision."""
    out, i, lat, lon = [], 0, 0, 0
    while i < len(s):
        for which in (0, 1):
            shift = result = 0
            while True:
                b = ord(s[i]) - 63
                i += 1
                result |= (b & 0x1F) << shift
                shift += 5
                if b < 0x20:
                    break
            d = ~(result >> 1) if result & 1 else result >> 1
            if which == 0:
                lat += d
            else:
                lon += d
        out.append([lat / 1e6, lon / 1e6])
    return out


# --- one route per engine -------------------------------------------------------------------------------------------

def osrm(url, points, steps=False):
    coords = ";".join(f"{lon},{lat}" for lat, lon in points)
    q = "overview=full&geometries=geojson&annotations=nodes,duration,distance" + ("&steps=true" if steps else "")
    r = get(f"{url}/route/v1/driving/{coords}?{q}")
    if "_error" in r or r.get("code") != "Ok":
        return {"ok": False, "error": r.get("_error") or r.get("code")}
    route = r["routes"][0]
    row = {"ok": True, "distance_m": route["distance"], "duration_s": route["duration"],
           "geometry": [[round(c[1], 6), round(c[0], 6)] for c in route["geometry"]["coordinates"]],
           "node_ids": [n for leg in route["legs"] for n in leg["annotation"]["nodes"]]}
    if steps:
        row["steps"], row["raw"] = osrm_steps(route), route
    return row


def osrm_steps(route):
    out, at = [], 0.0
    for leg in route["legs"]:
        for s in leg["steps"]:
            m = s["maneuver"]
            lanes = None
            if s.get("intersections") and s["intersections"][0].get("lanes"):
                lanes = [{"valid": l["valid"], "dirs": l["indications"]} for l in s["intersections"][0]["lanes"]]
            out.append({"at_m": round(at), "type": m["type"], "modifier": m.get("modifier", ""), "exit": m.get("exit"),
                        "road": s.get("ref") or s.get("name") or "", "lanes": lanes})
            at += s["distance"]
    return out


GH_SIGN = {-98: "u-turn", -8: "u-turn", -7: "keep left", -3: "sharp left", -2: "left", -1: "slight left", 0: "straight",
           1: "slight right", 2: "right", 3: "sharp right", 4: "arrive", 5: "via", 6: "roundabout", 7: "keep right", 8: "u-turn"}


def graphhopper(url, points, steps=False):
    body = {"points": [[lon, lat] for lat, lon in points], "profile": "car", "points_encoded": False,
            "instructions": steps, "calc_points": True}
    r = get(f"{url}/route", body)
    if "_error" in r or not r.get("paths"):
        return {"ok": False, "error": r.get("_error") or r.get("message")}
    p = r["paths"][0]
    row = {"ok": True, "distance_m": p["distance"], "duration_s": p["time"] / 1000,
           "geometry": [[round(c[1], 6), round(c[0], 6)] for c in p["points"]["coordinates"]]}
    if steps:
        out, at = [], 0.0
        for ins in p.get("instructions", []):
            kind = GH_SIGN.get(ins["sign"], str(ins["sign"]))
            out.append({"at_m": round(at), "type": "roundabout" if ins["sign"] == 6 else kind,
                        "modifier": "" if ins["sign"] == 6 else kind, "exit": ins.get("exit_number"),
                        "road": ins.get("street_ref") or ins.get("street_name") or "", "lanes": None})
            at += ins["distance"]
        row["steps"] = out
    return row


VALHALLA_TYPE = {1: "depart", 2: "depart", 3: "depart", 4: "arrive", 5: "arrive", 6: "arrive", 7: "becomes",
                 8: "continue", 9: "slight right", 10: "right", 11: "sharp right", 12: "u-turn", 13: "u-turn",
                 14: "sharp left", 15: "left", 16: "slight left", 17: "ramp straight", 18: "ramp right", 19: "ramp left",
                 20: "exit right", 21: "exit left", 22: "stay straight", 23: "keep right", 24: "keep left", 25: "merge",
                 26: "roundabout", 27: "exit roundabout", 28: "ferry", 29: "ferry exit", 37: "merge right", 38: "merge left"}


def valhalla(url, points, steps=False):
    body = {"locations": [{"lat": lat, "lon": lon} for lat, lon in points], "costing": "auto",
            "directions_options": {"units": "kilometers", "language": "en-GB"}}
    if not steps:
        body["directions_type"] = "none"
    r = get(f"{url}/route", body)
    if "_error" in r or "trip" not in r:
        return {"ok": False, "error": r.get("_error") or r.get("error")}
    trip = r["trip"]
    geometry = [pt for leg in trip["legs"] for pt in decode_polyline6(leg["shape"])]
    row = {"ok": True, "distance_m": trip["summary"]["length"] * 1000, "duration_s": trip["summary"]["time"],
           "geometry": [[round(a, 6), round(b, 6)] for a, b in geometry]}
    if steps:
        out, at = [], 0.0
        for leg in trip["legs"]:
            for m in leg.get("maneuvers", []):
                kind = VALHALLA_TYPE.get(m["type"], str(m["type"]))
                road = (m.get("street_names") or [""])[0]
                out.append({"at_m": round(at), "type": kind, "modifier": "", "exit": m.get("roundabout_exit_count"),
                            "road": road, "lanes": m.get("lanes"), "text": m.get("instruction", "")})
                at += m["length"] * 1000
        row["steps"] = out
    return row


ENGINES = {"osrm": osrm, "graphhopper": graphhopper, "valhalla": valhalla}


def main():
    engine, url, pairs_path, out_path = sys.argv[1:5]
    fn = ENGINES[engine]
    rows, ok = [], 0
    for p in json.load(open(pairs_path)):
        start = time.perf_counter()
        r = fn(url, [p["o"], p["d"]])
        r.pop("node_ids", None) if engine != "osrm" else None
        r = {"id": p["id"], "band": p["band"], "ms": round((time.perf_counter() - start) * 1000, 2), **r}
        ok += r["ok"]
        rows.append(r)
    json.dump({"engine": engine, "rows": rows}, open(out_path, "w"))
    print(f"{engine}: {ok}/{len(rows)} journeys routed")
    if len(sys.argv) > 6:
        routes = json.load(open(sys.argv[5]))["routes"]
        out = {}
        for t in routes:
            r = fn(url, [t["from"], t["to"]], steps=True)
            r.pop("raw", None)
            out[t["id"]] = r
            print(f"{engine} {t['id']}: ok={r['ok']} {round(r.get('distance_m', 0))} m, {len(r.get('steps', []))} steps")
        json.dump(out, open(sys.argv[6], "w"))


if __name__ == "__main__":
    main()
