# Headless command for CI: metrics from the command line, with a quality gate

## Goal

Run Stau Metro without a user interface, so that a build can calculate the metrics of a project, keep them as files and
fail when the code goes beyond the thresholds of a profile or gets worse than a reference snapshot:

```sh
idea.sh stau-metro <project> [options]          # Linux
idea64.exe stau-metro <project> [options]       # Windows
"/Applications/IntelliJ IDEA.app/Contents/MacOS/idea" stau-metro <project> [options]   # macOS
```

The IDE must not be running with the same configuration directory (a CI agent has its own; locally, close the IDE or
point `IDEA_PROPERTIES` at another configuration and system directory).

The platform starts headless only for the commands it knows (`inspect`, `format`...) or when the JVM has
`-Djava.awt.headless=true`; for `stau-metro` that property has to be given (`JAVA_TOOL_OPTIONS`, or a line in the
`.vmoptions` file of the IDE). Without it the IDE starts in GUI mode: the command still runs on a desktop, but a CI
agent without a display cannot start the IDE at all.

## Command line

| Option                    | Meaning                                                                                          | Default            |
|---------------------------|--------------------------------------------------------------------------------------------------|--------------------|
| `<project>`               | The directory of the project: an IntelliJ project (`.idea`), a Gradle build or a Maven `pom.xml` | required           |
| `--profile <profile>`     | The id of an included profile (`quick-health-check`, `complexity`...), its name in English or Spanish, the name of a user profile of the IDE configuration, or the path of a profile file (`.xml`, or any argument with a path separator) | `quick-health-check` |
| `--scope <scope>`         | `project`, `module:<name>` or `directory:<path>` (absolute, or relative to the project directory)  | `project`          |
| `--output <file>`         | A file to write; repeatable. The format comes from the extension: `.csv`, `.xml`, `.html`/`.htm`, `.met` (snapshot) | none |
| `--format <format>`       | `csv`, `xml`, `html` or `snapshot`, for an output whose extension is another one; only with one `--output` | from the extension |
| `--baseline <file.met>`   | A snapshot to compare with: only what got worse than in it fails                                 | none               |
| `--fail-on-warnings`      | Values beyond a warning threshold fail too, not only those beyond an error threshold             | off                |
| `-h`, `--help`            | Prints the usage and exits with 0                                                                 |                    |

An option takes its value as the next argument (unless that one starts with `--`) or after `=`
(`--scope=module:app`). Relative paths of outputs,
baselines and profile files are resolved against the current directory of the process, as an export to a bare file
name is (MTR-37); the directory of a scope is relative to the project.

The CSV is written with the default options (comma, no byte order mark, a line of metric ids). Every output is written
before the exit code is decided, so a failing build still has its reports; each one is written through a temporary file
(`Exporter`, `SnapshotFile`), and its parent directories are created.

## Exit codes

| Code | Meaning                                                                                                        |
|------|----------------------------------------------------------------------------------------------------------------|
| 0    | Done: no value fails                                                                                           |
| 1    | Without `--baseline`: some value is beyond an error threshold of the profile (with `--fail-on-warnings`, beyond a warning threshold too) |
| 2    | With `--baseline`: some value is beyond a threshold it was not beyond in the baseline: an error threshold, or with `--fail-on-warnings` a warning one |
| 3    | Usage or execution error: a wrong argument, a project, profile, module, directory or baseline that cannot be found or read, a project that does not open, a profile without enabled metrics, a run that fails or gives no values, an output that cannot be written |

**Decision: a baseline replaces the absolute check.** A baseline exists to adopt the gate on code that already goes
beyond the thresholds; if code 1 still fired for those values, the baseline would be useless. With a baseline, a value
that was already beyond a threshold in it does not fail, however much it grows; one that is beyond a higher threshold
than in the baseline (none → error, warning → error, and none → warning with `--fail-on-warnings`) fails with 2. This
is what detekt and Qodana do with their baselines.

- The thresholds are those of the profile of this run, for both runs, as the Summary judges a snapshot.
- An element is matched by its level and its key (the qualified name or signature that the exports and snapshots
  use): a renamed or moved element is a new one.
- Only the metrics that have values in the baseline are compared, as the Summary does: a metric added to the profile
  since the baseline, or one that failed in it, is not checked until a new baseline has it. The command says which
  metrics were not compared.

**Failed metrics** (MTR-31) are reported as the Summary reports them (`HotSpotTexts.incompleteMetrics`: the failed
ones without values, the partial ones, and those of the baseline), on the error stream; they do not change the exit
code, because they are a problem of the plugin, which the build of the project cannot fix.

## What the command prints

On the standard output, in the language of the plugin (English or Spanish):

1. The project, scope, profile and plugin version, and how many elements and metrics were measured.
2. The global line of the Summary (elements with problems, in error).
3. The failing values, worst first (severity, then excess, as the Summary orders crossings): the element and the
   crossing text of the Summary (`v(G) 25 > error 20`), and with a baseline what it was there. At most 50, then how
   many more.
4. The files written, and the result with its exit code.

Progress, warnings and errors go to the error stream: opening the project, waiting for the import and indexing, the
progress of the calculation every 10%, the warnings of reading the baseline (`snapshot.reading.*`, as the compare
action shows them) and of a baseline of another project or scope (`snapshot.other.origin`), and the failed metrics.

## Opening the project and waiting for it

As the platform's own headless inspector (`inspect`, `InspectionApplicationBase`) does, without its internal API:

1. The directory is refreshed in the VFS (`VfsUtil.markDirtyAndRefresh`), so that the file caches of an earlier run
   of the IDE do not hide what the checkout has now. The `CommandLineInspectionProjectConfigurator`s that apply to the
   directory prepare the environment (`configureEnvironment`): Gradle and Maven turn off the automatic import on
   opening.
2. `ProjectUtil.openOrImport(path, null, true)` opens the project, or imports it when it has no `.idea` (a Gradle or
   Maven build is linked then, but not imported, since the configurators turned that off).
3. The command waits for the startup activities of the project, polling `StartupManager.postStartupActivityPassed()`
   (the future the inspector waits on is internal), and then for the activities that configure the project
   (`Observation.awaitConfiguration`), and runs the pending events of the EDT, so that the configurators get the
   project as the inspector gives it to them.
4. Each configurator pre-configures it, and those that apply configure it (`configureProject`): Maven imports the build
   and waits for the import; Gradle does so only when the link of the build was read from `.idea`, because its import
   goes through the auto-import tracker, which only tracks those; the SDK configurator resolves unknown SDKs. The
   command waits again for the activities that configure the project.
5. A build of the external system API (`ExternalSystemManager`, Gradle among them) that is linked but still has no
   imported data (`ProjectDataManager.getExternalProjectData`), as in a fresh checkout, is imported by the command
   with `ExternalSystemUtil.refreshProject`, whose callback completes a future the command waits on; a failed import
   is an execution error (exit code 3). Then it waits again for the activities that configure the project.
6. The pending events of the EDT are run, and the command waits for smart mode (`DumbService.waitForSmartMode`); the
   runner also waits for it before listing the files and in each read action.

So the command itself waits for the import and the indexing; a CI job only needs a JDK for Gradle or Maven
(`JAVA_HOME`) and time. Shared indexes and a cached system directory make it faster.

Saving the settings is turned off for the process (`ApplicationEx.setSaveAllowed(false)`, as the inspector does), so
that the run does not change the configuration of the IDE. The project is closed at the end with
`ProjectManager.closeAndDispose`, the only public way, which stores the workspace of the project
(`.idea/workspace.xml`); the inspector closes without saving through an internal method. An imported Gradle or Maven
build also leaves the `.idea` that the import creates, as `inspect` does.

## Platform API

- `ApplicationStarter`, registered as `<appStarter id="stau-metro">`, with `requiredModality = NOT_IN_EDT` (the
  platform calls `main` off the EDT) and `isHeadless = true` (without it, a headless IDE refuses to run the command).
  `ModernApplicationStarter` (the suspending one) is internal, so it is not used. `main` gets the command name as its
  first argument.
- The exit code goes through `Application.exit(force, confirmed, restart, exitCode)`, which disposes the application
  and ends the process with it.
- `CommandLineInspectionProjectConfigurator` is obsolete but public, and is still the extension point that Gradle and
  Maven implement for headless use. `Observation.awaitConfiguration` (the newer way) is a public Kotlin suspending
  function; it is called from Java through `runBlockingCancellable`, and it is in the platform in both lines (in a
  module of its own from 2026.3 on, which the core plugin loads).
- `StartupManager.postStartupActivityPassed()`, `ExternalSystemUtil.refreshProject(String, ImportSpecBuilder)`,
  `ImportSpecBuilder.withCallback(CompletableFuture)` and `ProjectDataManager.getExternalProjectData` are public and
  not internal.

The command lives in `stau.metro.cli` and depends on `run/`, `export/`, `hotspots/`, `profile/`, `thresholds/` and
`i18n/`, never on `ui/`:

- `MetricsCommand`: the starter; parses, runs, exits.
- `CommandOptions`: the parsed arguments (a record), with the parser and its `UsageException`.
- `OutputFormat`: the formats, by name and by extension, and the exporter or snapshot writer of each.
- `ProfileArgument`: resolves `--profile` against the `MetricsProfileRepository` (in the EDT, where profiles live); a
  profile file is read with the new `MetricsProfileRepository.readProfile(File)`, which completes it with the
  metrics it lacks, disabled, without storing it.
- `HeadlessProject`: opens, configures, waits for and closes the project.
- `QualityGate`: judges a run, alone or against a baseline, and gives the failing values and the exit code. Pure: no
  project, so it is tested with runs built by hand.
- `HeadlessRun`: the whole command over given output and error streams, returning the exit code, which the tests call.
- `ConsoleProgress`: a progress indicator that prints every 10%.

The run is `MetricsRunner.calculateMetrics` under `ProgressManager.runProcess`, in the thread of the command, with the
metrics read from the profile in the EDT, as `execute` does; the origin is set as Calculate Metrics sets it.

## Tests

- `CommandOptionsTest`: every option, both value forms, defaults, repeated outputs, formats by extension and by
  `--format`, and each usage error.
- `QualityGateTest`: errors only, warnings with the flag, no thresholds; with a baseline: an old crossing passes, a new
  one fails, warning → error fails, an improvement passes, a metric the baseline does not have is not compared, a
  new element fails; the order of the failing values.
- `ProfileArgumentTest`: id, English and Spanish name, user profile, file, a file that is not a profile, unknown name.
- `OutputFormatTest`: the names and the extensions of the formats.
- `MetricsCommandTest` (integration): copies the small project `src/test/resources/cli/sample` (two modules, `core`
  and `app`, as an IntelliJ project, and a profile file with low thresholds of cyclomatic complexity) to a temporary
  directory and runs the command on it as the starter does, on a pooled thread: every format written with only
  warnings (0), `--fail-on-warnings` (1), a new complex method (1), `--baseline` over the same code (0) and after adding
  the complex method (2), module and directory scopes, an included profile, an output that cannot be written, and the
  usage and execution errors (3).
- `ArchitectureTest`: `stau.metro.cli` uses no class of `ui/`, `action/` or Swing; the existing check that the classes
  named by `plugin.xml` load covers the starter.
- By hand: `JAVA_TOOL_OPTIONS=-Djava.awt.headless=true ./gradlew runIde --args="stau-metro <dir> ..."` starts the
  sandbox IDE headless with the command, as `idea.sh` does, and Gradle reports its exit code. Checked this way on the
  sample above (exit codes 0 and 1), on a fresh Gradle build without `.idea` (the command imports it, then measures the
  `<name>.main` module), on the same build once it has `.idea` (the Gradle configurator imports it), and on a fresh
  Maven build (the Maven configurator imports it). The Gradle and Maven builds need a network, so they are not
  automated tests.

## Documentation

- README: a section *Use in CI* with the command, the options, the exit codes, how the command waits for the import
  and indexing, and a GitHub Actions job (download IntelliJ IDEA, unpack the plugin into a plugins directory set with
  `IDEA_PROPERTIES`, run, upload the reports).
- CHANGELOG, Unreleased: the command.
