# Stau Metro

[![CI](https://github.com/software-tau/metro/actions/workflows/ci.yml/badge.svg)](https://github.com/software-tau/metro/actions/workflows/ci.yml)

Stau Metro is an IntelliJ IDEA plugin that computes code complexity metrics and statistics for Java and Kotlin
projects. Choose **Code | Calculate Metrics...** (also in the context menu of the Project view and in the Stau Metro
tool window) to measure the whole project or a chosen scope.

- Hundreds of metrics for methods, classes, interfaces, packages, modules and the project: size, complexity,
  coupling, cohesion, inheritance, documentation and more. Kotlin is measured by every metric that
  applies to it, for methods, classes, interfaces, packages, modules and the project.
  Only Kotlin for the JVM is measured, and `.kts` scripts have no rows: a file of another platform adds nothing to
  the results, although its lines and the file counts still count. The row of a Kotlin declaration is named as it is
  written in Kotlin, for example `p.KKt.f()` for `fun f()` in `p/K.kt` and `p.C.m(Int)` for a member,
  `p.KKt.String.ext(Int)` for `fun String.ext(n: Int)`, `p.C.constructor(String)` for a secondary constructor,
  `p.C.twice.get()` for the accessor of `val twice`, `p.C.<init>(Int)` for the initialization of `class C(val x: Int)`
  (its primary constructor, `init` blocks and property initializers and delegates) and `p.C$1.run()` for a member of
  the first object expression of that initialization.
- A Summary tab with the hot spots: the elements that go beyond a threshold, worst first.
- Reference thresholds from a metrics catalog, which you can inherit, customize or switch off per metric in your own
  profiles. Several prebuilt profiles are included.
- Charts: distribution, cumulative distribution, concentration, changes since a snapshot, and a map of
  the code sized by its lines and coloured by the metric.
- Export of the results to CSV and XML.
- Keyboard shortcuts, the chord Ctrl+Alt+Shift+9 (Command+Option+Shift+9 on macOS) and then `C` to calculate, `R` to
  recalculate, `D` to recalculate and compare, `S` to compare with a snapshot and `E` to export; they can be changed in
  **Settings | Keymap**, and every action is also found with Find Action.
- Help texts for every metric, in English and Spanish.

## Requirements

- IntelliJ IDEA 2026.2 or later (the charts module is not available in other IDEs).
- JDK 25 to build. Gradle downloads it through the foojay resolver when no local JDK matches.

## Building and testing

```sh
./gradlew buildPlugin                 # plugin for the 2026.2 line (262)
./gradlew buildPlugin -PplatformLine=263   # plugin for 2026.3 and later
./gradlew test                        # unit and platform tests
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

## License

Stau Metro is licensed under the [Apache License, Version 2.0](LICENSE). It is based on
[MetricsReloaded](https://github.com/BasLeijdekkers/MetricsReloaded) by Bas Leijdekkers (Sixth and Red River
Software), also licensed under the Apache License 2.0. Its source code has been rewritten, but its metric catalog,
profile and result model, and parts of its user interface come from MetricsReloaded. Stau Metro is an independent
project, not affiliated with or endorsed by the MetricsReloaded authors; see [NOTICE](NOTICE).
