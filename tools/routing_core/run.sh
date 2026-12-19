#!/usr/bin/env bash
# run.sh CORE PAIRS.json OUT.json|check: route the journeys through the long-distance core (plain Java, no Android needed).
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
app="$root/app/src/main/java/com/drivemate/app"
build="$(mktemp -d)"
# DmTileEngine needs Android; the core only borrows its snap radius, so compile against a stand-in for that one value.
radius="$(grep -o 'SNAP_RADIUS_METRES=[0-9.]*' "$app/DmTileEngine.java")"
mkdir -p "$build/src"
printf 'package com.drivemate.app;\nfinal class DmTileEngine { static final double %s; }\n' "$radius" > "$build/src/DmTileEngine.java"
javac -d "$build" "$build/src/DmTileEngine.java" "$app"/{GeoMath,NativeFirst,RoutePreferences,DmCoreEngine}.java "$root/tools/routing_core/java/CoreRunner.java"
python3 - "$2" > "$build/journeys.tsv" <<'PY'
import json, sys
for p in json.load(open(sys.argv[1])):
    print(p["id"], p["band"], *p["o"], *p["d"], *p["via"], sep="\t")
PY
java -Xmx"${CORE_HEAP:-192m}" -cp "$build" com.drivemate.app.CoreRunner "$1" "$build/journeys.tsv" "$3"
rm -rf "$build"
