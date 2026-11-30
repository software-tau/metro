# Kotlin-off demo

Java-only project (plain IntelliJ module, nothing to import) to check Stau Metro with the Kotlin plugin disabled.

1. `../run-without-kotlin.sh` (optional args: checkout path, platform line 262|263). It disables `org.jetbrains.kotlin` in the
   sandbox IDE and opens this project; when you close the IDE it restores the sandbox.
2. In the sandbox IDE: Help > About / Settings > Plugins should show Kotlin disabled and Stau Metro enabled.
3. Run Stau Metro on the project (calculate metrics) and check that the tool window shows values for `demo.Shapes`,
   `demo.Counter` and their methods, and that no error notification or `idea.log` entry about Stau/Kotlin appears
   (`<checkout>/.intellijPlatform/sandbox/stau-metro/IU-2026.2.3/log_runIde/idea.log`).
