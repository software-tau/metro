#!/bin/bash
# Starts the Stau Metro sandbox IDE (runIde, platform line 263) with the Charts plugin DISABLED and opens the Java demo
# project of tools/kotlin-off. Usage: ./run-without-charts.sh [path-to-checkout]
# Only from 2026.3 on are the charts a plugin that can be disabled; in 2026.2 they are a module of the platform.
# The checkout defaults to the one that contains this script. When the IDE is closed, the sandbox is put back as it
# was (Charts enabled again).
set -e
TOOLS="$(cd "$(dirname "$0")" && pwd)"
KOTLIN_OFF="$(cd "$TOOLS/../kotlin-off" && pwd)"
WT="${1:-$(git -C "$TOOLS" rev-parse --show-toplevel)}"
CFG="$WT/.intellijPlatform/sandbox/stau-metro/IU-2026.3/config_runIde"
mkdir -p "$CFG"
BACKUP="$(mktemp)"
[ -f "$CFG/disabled_plugins.txt" ] && cp "$CFG/disabled_plugins.txt" "$BACKUP" || : > "$BACKUP"
restore() {
  cp "$BACKUP" "$CFG/disabled_plugins.txt"
  rm -f "$BACKUP"
  echo "Sandbox restored (Charts enabled again)."
}
trap restore EXIT
{ cat "$BACKUP"; echo com.intellij.platform.charts; } | sort -u > "$CFG/disabled_plugins.txt"
cd "$WT"
./gradlew runIde -PplatformLine=263 -PkotlinOffDemo="$KOTLIN_OFF/demo" -I "$KOTLIN_OFF/init-open-project.gradle"
