#!/bin/sh
# Launches the app against a throwaway data folder, snapshots every screen (light and dark) into
# target/ui-smoke (or $1), prints the native menu bar, and quits.
set -eu
cd "$(dirname "$0")/.."
mvn -q -B test-compile dependency:build-classpath -Dmdep.outputFile=target/classpath.txt -Dmdep.includeScope=test
CP="target/test-classes:target/classes:$(cat target/classpath.txt)"
FX=$(tr ':' '\n' < target/classpath.txt | grep -E 'javafx-(base|graphics|controls|fxml)-.*-mac' | paste -sd: -)
exec java --module-path "$FX" --add-modules javafx.controls,javafx.fxml -cp "$CP" app.UiSmokeCheck "${1:-target/ui-smoke}"
