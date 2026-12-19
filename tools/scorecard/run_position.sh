#!/usr/bin/env bash
# run_position.sh TRACE_DIR OUT.json: DriveMate's fix filter and route matcher on every scorecard trace, plain Java.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
app="$root/app/src/main/java/com/drivemate/app"
build="$(mktemp -d)"
javac -nowarn -d "$build" $(for c in GeoMath NavigationMatch VehicleFilter ArchitecturePolicy LocationPipeline FixQualityPolicy LocationThresholds; do echo "$app/$c.java"; done) "$root/tools/scorecard/java/PositionRunner.java"
java -Xmx1g -cp "$build" com.drivemate.app.PositionRunner "$@"
rm -rf "$build"
