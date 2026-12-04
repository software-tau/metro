The project that `stau.metro.cli.MetricsCommandTest` runs the headless command over: two IntelliJ modules, `core` and
`app`, without a build tool, and `gate-profile.xml`, a profile whose thresholds of cyclomatic complexity make
`Branchy.grade` a warning. The test copies it to a temporary directory before each run.
