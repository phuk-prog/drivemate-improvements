#!/usr/bin/env bash
# run_position.sh TRACE_DIR OUT.json: DriveMate's fix filter and route matcher on every scorecard trace, plain Java.
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
app="$root/app/src/main/java/com/drivemate/app"
build="$(mktemp -d)"
json="$(find "$HOME/.gradle" -name "json-2*.jar" -path "*org.json*" 2>/dev/null | head -1 || true)"
if [ -z "$json" ]; then json="$(mktemp -d)/json.jar"; curl -sfL -o "$json" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar; fi
classes="GeoMath NativeFirst RoutePreferences DmCoreEngine CoreWays JunctionDetail NativeManeuvers RouteInstruction NativeMapScene RoundaboutExits RouteIntelligence TurnBands MappedEnforcement NativeRouteIntelligence RegionPlaceIndex RouteMotionIndex RouteRoadsideAwareness PlacePrefixIndex AddressQuery CrossingType CurveWarnings GuidanceLogic LaneTags LowBridge MapDetailPolicy MappedSpeedLimits NativeMapProjection RouteMapPolicy DmTileEngine AlternativeRoutes BinaryRoutingTile DmCellPlanner LongCostTable NodeText RoadUsePenalty RouteDelays StartSnap TurnPenalty TurnRestrictions ViaRules NavigationMatch VehicleFilter ArchitecturePolicy LocationPipeline FixQualityPolicy LocationThresholds RouteDeadReckoner DeadReckoner NavRoute RouteProjectionIndex RouteRenderGeometry TunnelSpans RouteTiming TrafficTimingPolicy VehicleSpeedCap"
javac -nowarn -cp "$json" -d "$build" "$root/tools/scorecard/java/android/os/SystemClock.java" "$root/tools/scorecard/java/android/util/Log.java" \
  $(for c in $classes; do echo "$app/$c.java"; done) "$root/tools/scorecard/java/PositionRunner.java"
java -Xmx1g -cp "$build:$json" com.drivemate.app.PositionRunner "$@"
rm -rf "$build"
