# Optional charts

MTR-57. The plugin depends on the charts module of the platform without condition: it does not load in Android
Studio or in any other IDE without that module, it does not load in IntelliJ IDEA 2026.3 when the Charts plugin is
disabled, and every version is built and published twice (262 and 263).

## Where the dependency is today

- `plugin.xml` includes `META-INF/stau.metro-charts.xml`, which the build takes from `src/main/resources-262` (a
  `<dependencies><module name="intellij.charts"/>`) or `src/main/resources-263` (a `<depends>` on
  `com.intellij.platform.charts`).
- The main code uses the charts package directly: `ColumnMenu` and `ShowChartsAction` open `ChartsDialog`, ask
  `ChartKind` whether a column has charts and build `ChartData`; `HotSpotTexts` and `SummaryPanel` format numbers with
  `AxisTicks`.

## How the platform loads it

Checked in the 2026.2 and 2026.3 distributions:

- 2026.2: `intellij.charts` is a content module of the core (`lib/intellij.charts.jar`), public, namespace
  `jetbrains`.
- 2026.3: it became `intellij.charts.shared`, the only content module of the bundled Charts plugin
  (`com.intellij.platform.charts`), public, namespace `jetbrains`. The plugin jar itself has no classes.
- A plugin can declare `<content>` modules next to its `<depends>`. A content module is optional by default: it loads
  only when all of its `<dependencies>` are there, and otherwise it is skipped without error.
- A content module that has no jar of its own (its descriptor and classes are in the main jar) must name a `package`.
  It gets its own class loader, which loads only that package; the main class loader refuses to load that package,
  so the main code cannot reach the charts by accident. The module sees the main plugin's classes.
- Two content modules may name the same package: the platform only checks that the modules it actually loads do not
  share one.

## Design

- The charts become content modules of the plugin, with their classes in the main jar and
  `package="stau.metro.ui.charts"`:
  - `stau.metro.charts.platform` depends on the module `intellij.charts` (2026.2);
  - `stau.metro.charts.plugin` depends on the module `intellij.charts.shared` (2026.3 and later).

  At most one of them loads in an IDE. Both register the same extension. With neither (Android Studio, other IDEs,
  or 2026.3 with the Charts plugin disabled) the plugin loads, calculates, exports and compares as before, and the
  column menu has no Charts... item (the option the card proposes first).
- One artifact per version for 2026.2 and later: the descriptors no longer differ per platform line, so the version
  loses its `-262`/`-263` suffix, `since-build` stays 262 and there is no `until-build`. `-PplatformLine=263` still
  builds and tests the same plugin against 2026.3; the artifact to publish is the default one, built against 2026.2.
- The main code reaches the charts only through a new extension point, `stau.metro.chartsProvider`
  (`stau.metro.ui.results.ChartsProvider`): whether a metric has charts, and the dialog for a column. The data that
  crosses it, `ChartData` and `ChartElement`, moves to `stau.metro.ui.results`, next to `ChartDataCollector`.
- The number formatting that the summary shares with the charts moves from `AxisTicks` to `stau.metro.i18n.NumberTexts`;
  `AxisTicks` keeps the ticks.
- `PlotRenderer` stays the only class that touches `intellij.charts` and lets-plot. lets-plot has no stable Java API
  to turn a raw spec into the processed spec that `ChartPage.createPlot` takes, so it keeps using
  `MonolithicCommon.processRawSpecs` and `PlotConfig`; it now also catches `LinkageError`, so an incompatible
  lets-plot in a future IDE shows "The chart could not be drawn" instead of breaking the dialog. `verifyPlugin`
  reports such a change as a compatibility problem, and the tests have lets-plot build every kind of plot of the
  charts (histogram, cumulative distribution, zone changes) on both lines.

## Checks

- `ArchitectureTest`: no main class outside `stau.metro.ui.charts` names that package, `intellij.charts` or lets-plot;
  inside it only `PlotRenderer` touches them; `plugin.xml` does not depend on the charts and declares them as
  optional content modules whose descriptors name the package and only classes of it.
- Platform tests: exactly one charts provider is registered on each line (the module of that line); with the
  extension point masked, the column menu has no Charts... item, and a run is calculated, exported and compared.
- `verifyPlugin` checks the artifact against the recommended IntelliJ IDEA releases from 2026.2 on and against the
  latest Android Studio release from 2026.2 on, which has no charts module. It lists the charts module that an IDE
  lacks as an optional missing dependency, which does not fail the check.
- `tools/charts-off/run-without-charts.sh` starts the 2026.3 sandbox with the Charts plugin disabled, for a manual
  check like the Kotlin-off one.
