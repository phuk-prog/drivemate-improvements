#!/usr/bin/env bash
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
./gradlew --no-daemon -q -p "$here/gps" assembleDebug
cp "$here/gps/build/outputs/apk/debug/gps-debug.apk" gps.apk
