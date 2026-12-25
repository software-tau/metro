# Kotlin-off demo

Java-only project (plain IntelliJ module, nothing to import) to check Stau Metro with the Kotlin plugin disabled.

## What the tests cover

`./gradlew test` runs `stau.metro.plugin.KotlinOptionalDependencyTest`, which reads the compiled classes: starting from
every class that `plugin.xml` (and the descriptors it includes) registers, it follows every plugin class they refer to
and fails if any of them refers to a class of the Kotlin plugin (`org.jetbrains.kotlin.*`). Only what
`stau.metro-kotlin.xml` registers may lead to Kotlin classes, since the IDE loads that descriptor only when Kotlin is
enabled. The failure message shows the chain from the registered class to the one that refers to Kotlin.
`stau.metro.ArchitectureTest` also keeps the Kotlin sources in `stau.metro.metrics.kotlin`.

The tests do not start an IDE, so they leave out what only the running IDE shows: that the descriptors load with the
Kotlin plugin missing, classes reached through reflection, and the plugin's behaviour (actions, tool window, results)
without Kotlin. Check those by hand before a release, or after changing `plugin.xml`, `stau.metro-kotlin.xml` or the
language support.

## Checking by hand

1. `../run-without-kotlin.sh` (optional args: checkout path, platform line 262|263). It starts the sandbox IDE of the
   build (`runIde`) with `org.jetbrains.kotlin` disabled and opens this project. The next plain `./gradlew runIde`
   enables Kotlin again.
2. In the sandbox IDE: Help > About / Settings > Plugins should show Kotlin disabled and Stau Metro enabled.
3. Run Stau Metro on the project (calculate metrics) and check that the tool window shows values for `demo.Shapes`,
   `demo.Counter` and their methods, and that no error notification or `idea.log` entry about Stau/Kotlin appears
   (`runIde` prints the path of `idea.log` as `IDE logs: ...` when it starts).
4. Open `demo.Shapes` in the editor: the metric hints show above the class and its methods, Settings > Editor >
   Inlay Hints > Other > Java lists *Stau Metro metrics* (and no Kotlin entry for it), and Settings > Editor >
   Inspections lists *Stau Metro: value beyond a threshold*. Code > Inspect Code on the project runs it without errors.
