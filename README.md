# Stau Metro

[![CI](https://github.com/software-tau/metro/actions/workflows/ci.yml/badge.svg)](https://github.com/software-tau/metro/actions/workflows/ci.yml)

Stau Metro is a plugin for IntelliJ IDEA and Android Studio that computes code complexity metrics and statistics
for Java and Kotlin projects. Choose **Code | Calculate Metrics...** (also in the context menu of the Project view and in
the Stau Metro tool window) to measure the whole project or a chosen scope.

- Hundreds of metrics for methods, classes, interfaces, packages, modules and the project: size, complexity,
  coupling, cohesion, inheritance, documentation and more. Kotlin is measured by every metric that
  applies to it, for methods, classes, interfaces, packages, modules and the project.
  Only Kotlin for the JVM is measured, and `.kts` scripts have no rows: a file of another platform adds nothing to
  the results, although its lines and the file counts still count. The row of a Kotlin declaration is named as it is
  written in Kotlin, for example `p.KKt.f()` for `fun f()` in `p/K.kt` and `p.C.m(Int)` for a member,
  `p.KKt.String.ext(Int)` for `fun String.ext(n: Int)`, `p.C.constructor(String)` for a secondary constructor,
  `p.C.twice.get()` for the accessor of `val twice`, `p.C.<init>(Int)` for the initialization of `class C(val x: Int)`
  (its primary constructor, `init` blocks and property initializers and delegates) and `p.C$1.run()` for a member of
  the first object expression of that initialization. The top-level functions and properties of `p/K.kt` also have a
  class row, `p.KKt` (or the name given by `@file:JvmName`), with their complexity, response, operations, lines and
  coupling.
- **Only files changed since** in the scope dialog limits the scope to the files changed since a branch or a commit
  (the main branch by default), plus the changes not yet committed, to review what you are changing before opening a
  pull request. It appears when the project uses Git and the Git plugin is enabled. The package, module and project
  metrics of such a run cover only those files, which the name of the results tab says. **Code | Repeat Last
  Calculation** (the chord Ctrl+Alt+Shift+9 and then `L`, also in the toolbar of the results) calculates again with the
  last scope and profile, without the dialog.
- A Summary tab with the hot spots: the elements that go beyond a threshold, worst first.
- Metrics in the editor, without a run: hints above each method and class with its cyclomatic and cognitive
  complexity or its weighted method complexity (others can be switched on, or all off, in
  **Settings | Editor | Inlay Hints | Other**), and the inspection *Stau Metro: threshold exceeded*, which reports the
  values beyond the thresholds of a profile in the editor and in **Code | Inspect Code**. Both use the last used
  profile by default and only the metrics that an element's own code gives; the ones that need the rest of the
  project (callers, inheritors, coupling, dependencies) stay with Calculate Metrics.
- A filter by name on every results table, and columns you can hide or show, with a Reset Layout to go back to the
  default table.
- Reference thresholds from a metrics catalog, which you can inherit, customize or switch off per metric in your own
  profiles. Several prebuilt profiles are included.
- Charts: distribution, cumulative distribution, concentration, changes since a snapshot, and a map of
  the code sized by its lines and coloured by the metric (IntelliJ IDEA only).
- Export of the results to CSV, XML, JSON and a self-contained HTML report, all of them of everything, of only the
  rows the tables show (with the filter on, only those that exceed a threshold) or of only the Summary. The JSON is
  meant for scripts: stable metric identifiers, plain numbers, the thresholds applied and the severity of each value,
  and nothing that depends on the language of the IDE. Its layout is described in
  [docs/json-export.md](docs/json-export.md).
- Keyboard shortcuts, the chord Ctrl+Alt+Shift+9 (Command+Option+Shift+9 on macOS) and then `C` to calculate, `R` to
  recalculate, `D` to recalculate and compare, `S` to compare with a snapshot, `E` to export and `L` to repeat the last
  calculation; they can be changed in **Settings | Keymap**, and every action is also found with Find Action.
- Help texts for every metric, in English and Spanish.

## Screenshots

<!-- Add the images to docs/images/ and reference them here, for example:
![Results table](docs/images/results-table.png)
![Summary tab](docs/images/summary.png)
![Code map](docs/images/code-map.png)
-->

Screenshots of the results table, the Summary tab and the code map will be added here.

## Installation

From disk:

1. Download the plugin ZIP from <https://metro.stau.me>.
2. In IntelliJ IDEA open **Settings | Plugins**, click the gear icon and choose **Install Plugin from Disk...**.
3. Select the ZIP and restart the IDE.

Use the build for your IDE line: 2026.2 (262) or 2026.3 and later (263). The Marketplace listing will be linked
here once it is approved.

## Requirements

- IntelliJ IDEA 2026.2 or later, or another IDE with Java support from 2026.2 on, such as Android Studio. The charts
  need the charts module of IntelliJ IDEA (the Charts plugin from 2026.3 on): without it everything else works and
  the column menu of the results has no Charts... item.
- JDK 25 to build. Gradle downloads it through the foojay resolver when no local JDK matches.

## Building and testing

```sh
./gradlew buildPlugin                 # plugin for 2026.2 and later, built against 2026.2 (262)
./gradlew buildPlugin -PplatformLine=263   # the same plugin, built and tested against 2026.3
./gradlew test                        # unit and platform tests
./gradlew verifyPlugin                # Plugin Verifier on IntelliJ IDEA and Android Studio from 2026.2 on
./gradlew runIde                      # sandbox IDE with the plugin installed
```

`./gradlew verifyPlugin` checks the plugin against the recommended IDEs of the platform line (it downloads them).

Continuous integration (GitHub Actions) runs `./gradlew buildPlugin test verifyPlugin -PplatformLine=<line>` for 262
and 263 on every push to `main` and on every pull request, so a pull request shows one check per line, and uploads
the plugin ZIPs (and, if a run fails, the test and verification reports) as artifacts. Pushing a tag `release/<version>`
builds both ZIPs and attaches them to a draft GitHub release; it neither signs the plugin nor publishes it to
JetBrains Marketplace.

Other tasks:

- `./gradlew test -Pbenchmark=true` runs only the benchmark (`stau.metro.bench.MetricsRunBenchmark`) on the sources
  of Guava, Commons Math and Commons Collections; `-PbenchmarkJfr=<file>` also records a JFR session.
- `./gradlew test -Pbenchmark=true --tests stau.metro.bench.ReachableCountBenchmark` times the transitive
  dependency counts over a synthetic graph of 20,000 classes, against the breadth-first walk they replaced.
- `./gradlew test -Pbenchmark=true --tests stau.metro.bench.DependencyMapBuildBenchmark` times the build of the
  dependency map over the same corpus and prints a digest of what it answers, to compare two versions; the report
  goes to `build/benchmark`.
- `tools/charts-off/run-without-charts.sh` starts the sandbox IDE with the Charts plugin disabled (see
  `tools/charts-off/README.md`).
- `./gradlew test -Pbenchmark=true --tests stau.metro.bench.KotlinMetricsBenchmark` times the Kotlin side of a run
  (full profile, dependency map and class counts) over a generated corpus of Kotlin files; the report and the value
  digests go to `build/benchmark`.

## License

Stau Metro is licensed under the [Apache License, Version 2.0](LICENSE). It is based on
[MetricsReloaded](https://github.com/BasLeijdekkers/MetricsReloaded) by Bas Leijdekkers (Sixth and Red River
Software), also licensed under the Apache License 2.0. Its source code has been rewritten, but its metric catalog,
profile and result model, and parts of its user interface come from MetricsReloaded. Stau Metro is an independent
project, not affiliated with or endorsed by the MetricsReloaded authors; see [NOTICE](NOTICE).
