#!/bin/bash
# Starts the Stau Metro sandbox IDE (runIde, platform line 263) with the Charts plugin DISABLED and opens the Java demo
# project of tools/kotlin-off. Usage: ./run-without-charts.sh [path-to-checkout]
# Only from 2026.3 on are the charts a plugin that can be disabled; in 2026.2 they are a module of the platform.
# The checkout defaults to the one that contains this script. The IDE version and the sandbox are the build's own:
# init-charts-off.gradle has the sandbox task of runIde disable Charts, and the next plain runIde enables it again.
set -e
TOOLS="$(cd "$(dirname "$0")" && pwd)"
WT="${1:-$(git -C "$TOOLS" rev-parse --show-toplevel)}"
cd "$WT"
exec ./gradlew runIde -PplatformLine=263 -PchartsOffDemo="$TOOLS/../kotlin-off/demo" -I "$TOOLS/init-charts-off.gradle"
