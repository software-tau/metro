# Changelog

## Unreleased

### Added

- Continuous integration on GitHub Actions: every push to `main` and every pull request builds, tests and verifies
  the plugin for the 262 and 263 platform lines, and a `release/<version>` tag drafts a GitHub release with both
  plugin ZIPs.

### Changed

### Fixed

- JUnit 5 `@ParameterizedTest`, `@RepeatedTest`, `@TestFactory`, `@TestTemplate` and annotations marked with
  `@Testable` count as tests in the test metrics.
- The order and the widths of the columns of a results table are kept when the table shows fewer columns, for instance
  with the filter for warnings on.

## 0.1.1 - 2026-12-01

### Changed

- The plugin has its own icon, a gauge, in place of the platform template one.

## 0.1.0 - 2026-11-28

### Added

- First release: **Code | Calculate Metrics...** measures a Java or Kotlin (JVM) project, or a chosen scope.
- Metrics for methods, classes, interfaces, packages, modules and the project: size, complexity, coupling,
  cohesion, inheritance and documentation.
- A Summary tab with the hot spots, the elements that go beyond a threshold, worst first.
- Reference thresholds from a metrics catalog, and profiles to inherit, customize or switch them off per metric.
- Charts: distribution, cumulative distribution, concentration, changes since a snapshot, and a map of the code.
- Export of the results to CSV and XML.
- Help texts for every metric, in English and Spanish.
