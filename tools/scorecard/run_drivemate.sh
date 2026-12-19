#!/usr/bin/env bash
# run_drivemate.sh CORE WAYS ROUTES.json OUT.json: DriveMate's routes and turn-by-turn steps for the scorecard test
# routes, on plain Java (no phone). Compiles the app's own routing and guidance classes, with two tiny stand-ins
# for Android classes that only time and log.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
app="$root/app/src/main/java/com/drivemate/app"
here="$root/tools/scorecard/java"
json="${ORG_JSON_JAR:-}"
if [ -z "$json" ]; then
  json="$(find "$HOME/.gradle" -name "json-2*.jar" -path "*org.json*" 2>/dev/null | head -1 || true)"
fi
if [ -z "$json" ]; then
  json="$(mktemp -d)/json.jar"
  curl -sfL -o "$json" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar
fi
build="$(mktemp -d)"
classes="GeoMath NativeFirst RoutePreferences DmCoreEngine CoreWays JunctionDetail NativeManeuvers RouteInstruction
  NativeMapScene RoundaboutExits RouteIntelligence TurnBands MappedEnforcement NativeRouteIntelligence RegionPlaceIndex
  RouteMotionIndex RouteRoadsideAwareness PlacePrefixIndex AddressQuery CrossingType CurveWarnings GuidanceLogic LaneTags
  LowBridge MapDetailPolicy MappedSpeedLimits NativeMapProjection RouteMapPolicy DmTileEngine AlternativeRoutes
  BinaryRoutingTile DmCellPlanner LongCostTable NodeText RoadUsePenalty RouteDelays StartSnap TurnPenalty TurnRestrictions
  ViaRules"
javac -nowarn -cp "$json" -d "$build" "$here/android/os/SystemClock.java" "$here/android/util/Log.java" \
  $(for c in $classes; do echo "$app/$c.java"; done) "$here/GuidanceRunner.java"
java -Xmx"${CORE_HEAP:-512m}" -cp "$build:$json" com.drivemate.app.GuidanceRunner "$@"
rm -rf "$build"
