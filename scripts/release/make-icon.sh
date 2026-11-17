#!/bin/sh
# Regenerates packaging/macos/ScheduleTracker.icns from app.tools.IconGenerator.
set -eu
cd "$(dirname "$0")/../.."
mvn -q -B test-compile dependency:build-classpath -Dmdep.outputFile=target/classpath.txt -Dmdep.includeScope=test
CP="target/test-classes:target/classes:$(cat target/classpath.txt)"
FX=$(tr ':' '\n' < target/classpath.txt | grep -E 'javafx-(base|graphics|controls)-.*-mac' | paste -sd: -)
java --module-path "$FX" --add-modules javafx.controls -Djava.awt.headless=true -cp "$CP" \
    app.tools.IconGenerator target/icon/icon-1024.png

ICONSET=target/icon/ScheduleTracker.iconset
rm -rf "$ICONSET" && mkdir -p "$ICONSET"
for size in 16 32 128 256 512; do
    sips -z $size $size target/icon/icon-1024.png --out "$ICONSET/icon_${size}x${size}.png" >/dev/null
    double=$((size * 2))
    sips -z $double $double target/icon/icon-1024.png --out "$ICONSET/icon_${size}x${size}@2x.png" >/dev/null
done
iconutil -c icns "$ICONSET" -o packaging/macos/ScheduleTracker.icns
echo "wrote packaging/macos/ScheduleTracker.icns"
