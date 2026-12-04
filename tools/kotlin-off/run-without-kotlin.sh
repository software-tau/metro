#!/bin/bash
# Starts the Stau Metro sandbox IDE (runIde, platform line 262 by default) with the Kotlin plugin DISABLED and opens the
# demo project next to this script. Usage: ./run-without-kotlin.sh [path-to-checkout] [262|263]
# The checkout defaults to the one that contains this script. The IDE version and the sandbox are the build's own:
# init-kotlin-off.gradle has the sandbox task of runIde disable Kotlin, and the next plain runIde enables it again.
set -e
TOOLS="$(cd "$(dirname "$0")" && pwd)"
WT="${1:-$(git -C "$TOOLS" rev-parse --show-toplevel)}"
LINE="${2:-262}"
cd "$WT"
exec ./gradlew runIde -PplatformLine="$LINE" -PkotlinOffDemo="$TOOLS/demo" -I "$TOOLS/init-kotlin-off.gradle"
