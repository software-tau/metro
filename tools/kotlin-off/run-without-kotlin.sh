#!/bin/bash
# Starts the Stau Metro sandbox IDE (runIde, platform line 262 by default) with the Kotlin plugin DISABLED and opens the
# demo project next to this script. Usage: ./run-without-kotlin.sh [path-to-checkout] [262|263]
# The checkout defaults to the one that contains this script. When the IDE is closed, the sandbox is put back as it
# was (Kotlin enabled again).
set -e
TOOLS="$(cd "$(dirname "$0")" && pwd)"
DEMO="$TOOLS/demo"
WT="${1:-$(git -C "$TOOLS" rev-parse --show-toplevel)}"
LINE="${2:-262}"
VER=$([ "$LINE" = 263 ] && echo "IU-2026.3" || echo "IU-2026.2.3")
CFG="$WT/.intellijPlatform/sandbox/stau-metro/$VER/config_runIde"
mkdir -p "$CFG"
BACKUP="$(mktemp)"
[ -f "$CFG/disabled_plugins.txt" ] && cp "$CFG/disabled_plugins.txt" "$BACKUP" || : > "$BACKUP"
restore() { cp "$BACKUP" "$CFG/disabled_plugins.txt"; rm -f "$BACKUP"; echo "Sandbox restored (Kotlin enabled again)."; }
trap restore EXIT
{ cat "$BACKUP"; echo org.jetbrains.kotlin; } | sort -u > "$CFG/disabled_plugins.txt"
cd "$WT"
./gradlew runIde -PplatformLine="$LINE" -PkotlinOffDemo="$DEMO" -I "$TOOLS/init-open-project.gradle"
