#!/usr/bin/env bash
# Use the same F-Droid build for all comparison drives. The map is regional.
set -euo pipefail
mkdir -p apps
case "$1" in
  osmand) id=net.osmand.plus; code=541103 ;;
  organicmaps) id=app.organicmaps; code=26120205 ;;
  *) exit 2 ;;
esac
curl --retry 3 -fsSL -o "apps/$1.apk" "https://f-droid.org/repo/${id}_${code}.apk"
echo "$id $code" | tee apps/version.txt
if [ "$1" = osmand ]; then
  case "$2" in
    city-*|rural-*|motorway-*) region=south-west-england ;;
    tunnel-*|roundabouts-*) region=south-east-england ;;
    *) echo "No offline region for $2"; exit 2 ;;
  esac
  file="Gb_england_${region}_europe_2.obf.zip"
  curl --retry 3 -fsSL -o apps/region.zip "https://download.osmand.net/download?standard=yes&file=$file"
  unzip -ojq apps/region.zip '*.obf' -d apps
  sha256sum apps/*.obf >> apps/version.txt
fi
sha256sum "apps/$1.apk" >> apps/version.txt
