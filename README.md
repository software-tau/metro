# Stau Metro

[![CI](https://github.com/software-tau/metro/actions/workflows/ci.yml/badge.svg)](https://github.com/software-tau/metro/actions/workflows/ci.yml)

Stau Metro is a plugin for IntelliJ IDEA and Android Studio that computes code complexity metrics and statistics
for Java and Kotlin projects. Choose **Code | Calculate Metrics...** (also in the context menu of the Project view and in
the Stau Metro tool window) to measure the whole project or a chosen scope.

The user help, in English and Spanish, is at [metro.stau.me](https://metro.stau.me/en/). Bugs and requests go to the
[issues](https://github.com/software-tau/metro/issues) of this repository.

- Hundreds of metrics for methods, classes, interfaces, packages, modules and the project: size, complexity,
  coupling, cohesion, inheritance, documentation and more. Kotlin is measured by every metric that
  applies to it, for methods, classes, interfaces, packages, modules and the project.
  By default only Kotlin for the JVM is measured: a `.kts` script or a file of another platform adds nothing to the
  results, although the lines and the file counts of the other platforms still count. The row of a Kotlin declaration
  is named as it is written in Kotlin, for example `p.KKt.f()` for `fun f()` in `p/K.kt` and `p.C.m(Int)` for a member,
  `p.KKt.String.ext(Int)` for `fun String.ext(n: Int)`, `p.C.constructor(String)` for a secondary constructor,
  `p.C.twice.get()` for the accessor of `val twice`, `p.C.<init>(Int)` for the initialization of `class C(val x: Int)`
  (its primary constructor, `init` blocks and property initializers and delegates) and `p.C$1.run()` for a member of
  the first object expression of that initialization. The top-level functions and properties of `p/K.kt` also have a
  class row, `p.KKt` (or the name given by `@file:JvmName`), with their complexity, response, operations, lines and
  coupling. **Settings | Tools | Stau Metro** can also measure the Kotlin scripts (`.kts`, and apart the Gradle ones,
  `.gradle.kts`) and the Kotlin of the other platforms of a multiplatform project (`commonMain`, `jsMain`,
  `iosMain`...). A script is measured as the class that Java sees for it, `p.Tool` for `p/tool.kts` and
  `Build_gradle` for `build.gradle.kts`, and a declaration of several source sets, such as an `expect` class and its
  `actual` ones, has a row for each, named with its source set (`p.Platform [shared.commonMain]`). Java sees no classes
  for those files, so the metrics computed on those classes (coupling, inheritance, calls, tests...) have no value for
  them, as their help says. **Share the measurement options with the project**, on the page **Stau Metro | Project**
  under it, keeps these options and **Measure generated code** in `.idea/stau-metro-run.xml` instead of the IDE, so
  that everyone who opens the project and the CI command measure the same files (see [Use in CI](#use-in-ci)).
- The detection strategies of Lanza and Marinescu (_Object-Oriented Metrics in Practice_) in the **Design smells**
  profile: the metrics of God Class, Feature Envy, Brain Method and intensive and dispersed coupling (ATFD, WMC, TCC,
  LAA, FDP, NOAV, CINT and CDISP among them), with the rules that combine their thresholds in its help. The Summary
  names these smells in its **Smells** column, with the values that show each one in the tooltip, and so do the JSON and
  HTML exports and the Markdown summary of the CI command. A smell does not make a hot spot of an element that is within
  its thresholds, nor makes the CI command fail.
- Design and robustness smells for Java and Kotlin: manual type dispatch outside sealed hierarchies, mutable fields
  and mutable static fields, and the `catch` blocks that swallow an exception or lose its cause, the last ones in the
  **Exception handling** profile.
- Metrics of Kotlin idioms, in the **Kotlin idioms** profile while the Kotlin plugin is enabled: `!!`, `?.` and `?:`
  per method and class, the density of `!!`, nested scope functions, lambdas and their nesting, `suspend` functions
  and extension functions, the risky uses of coroutines: `GlobalScope`, `runBlocking` in production code and
  `async` without `await`, nested implicit `it`, public mutable state and the `when` expressions over each sealed or
  enum type.
- **Only files changed since** in the scope dialog limits the scope to the files changed since a branch or a commit
  (the main branch by default), plus the changes not yet committed, to review what you are changing before opening a
  pull request. It appears when the project uses Git and the Git plugin is enabled. The package, module and project
  metrics of such a run cover only those files, which the name of the results tab and a notice above the results say.
  **Code | Repeat Last Calculation** (the chord Ctrl+Alt+Shift+9 and then `L`, also in the toolbar of the results)
  calculates again with the last scope and profile, without the dialog.
- A Summary tab with the hot spots: the elements that go beyond a threshold, worst first.
- What to fix first: in a project that uses Git, the Summary also shows how many commits changed the file of each hot
  spot in the last 12 months, and a **Priority**, the excess multiplied by the commits. Click its header to see first
  what is complex and changes often. The commits are those of the whole file, not of the class or method, without the
  merges and following its renames; packages, modules and the project have none. They are counted after the results are
  shown, and never download anything: a shallow clone has no counts, and a notice says why. The months, and whether to
  count at all, are in **Settings | Tools | Stau Metro**. The JSON and HTML exports include them; the CI command does
  not count commits.
- Hot spots in the Project view, if switched on in **Settings | Tools | Stau Metro**: after the name of each file,
  folder, package and module, how many hot spots the last run found in it, without the accepted ones. Only the last
  run counts, whatever its scope: a run on a single file replaces the marks.
- Accepted hot spots and a baseline, so that on an existing project the Summary shows only what is new: **Accept...**
  in the context menu of a hot spot of the Summary or of a cell of a table accepts its values as they are, with an
  optional reason, and **Create Baseline from This Run** in the toolbar of the results accepts every value beyond a
  threshold of the run, unless it measured only the changed files. The Summary and **Show Only Rows That Exceed a Threshold** hide what is accepted (**Show
  Accepted Hot Spots** shows it again, marked), until a value gets worse than accepted: then it is a hot spot again.
  **Remove Acceptance** undoes it. The acceptances are kept in `.idea/stau-metro-baseline.xml`, sorted and readable, to
  be shared through version control; the headless command respects them, and writes them with `--update-baseline`
  (see [Use in CI](#use-in-ci)). An acceptance names the element by the key of its row, so a renamed or moved element,
  or one whose signature changes, no longer matches it and shows up again. The key is that of a run of the whole
  project, with the module of the element if another one has an element of the same name, also when a value is accepted
  from a run of a module, a directory or the changed files. A new baseline replaces the acceptances of
  the elements its run measured, accepting their values again and removing those now within the thresholds, and keeps
  the others: the entry of an element that no longer exists stays in the file, and so do those of a metric without
  thresholds in the profile of the run, which a baseline skips: turning the thresholds of a metric off does not clean
  its acceptances, and they hide its values again if the thresholds come back. **Remove Acceptances of Missing
  Elements**, in the toolbar of the results of a run of the whole project, removes the entries of the elements that the
  run no longer finds (renamed, moved or deleted), for the metrics it calculated (never one accepted after the run
  began, which may be of an element created since), after listing the first of them and how many; the balloon that
  follows has an **Undo** link. It is disabled, and its description says why, for a run of changed files, a module, a
  directory or any other part of the project, which does not measure elements that still exist, and for a run that had
  unloaded modules, Kotlin files it could not measure (the Kotlin plugin disabled) or a `.idea/stau-metro-run.xml` this
  version did not read exactly; it keeps the entries of a level where a metric failed or is partial. An element that the
  measurement settings of the run leave out (generated code, scripts) counts as missing: when the project does not share
  its settings, the question says that those of the IDE decided.
- Metrics in the editor, without a run: hints above each method and class with its cyclomatic and cognitive
  complexity or its weighted method complexity, and the inspection *Stau Metro: threshold exceeded*, which reports the
  values beyond the thresholds of a profile in the editor and in **Code | Inspect Code**. The hints are set up under
  *Stau Metro metrics* in **Settings | Editor | Inlay Hints | Other**, for Java and for Kotlin: uncheck it to remove
  them, or switch on the nested block depth and the source lines of methods, classes and interfaces, or show only
  the values beyond a threshold. The hints always take their thresholds from the last used profile; the inspection
  does by default, and can check any other profile from its options in **Settings | Editor | Inspections**. What is
  accepted in `.idea/stau-metro-baseline.xml` is not reported, nor shown among the values beyond a threshold, until it
  gets worse (the option **Report accepted values** of the inspection reports it, marked), and the quick fix **Accept
  ...** of a problem accepts its value without a run, as **Accept...** does in the results; in those of **Inspect
  Code**, all the problems selected at once. An element is matched by its name and its own module and source root, so
  one accepted before another module had an element with the same name is accepted in both here, while a run of the
  whole project reports them again. Both
  give only the metrics that an element's own code gives; the ones that need the rest of the project (callers,
  inheritors, coupling, dependencies) stay with Calculate Metrics. The help page
  [Metrics in the editor](https://metro.stau.me/en/guide/editor) describes every option.
- A filter by name on every results table, and columns you can hide or show, with a Reset Layout to go back to the
  default table.
- Reference thresholds from a metrics catalog, which you can inherit, customize or switch off per metric in your own
  profiles. Several prebuilt profiles are included.
- Charts: distribution, cumulative distribution, concentration, changes since a snapshot, and a map of
  the code sized by its lines and coloured by the metric (IntelliJ IDEA only).
- A history of the runs of each project, kept in the system directory of the IDE and not in the project (20 runs by
  default, set in **Settings | Tools | Stau Metro**): **Compare with Previous Run** compares the results with the
  latest earlier run of the same scope and profile, and **Evolution...** in the menu of a metric column charts its
  total, its mean or the value of the selected row over those runs (IntelliJ IDEA only). A scope measured with
  **Include test sources** unchecked is another scope, whose name says "without test sources". In a comparison,
  **Show Only Changed Rows** hides the rows that did not change, and **Sort by Change** and **Sort by Relative Change**
  in the menu of a metric column put first the rows that got worse the most.
- Export of the results to CSV, XML, JSON and a self-contained HTML report, all of them of everything, of only the
  rows the tables show (with the filter on, only those that exceed a threshold) or of only the Summary. The JSON is
  meant for scripts: stable metric identifiers, plain numbers, the thresholds applied and the severity of each value,
  and nothing that depends on the language of the IDE. Its layout is described in
  [docs/json-export.md](docs/json-export.md).
- **Copy as Markdown** in the context menu of the rows of a results table and of the Summary, to paste the selected
  rows as a table in a pull request, an issue or any other Markdown document, with the values beyond a threshold
  marked with ⚠️ or ⛔.
- Export of the hot spots as issues for other tools: SARIF 2.1.0, for GitHub code scanning and the SARIF viewers, the
  generic format of external issues of SonarQube, and the report of GitLab Code Quality. Each metric beyond a threshold
  is an issue with the stable id of the metric as its rule, its level, a message with the value and the threshold, and
  the file (relative to the project, or to the repository for GitLab) and the lines of its element; see
  [docs/issues-export.md](docs/issues-export.md).
- A headless command for continuous integration, `idea.sh stau-metro`, that writes the results to files and fails the
  build when values go beyond the thresholds of a profile or get worse than a baseline snapshot (see
  [Use in CI](#use-in-ci)).
- Keyboard shortcuts, the chord Ctrl+Alt+Shift+9 (Command+Option+Shift+9 on macOS) and then `C` to calculate, `R` to
  recalculate, `D` to recalculate and compare, `S` to compare with a snapshot, `P` to compare with the previous run, `E`
  to export, `L` to repeat the last calculation, and `N` and `Shift+N` to open the next and the previous hot spot of the
  Summary; they can be changed in **Settings | Keymap**, and every action is also found with Find Action.
- Help texts for every metric, in English and Spanish.

## Installation

From [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/36548-stau-metro): in **Settings | Plugins**,
search for Stau Metro in the **Marketplace** tab and click **Install**.

From disk:

1. Download the plugin ZIP from <https://metro.stau.me/en/start/installation>.
2. In IntelliJ IDEA open **Settings | Plugins**, click the gear icon and choose **Install Plugin from Disk...**.
3. Select the ZIP and restart the IDE.

The same ZIP serves IntelliJ IDEA 2026.2.1 and later.

## Requirements

- IntelliJ IDEA 2026.2.1 or later, or another IDE with Java support of build 262.9437 or later, such as Android
  Studio: the Kotlin plugin of 2026.2 and 2026.2.0.1 lacks part of the API that the Kotlin metrics use. The charts
  need the charts module of IntelliJ IDEA (the Charts plugin from 2026.3 on): without it everything else works and
  the column menu of the results has no Charts... item.
- JDK 25 to build. Gradle downloads it through the foojay resolver when no local JDK matches.

## Use in CI

The plugin adds a command, `stau-metro`, that the launcher of the IDE runs instead of the IDE: it opens a project,
calculates the metrics of a profile over it, writes them to files and ends with an exit code, so that a build can fail
when the code goes beyond the thresholds.

```sh
idea.sh stau-metro <project> [options]                                   # Linux
idea64.exe stau-metro <project> [options]                                # Windows
"/Applications/IntelliJ IDEA.app/Contents/MacOS/idea" stau-metro <project> [options]   # macOS
```

It needs:

- IntelliJ IDEA 2026.2.1 or later with the plugin installed, in its plugins directory.
- The JVM option `-Djava.awt.headless=true`. The IDE starts headless by itself only for its own commands (`inspect`,
  `format`...); without the option it starts with a user interface, which a CI agent without a display cannot show.
  Set it with `JAVA_TOOL_OPTIONS=-Djava.awt.headless=true`, or add the line to the `.vmoptions` file of the IDE.
- No IDE running with the same configuration directory. A CI agent has its own; on your machine close the IDE, or
  point `IDEA_PROPERTIES` at an `idea.properties` file with other `idea.config.path`, `idea.system.path`,
  `idea.plugins.path` and `idea.log.path` directories (the example below does this).

| Option                  | Meaning                                                                                                  | Default              |
|-------------------------|----------------------------------------------------------------------------------------------------------|----------------------|
| `<project>`             | The project directory: an IntelliJ IDEA project, a Gradle build or a Maven project                      | required             |
| `--profile <profile>`   | An included profile by id (`quick-health-check`, `complexity`, `lines-of-code`...) or by name, a project profile of `.idea/stau-metro-profiles.xml` or an IDE profile by name, or a profile file (`.xml`, or any path with a separator) | `quick-health-check` |
| `--scope <scope>`       | `project`, `module:<name>` or `directory:<path>`, the path relative to the project directory            | `project`            |
| `--changed-since <ref>` | Only the files changed since a branch, tag or commit (`origin/main`), and those not committed, within the scope; see [Only the files a pull request changes](#only-the-files-a-pull-request-changes) | the whole scope |
| `--output <file>`       | A file to write, repeatable; the extension gives the format: `.csv`, `.xml`, `.json` (the [JSON export](docs/json-export.md) of the IDE, with the tables and the Summary), `.html` (or `.htm`), `.sarif` (the hot spots for GitHub code scanning), `.sonar.json` (the hot spots as SonarQube external issues), `.codequality.json` (the hot spots for [GitLab Code Quality](#hot-spots-in-gitlab-code-quality)), `.met` (a snapshot), `.md` (or `.markdown`: a [summary in Markdown](#a-summary-for-the-job-and-the-pull-request)) | none          |
| `--format <format>`     | `csv`, `xml`, `json`, `html`, `sarif`, `sonar`, `codequality`, `snapshot` or `markdown`, for a single `--output` whose extension is another one | from the extension   |
| `--baseline <file.met>` | A snapshot to compare with: only the values that got worse than in it fail                              | none                 |
| `--fail-on-warnings`    | Values beyond a warning threshold fail too, not only those beyond an error threshold                    | off                  |
| `--fail-on-incomplete`  | A metric that failed or is partial in the run fails it too, with exit code 4                            | off                  |
| `--update-baseline`     | Accepts every value of the run beyond a threshold in `.idea/stau-metro-baseline.xml`, as **Create Baseline from This Run** does in the IDE, instead of judging the values; not with `--baseline` or `--changed-since`; see [Writing the accepted hot spots](#writing-the-accepted-hot-spots) | off |
| `--prune-baseline`      | With `--update-baseline`, also removes the acceptances of the elements that the run of the whole project no longer finds, as **Remove Acceptances of Missing Elements** does in the IDE, when the project shares its measurement settings; not with a `--scope` other than `project`, nor with `--changed-since`; see [Writing the accepted hot spots](#writing-the-accepted-hot-spots) | off |
| `--link-base <url>`     | Where the files of the [summary in Markdown](#a-summary-for-the-job-and-the-pull-request) link to: the address up to the commit (`https://github.com/org/repo/blob/<sha>`), or `none` for plain text; no `?` or `#` | from `GITHUB_SERVER_URL`, `GITHUB_REPOSITORY` and `GITHUB_SHA` when all three are set, else none |
| `--timeout <minutes>`   | How long to wait at most for the project to open, import and index; then exit code 3                    | `30`                 |
| `-h`, `--help`          | Prints the usage                                                                                         |                      |

An option takes its value as the next argument or after `=` (`--scope=module:app`). Relative paths of outputs, baselines
and profile files are resolved against the current directory; when in doubt, give absolute ones.

A Gradle build is imported with a module for each source set, so the code of its project `app` is not in the module of
that project, `shop.app`, but in `shop.app.main` and `shop.app.test`: give `--scope module:shop.app.main`, or
`--scope directory:app` for both.

`--profile` looks first for a profile file, then for an included profile by id, a project profile, an IDE profile and
an included profile by name. A project profile goes before an IDE profile of the same name: it is the one the team and
the CI share, so the command measures the same on every machine. To share a profile with the CI, make it a project
profile and commit `.idea/stau-metro-profiles.xml`, or keep it as a file. A profile file has the form of the profiles
that the IDE stores in `<config>/stau-metro-profiles`: export one you made (**Export...** in **Metrics Profiles...**, a
button of the dialog of **Code | Calculate Metrics...**), or write one by hand:

```xml
<METRICS_PROFILE name="CI gate">
  <METRIC metricId="method.cc" enabled="true" warnAbove="10" errorAbove="20" />
  <METRIC metricId="class.wmc" enabled="true" />
</METRICS_PROFILE>
```

A metric without its own thresholds takes those of the catalog, as in the IDE; the metrics a file leaves out are not
calculated. A threshold is a number with a decimal point, or `off`, and `enabled` is `true` or `false`: any other value
is an error, with exit code 3, as the run would be judged without it. A metric or an attribute that this version does
not know, or a metric without `enabled`, is ignored, and the command says so on the standard error, also for a project
or an IDE profile.

| Exit code | Meaning                                                                                                    |
|-----------|------------------------------------------------------------------------------------------------------------|
| 0         | No value fails; with `--changed-since`, also when no Java or Kotlin file has changed; with `--update-baseline`, the file of the accepted hot spots was written |
| 1         | A value is beyond an error threshold (with `--fail-on-warnings`, a warning threshold too), and no value that fails was compared with a baseline: there is no `--baseline`, or it is a run of `--changed-since` and the values that fail are in files it did not measure |
| 2         | With `--baseline`: a value is beyond a threshold it was not beyond in the baseline                         |
| 3         | A usage or execution error: a wrong argument; a project, profile, module, directory or baseline that cannot be found or read; a profile without enabled metrics or with a value that cannot be read; a project not ready within `--timeout`; a run without values; with `--changed-since`, a scope without any Java or Kotlin file, changed or not; a `--changed-since` reference that Git does not have or cannot compare with, as in a shallow clone; an output that cannot be written; with `--update-baseline`, a file of the accepted hot spots that cannot be written |
| 4         | With `--fail-on-incomplete`: a metric failed or is partial in the run, and no value fails (with `--update-baseline`: the file of the accepted hot spots was not updated) |

When more than one applies, 3 goes first, then 1 or 2, then 4: a failing value says more than a metric that could not
be measured. A metric fails when it throws in a step of the whole run, and has no values then; it is partial when it
throws on some files, and its values may lack those. They are the ones the Summary of the IDE lists, and the command
prints them on the standard error with or without the option. Only the metrics of this run count, not those that
failed in the `--baseline` snapshot. Without the option they do not change the exit code; with it, a run where every
Kotlin measurement failed after an update of the IDE, say, no longer passes as if it had measured the Kotlin. A
`--changed-since` run without a Java or Kotlin file to measure still ends with 0 with the option: measuring nothing is
not a failed metric. Only a metric that failed even so, in a step that runs without files, makes it 4.

A baseline replaces the check of the thresholds alone, so that the gate can be adopted on code that already goes
beyond them: a value that was already beyond a threshold in the baseline does not fail however much it grows, and one
that goes beyond a higher threshold than it did there (from within the thresholds or from a warning to an error; to a
warning too, with `--fail-on-warnings`) fails with 2. Both runs are judged with the thresholds of the profile of this
run, elements are matched by their qualified names (a renamed or moved element is a new one), those that share one by
their module and source root too, and a metric that the baseline has no values of is not compared; the command says
which. Write the baseline with `--output baseline.met` on
the main branch, or with **Save Snapshot...** in the results of the IDE. The command measures the test sources too, so
it warns of a snapshot of another scope or project, and of one saved in the IDE with **Include test sources**
unchecked, whose test methods would all be new. An `--output` cannot be the file of `--baseline` or `--profile`, nor
that of another `--output`: it is an error, with exit code 3, before the project opens.

The command also reads the accepted hot spots of the project, `.idea/stau-metro-baseline.xml` (written by **Accept...**
and **Create Baseline from This Run** in the IDE), with or without `--baseline`: a value covered by an acceptance does
not fail and is not counted as a hot spot, and the report says how many values were accepted. A value worse than the one
accepted is judged as any other. The outputs follow the acceptances too: the SARIF log, the SonarQube issues, the GitLab
report and the Summary of the HTML report leave the accepted values out. Unlike a `--baseline` snapshot, which travels
with the CI job, the file is part of the project and is reviewed in its pull requests. The command writes it too, with
`--update-baseline`: see [Writing the accepted hot spots](#writing-the-accepted-hot-spots).

Which files are measured depends on four options of **Settings | Tools | Stau Metro**: **Measure generated code**,
**Measure Kotlin scripts (.kts)**, **Include Gradle scripts (.gradle.kts)** and **Measure Kotlin of other platforms**.
They are options of each IDE, and a CI agent starts with a clean configuration where all of them are off, so check
**Share the measurement options with the project** on the page under it, **Settings | Tools | Stau Metro | Project**,
set the four options there and commit the file it writes, `.idea/stau-metro-run.xml` (the `.ipr` file in a project
stored in one): its values then go before those of every IDE, in the IDE and in the command alike, and the options of
the IDE page stay as they were. Unchecking the box deletes the file, and the options of each IDE apply again. The file
holds all four options, sorted by name; in a file written by hand an option left out is off, not taken from the IDE.
The file is written only when the options change on that page: opening and saving the project leaves a file written by
hand as it is. A file this version does not read exactly, written by a newer version or with options, values or
attributes it does not know, or an option twice, is used as far as it can be read and never rewritten or deleted: the
page shows it without letting it be changed, the log says why, and the command warns of it on the standard error. When
the file changes on disk, after a pull say, the IDE reads it again and, if the options that apply change, highlights
the open files with them. Before it calculates, the command prints on the standard error where the options came from
and their values:

```text
Measurement settings that the project shares: generated code off, Kotlin scripts on, Gradle scripts off, Kotlin of other platforms off
```

The command prints the scope, the profile, the global line of the Summary, the failing values worst first (at most 50)
and the files written to the standard output; the progress, the warnings of the baseline and the metrics that failed
or are partial (as the Summary shows them; they change the exit code only with `--fail-on-incomplete`) go to the
standard error. Every output is written before the exit code is decided, so a failing build still has its reports.

**Waiting for the import and the indexing.** The command opens the project as the platform's own `inspect` command
does: it opens the directory (importing it when it has no `.idea`), waits for the startup activities of the project,
lets the Gradle and Maven support of the IDE import the build and waits for every activity that configures the project
to end. A Gradle build that is still not imported then, as in a fresh checkout without `.idea`, is imported by the
command, which prints `Importing the Gradle build ...` and waits for it; a failed import ends the run with exit code 3.
Last, the command waits for the indexing to end before it measures anything. It waits at most 30 minutes for all of
that, or what `--timeout <minutes>` says: past the limit it prints what it was still waiting for and ends with exit code
3, so a start that hangs does not hold the job until the CI service stops it. Give `--timeout` a value lower than the
time limit of the job itself, which also counts installing the JDK and the IDE. Nothing has to be scripted around it; a
Gradle or Maven build needs a JDK to import with (`JAVA_HOME`) and the network access the
build needs for its dependencies. Keeping the `idea.system.path` directory between runs (in a cache) saves most of the
indexing time. Closing the project stores its workspace (`.idea/workspace.xml`), and an imported build leaves the
`.idea` directory that the import creates, as `inspect` does.

A GitHub Actions job that measures the repository on every push and pull request, and keeps the reports:

```yaml
name: Code metrics

on: [push, pull_request]

jobs:
  metrics:
    runs-on: ubuntu-latest
    # Above the 30 minutes of --timeout, as the job also installs the JDK and the IDE
    timeout-minutes: 60
    env:
      IDEA_VERSION: "2026.2.6"
      # The plugin ZIP from JetBrains Marketplace, signed by it, the same for 2026.2 and later
      STAU_METRO_ZIP: https://plugins.jetbrains.com/plugin/download?pluginId=stau.metro&version=0.1.6
    steps:
      - uses: actions/checkout@v7

      # The JDK that the Gradle or Maven import uses
      - uses: actions/setup-java@v6
        with:
          distribution: temurin
          java-version: 21

      - name: Install IntelliJ IDEA and Stau Metro
        run: |
          curl -fsSL -o "$RUNNER_TEMP/idea.tar.gz" "https://download.jetbrains.com/idea/idea-${IDEA_VERSION}.tar.gz"
          mkdir -p "$RUNNER_TEMP/idea" "$RUNNER_TEMP/ide/plugins"
          tar -xzf "$RUNNER_TEMP/idea.tar.gz" -C "$RUNNER_TEMP/idea" --strip-components=1
          curl -fsSL -o "$RUNNER_TEMP/stau-metro.zip" "$STAU_METRO_ZIP"
          unzip -q "$RUNNER_TEMP/stau-metro.zip" -d "$RUNNER_TEMP/ide/plugins"
          {
            echo "idea.config.path=$RUNNER_TEMP/ide/config"
            echo "idea.system.path=$RUNNER_TEMP/ide/system"
            echo "idea.plugins.path=$RUNNER_TEMP/ide/plugins"
            echo "idea.log.path=$RUNNER_TEMP/ide/log"
          } > "$RUNNER_TEMP/idea.properties"

      - name: Calculate the metrics
        env:
          IDEA_PROPERTIES: ${{ runner.temp }}/idea.properties
          JAVA_TOOL_OPTIONS: -Djava.awt.headless=true
        run: |
          "$RUNNER_TEMP/idea/bin/idea.sh" stau-metro "$GITHUB_WORKSPACE" \
            --profile "$GITHUB_WORKSPACE/config/metrics-profile.xml" \
            --baseline "$GITHUB_WORKSPACE/config/metrics-baseline.met" \
            --output "$GITHUB_WORKSPACE/build/metrics/metrics.html" \
            --output "$GITHUB_WORKSPACE/build/metrics/metrics.csv" \
            --output "$GITHUB_WORKSPACE/build/metrics/metrics.met"

      - name: Keep the reports
        if: always()
        uses: actions/upload-artifact@v7
        with:
          name: metrics
          path: build/metrics/
```

Set the version you use at the end of `STAU_METRO_ZIP` (the same ZIP is at <https://metro.stau.me/download/> and in
the GitHub releases; see [Installation](#installation)), and the profile and baseline paths to yours; without `--profile` the command uses `quick-health-check`, and without
`--baseline` it fails on every value beyond an error threshold. To try the command from this repository, start the
sandbox IDE with it: `JAVA_TOOL_OPTIONS=-Djava.awt.headless=true ./gradlew runIde --args="stau-metro <project> ..."`
(Gradle then reports a non-zero exit code as a failed task).

### Writing the accepted hot spots

`--update-baseline` writes `.idea/stau-metro-baseline.xml` from the run of the command, with the profile, scope and
measurement settings the CI uses, which is what adopting the gate on a large existing project, or changing the
thresholds of its profile, calls for:

```sh
idea.sh stau-metro <project> --profile "CI gate" --update-baseline
```

It does what **Create Baseline from This Run** does in the IDE, and leaves the same file for the same run: every value
beyond a threshold of the profile is accepted at its value, keeping the reason of an acceptance it had; the acceptances
of the elements the run measured that are now within the thresholds are removed; and those of the elements and metrics
the run did not measure stay, an element that no longer exists among them (see `--prune-baseline` below). So do the
acceptances of a metric that has no thresholds in the profile: a baseline does not look at it, so turning its thresholds
off and running `--update-baseline` does not clean them, and they hide its values again if the thresholds come back;
delete them by hand. The thresholds are not judged then, since every value beyond them was just accepted: the command
ends with 0 once the file is written, and with 3 if it cannot be, which it checks before opening the project (the file
and `.idea` must be writable; in a project stored in an `.ipr` file, that file). If the file cannot be written after
all, the project keeps the acceptances it had, also when it is closed. A file written by a newer version, in a format
this one does not know, is never changed, here or in the IDE: the command ends with 3 before measuring. A 3 can also come from an `--output` that could
not be written while the file was: the standard output says which were written. It says too how many values were
accepted, how many acceptances the file holds and where it is. The outputs given with `--output` are written after the
update, so they follow the new acceptances, as an export of the IDE right after the baseline would; the summary in
Markdown says that the file was updated.

It cannot be combined with `--baseline`, which compares with a snapshot instead, nor with `--changed-since`, whose
values of packages, modules and the project cover only the changed files and would be accepted as theirs: both are
usage errors, with exit code 3. `--fail-on-warnings` changes nothing, as every value beyond a warning threshold is
accepted too. With `--fail-on-incomplete`, a run where a metric failed or is partial does not write the file and ends
with 4, and the summary in Markdown says that the file was not updated, without listing values; without the option,
the file is written from the values there are, and the acceptances of an element a partial metric has no value for
stay as they were.

The values of the packages, the modules and the project are those of the scope of the run: with
`--scope module:app`, the value of the project that the run gives covers only that module, and is accepted as the
value of the project. Run `--update-baseline` with the same scope as the CI job that checks it, and do not write the
file from runs of different scopes. The classes and their members do have the same key in every scope: that of a run of
the whole project, with their module if another one has an element of the same name.

`--prune-baseline`, with `--update-baseline`, also removes the acceptances of the elements that the run no longer finds
(renamed, moved or deleted), as **Remove Acceptances of Missing Elements** does in the IDE, in the same write of the
file: an acceptance goes when the run calculated its metric and no metric of its level measured the element. Those of a
metric the profile does not calculate stay, and so do all those of a level where a metric failed or is partial, or that
measured no element; when none goes, the file is left as it was. The standard output says how many were removed and
lists them by metric and element, up to 50. Only a run of the whole project can tell an element that is gone from one it
did not measure, so `--prune-baseline` without `--update-baseline`, or with a `--scope` other than `project`, is a usage
error, with exit code 3 (and `--changed-since` is already one with `--update-baseline`).

The command prunes only when what the run measured is what the acceptances were made with. It updates the baseline
without pruning, and says why on the standard error, when the project does not share its measurement settings in
`.idea/stau-metro-run.xml` (those of the IDE would decide whether generated code or scripts are measured), when this
version did not read that file exactly, when the project has unloaded modules, when it has Kotlin files the run could
not measure (an IDE without the Kotlin plugin), or when the run measured no Java or Kotlin file. It cannot tell a module
that the build import left out from one that was deleted, though: if the Gradle or Maven import of the CI job is
partial, the elements of the modules it misses look missing. Review the diff of `.idea/stau-metro-baseline.xml` before
committing it, as any change of what the gate lets through.

Run it on your machine (with the IDE closed, or another configuration directory) or in a job started by hand, commit
the file and review its diff in a pull request, as any change of what the gate lets through. Do not run it on every
build: a build that accepts its own values never fails.

### Only the files a pull request changes

With `--changed-since <ref>` the command measures only the files changed since a branch, tag or commit, and those
changed or created and not committed, as **Only files changed since** does in the IDE: the files that changed on the
current branch since it left `<ref>` (Git's `<ref>...HEAD`, so not what changed on `<ref>` since), without the deleted
ones and those that Git ignores. With `--scope`, only the changed files of that module or directory are measured. The
command reads the Git repository that the project directory is in, and the other repositories of the project that the
IDE knows.

As in the IDE, the values of packages, modules, file types and the project cover only the changed files, and the
metrics built on the dependencies between classes see only those files; the scope says so (`Scope: Only files changed
since origin/main`). The outputs have those values, as the IDE shows them, but they do not fail: only the values of
methods, classes and interfaces are judged against the thresholds. A change without a Java or Kotlin file to measure,
such as a pull request that only edits a `README.md`, is no failure: the command prints `No Java or Kotlin file to
measure has changed since 'origin/main'`, still writes its outputs, for the steps that upload them, and ends with exit
code 0, also with `--fail-on-incomplete` unless a metric failed even so (4). A `--scope` without any Java or Kotlin file
to measure, changed or not, is an error instead, with exit code 3, as every change would pass over it. For a module, the
message names those inside it that have some, as `shop.app.main` for the module `shop.app` of a Gradle build. When the
Gradle scripts are measured, with **Measure Kotlin scripts (.kts)** and **Include Gradle scripts (.gradle.kts)** on, the
`build.gradle.kts` of `shop.app` is a file of that module, so it is no error, and only a change of the script can fail.

With `--baseline`, write the baseline with a run of the whole scope, on the main branch: only the elements that this run
measured are compared with it. An element of the baseline that is not in a changed file is not counted as gone, and the
command does not warn that the baseline measured another scope. Do not use a snapshot written by a `--changed-since`
run as a baseline: it has only the elements of the files that changed then. If you do, the command says so, and an
element that such a baseline does not have is new only if the baseline measured its file (a method added to a class
it has); one of a file it did not measure is not compared with it but judged by the thresholds alone, as without a
baseline, so it fails with exit code 1 rather than 2, and the packages, modules, file types and project are not
judged.

Git needs `<ref>` and the history back to where the branch left it. A CI checkout of depth 1 has neither (GitHub Actions
checks out the commit of the pull request alone): the command then ends with exit code 3 and says to fetch the branch
or the whole history. In GitHub Actions, check out with `fetch-depth: 0`, which also fetches the branch the pull request
goes into as `origin/<branch>`, and pass that branch. Its name, `github.base_ref`, is set only on `pull_request`
events: on a push, measure the whole project, without `--changed-since`.

```yaml
on: pull_request

jobs:
  metrics:
    runs-on: ubuntu-latest
    timeout-minutes: 60
    steps:
      - uses: actions/checkout@v7
        with:
          # The whole history, so that Git finds where the pull request left its base branch
          fetch-depth: 0

      # ... JDK, IntelliJ IDEA and Stau Metro, as above

      - name: Calculate the metrics of the changed files
        # github.base_ref is empty on other events, if the workflow also runs on push
        if: github.event_name == 'pull_request'
        env:
          IDEA_PROPERTIES: ${{ runner.temp }}/idea.properties
          JAVA_TOOL_OPTIONS: -Djava.awt.headless=true
          BASE_REF: ${{ github.base_ref }}
        run: |
          "$RUNNER_TEMP/idea/bin/idea.sh" stau-metro "$GITHUB_WORKSPACE" \
            --profile "$GITHUB_WORKSPACE/config/metrics-profile.xml" \
            --changed-since "origin/$BASE_REF" \
            --output "$GITHUB_WORKSPACE/build/metrics/metrics.html"
```

A SARIF log of such a run has only the hot spots of the changed files. Code scanning compares the alerts of a pull
request with those of its base branch in the same category, so the alerts of the files the run did not measure would
show as fixed: upload it under a `category` of its own, not that of the runs of the whole project. The report of GitLab
Code Quality has no categories: write it from a run of the whole project.

### A summary for the job and the pull request

With `--output <file>.md` the command writes a summary in Markdown of what it reports, to read in the summary of the
job or in the pull request instead of opening the HTML report or the SARIF log. It has the project, the scope as
`--scope` gives it and the profile (an included one by its English name); the global line of the Summary; the metrics
that failed or are partial, if any, and whether the run fails on them with `--fail-on-incomplete`; and a table of the
values that fail, worst first, the same ones (at most 50) that the command prints, with the metric, the element, the file and line
of its method, class or interface (relative to the project directory, as `app/src/demo/app/Tangled.java:3`), the value
and the threshold. With `--baseline` the values of elements that the baseline did not have are listed apart from those
that went beyond a higher threshold than in it, and those of the files that a `--changed-since` baseline did not
measure apart from both; the values accepted in `.idea/stau-metro-baseline.xml` are counted, not listed. A
`--changed-since` run says that it measured only the changed files and how many; one without a Java or
Kotlin file to measure still writes the file, which then says only that. The summary is in English whatever the
language of the IDE, its numbers do not depend on the locale, and it has no date, so the same code gives the same file
(with the links, as long as they point to the same address).
An `@` or a `#` in a name is followed by an invisible word joiner, so that the comment does not mention anyone or refer
to an issue.

**Links.** A relative link does not point to the repository in the summary of a job, so the file and line of each value
are plain text unless the command knows where the commit is online. In GitHub Actions it does: with `GITHUB_SERVER_URL`,
`GITHUB_REPOSITORY` and `GITHUB_SHA` set, as they are in every job, each file and line links to
`<server>/<repository>/blob/<sha>/<path>#L<line>`, with the path from the root of the Git repository, which is not the
project directory when the project is a directory of the repository (the command looks for the nearest `.git` above the
project directory). `--link-base <url>` gives the address up to the commit instead, and `--link-base none` keeps the
plain text; without the option and without the three variables (or outside a Git working tree) the file is the same as
without links. `--link-base` must be an `http` or `https` address in visible ASCII, without `?` or `#`: the path of
the file goes after it. If it is given and the project is not in a Git working tree, the command says so and writes the
files as plain text.

Mind the commit the links point to. On a `pull_request` event `GITHUB_SHA` is the merge commit of the pull request, not
the head of its branch. You have two options:

- Keep the default. The job checks out the merge commit by default, so the lines of the links are the ones measured; but
  GitHub may delete that commit once the pull request is closed, and then the links stop working.
- Link to the head of the pull request, whose commit stays in the repository. Then check that commit out too, so that
  the lines of the links are those measured: the example below gives
  `ref: ${{ github.event.pull_request.head.sha || github.sha }}` to `actions/checkout` and the same commit to
  `--link-base`. Linking to the head while measuring the merge commit would put some links on other lines.

With `pull_request_target`, `GITHUB_SHA` is the last commit of the base branch, not the code of the pull request, and a
job that checks out another repository (`repository:` in `actions/checkout`) measures code that `GITHUB_REPOSITORY`
does not name: in both cases give `--link-base` explicitly, or `none`.

Add it to the summary of the job, which GitHub shows on the page of the run:

```yaml
      - uses: actions/checkout@v7
        with:
          # The commit the links point to, which is also the one measured
          ref: ${{ github.event.pull_request.head.sha || github.sha }}

      # ... JDK, IntelliJ IDEA and Stau Metro, as above

      - name: Calculate the metrics
        env:
          IDEA_PROPERTIES: ${{ runner.temp }}/idea.properties
          JAVA_TOOL_OPTIONS: -Djava.awt.headless=true
        run: |
          "$RUNNER_TEMP/idea/bin/idea.sh" stau-metro "$GITHUB_WORKSPACE" \
            --profile "$GITHUB_WORKSPACE/config/metrics-profile.xml" \
            --output "$GITHUB_WORKSPACE/build/metrics/summary.md" \
            --output "$GITHUB_WORKSPACE/build/metrics/metrics.html" \
            --link-base "$GITHUB_SERVER_URL/$GITHUB_REPOSITORY/blob/${{ github.event.pull_request.head.sha || github.sha }}"

      - name: Add the metrics to the summary of the job
        # also when the command fails the build, if it got to write the file
        if: always() && hashFiles('build/metrics/summary.md') != ''
        run: cat build/metrics/summary.md >> "$GITHUB_STEP_SUMMARY"
```

Or post it as a comment on the pull request with the GitHub CLI, which the runners have. The job then needs the
permission to write pull requests. GitHub gives the workflows of pull requests from forks a token that can only read,
so the step below runs only for pull requests from branches of the same repository; for the others the summary of the
job is the place:

```yaml
on: pull_request

jobs:
  metrics:
    runs-on: ubuntu-latest
    permissions:
      contents: read
      pull-requests: write
    steps:
      # ... checkout, JDK, IntelliJ IDEA and Stau Metro, and the command with --output build/metrics/summary.md

      - name: Comment on the pull request
        # not for pull requests from forks, whose token cannot comment
        if: >-
          always() && github.event.pull_request.head.repo.full_name == github.repository
          && hashFiles('build/metrics/summary.md') != ''
        env:
          GH_TOKEN: ${{ github.token }}
          PR_NUMBER: ${{ github.event.pull_request.number }}
        run: gh pr comment "$PR_NUMBER" --body-file build/metrics/summary.md
```

Each run adds a comment. `gh pr comment --edit-last --create-if-none` (in recent versions of the GitHub CLI) edits
instead the last comment of the same account on the pull request, or adds one if there is none; the account is that of
the token, `github-actions[bot]`, so its last comment may be that of another workflow.

With `--output <file>.json` the command writes the [JSON export](docs/json-export.md) of **Export Results...** with
**Everything**: the tables of every level and the Summary, for scripts. A file whose name ends in `.sonar.json` is the
SonarQube issues, and one in `.codequality.json` the GitLab report, not this export.

### Hot spots in GitHub code scanning

With `--output <file>.sarif` the command writes the hot spots as a SARIF log, which GitHub shows as code scanning alerts
and as annotations of the pull requests. Each metric beyond a threshold is an alert, an error or a warning, at the lines
of its method, class or interface; the rule is the metric (`method.cc`), with its name and summary in English. The paths
are relative to the project directory, so measure the repository root (`$GITHUB_WORKSPACE`). The hot spots of packages,
modules and the project have no file and are left out, and so is a value accepted in `.idea/stau-metro-baseline.xml`:
GitHub closes its alert as fixed (see [docs/issues-export.md](docs/issues-export.md#accepted-hot-spots)). To upload
them, give the job above the permission to write security events, write the SARIF file and upload it:

```yaml
jobs:
  metrics:
    runs-on: ubuntu-latest
    permissions:
      contents: read
      security-events: write
    steps:
      # ... checkout, JDK, IntelliJ IDEA and Stau Metro, as above

      - name: Calculate the metrics
        env:
          IDEA_PROPERTIES: ${{ runner.temp }}/idea.properties
          JAVA_TOOL_OPTIONS: -Djava.awt.headless=true
        run: |
          "$RUNNER_TEMP/idea/bin/idea.sh" stau-metro "$GITHUB_WORKSPACE" \
            --profile "$GITHUB_WORKSPACE/config/metrics-profile.xml" \
            --output "$GITHUB_WORKSPACE/build/metrics/metrics.sarif" \
            --output "$GITHUB_WORKSPACE/build/metrics/metrics.html"

      - name: Upload the hot spots to code scanning
        if: always() && hashFiles('build/metrics/metrics.sarif') != ''
        uses: github/codeql-action/upload-sarif@v4
        with:
          sarif_file: build/metrics/metrics.sarif
          category: stau-metro
```

`always()` uploads the alerts also when the command fails the build on a threshold, and `hashFiles` skips the step when
the command ended without writing the file. For SonarQube, write `--output build/metrics/metrics.sonar.json` and pass it
to the analysis with `-Dsonar.externalIssuesReportPaths=build/metrics/metrics.sonar.json`. Both formats are described
in [docs/issues-export.md](docs/issues-export.md).

### Hot spots in GitLab Code Quality

With `--output <file>.codequality.json` the command writes the hot spots as a report of [GitLab Code
Quality](https://docs.gitlab.com/ci/testing/code_quality/), which shows in a merge request the issues that it adds and
those that it resolves. The issues are those of the SARIF log, `major` beyond an error threshold and `minor` beyond a
warning one, with the paths from the root of the repository, even if the project is in a subdirectory. This
`.gitlab-ci.yml` job measures the merge requests and the default branch, whose report GitLab compares them with: until
the default branch has one, a merge request shows every hot spot as new, or none if the branch has no pipeline yet. The
report needs a version of Stau Metro later than 0.1.6:

```yaml
code_metrics:
  image: eclipse-temurin:21-jdk   # The JDK that the Gradle or Maven import uses
  # Above the 30 minutes of --timeout, as the job also installs the IDE
  timeout: 60 minutes
  rules:
    - if: $CI_PIPELINE_SOURCE == "merge_request_event"
    - if: $CI_COMMIT_BRANCH == $CI_DEFAULT_BRANCH
  variables:
    IDEA_VERSION: "2026.2.6"
    # The plugin ZIP from JetBrains Marketplace: put the version you use
    STAU_METRO_ZIP: "https://plugins.jetbrains.com/plugin/download?pluginId=stau.metro&version=<version>"
    IDEA_PROPERTIES: /opt/ide/idea.properties
    JAVA_TOOL_OPTIONS: -Djava.awt.headless=true
  before_script:
    - apt-get update && apt-get install -y curl unzip
    - mkdir -p /opt/idea /opt/ide/plugins
    - curl -fsSL -o /tmp/idea.tar.gz "https://download.jetbrains.com/idea/idea-${IDEA_VERSION}.tar.gz"
    - tar -xzf /tmp/idea.tar.gz -C /opt/idea --strip-components=1
    - curl -fsSL -o /tmp/stau-metro.zip "$STAU_METRO_ZIP"
    - unzip -q /tmp/stau-metro.zip -d /opt/ide/plugins
    - |
      {
        echo "idea.config.path=/opt/ide/config"
        echo "idea.system.path=/opt/ide/system"
        echo "idea.plugins.path=/opt/ide/plugins"
        echo "idea.log.path=/opt/ide/log"
      } > "$IDEA_PROPERTIES"
  script:
    - |
      /opt/idea/bin/idea.sh stau-metro "$CI_PROJECT_DIR" \
        --profile "$CI_PROJECT_DIR/config/metrics-profile.xml" \
        --output "$CI_PROJECT_DIR/build/metrics/metrics.codequality.json" \
        --output "$CI_PROJECT_DIR/build/metrics/metrics.html"
  artifacts:
    when: always
    paths:
      - build/metrics/
    reports:
      codequality: build/metrics/metrics.codequality.json
```

GitLab reads the report also when the command fails the job on a threshold; `when: always` keeps the other files then.
The name of the file is free, but one that does not end in `.codequality.json`, such as `gl-code-quality-report.json`,
needs `--format codequality`, which allows a single `--output`, or it is the JSON export of the results. What GitLab
takes for the same issue, and what it does not show, is in
[docs/issues-export.md](docs/issues-export.md#how-gitlab-compares-the-reports).

## Building and testing

```sh
./gradlew buildPlugin                 # plugin for 2026.2.1 and later, built against 2026.2 (262)
./gradlew buildPlugin -PplatformLine=263   # the same plugin, built against 2026.3 (add test to test it there)
./gradlew test                        # unit and platform tests
./gradlew cliRefreshTest              # the CI command in three starts of an IDE: sources changed between them, --changed-since
./gradlew verifyPlugin                # Plugin Verifier on IntelliJ IDEA and Android Studio from 2026.2.1 on
./gradlew runIde                      # sandbox IDE with the plugin installed
./gradlew runIdeScreenshots           # takes the screenshots of the user help in a sandbox IDE (tools/screenshots/README.md)
```

`./gradlew verifyPlugin` checks the plugin against IntelliJ IDEA 2026.2.1, the first build it declares (`sinceBuild`
262.9437), and against the latest IntelliJ IDEA and the latest Android Studio of each platform line from 2026.2 on (it
downloads them).

The plugin declares no `until-build`, so JetBrains Marketplace offers it to every later IDE. To learn that the next
line breaks it before that happens, the workflow `Next EAP` (`.github/workflows/next-eap.yml`) runs every Monday and
on demand (`workflow_dispatch`) `./gradlew verifyPlugin -PverifyNextEap=true`, which checks the plugin against the
latest early access or release candidate build of IntelliJ IDEA only. A failed scheduled run is how a break is
announced: GitHub emails the failure to the person who last changed the schedule of the workflow, and disables the
schedule after 60 days without activity in the repository. The alternative of fixing `until-build` to the last
verified line would make Marketplace stop offering the plugin to untested IDEs, at the cost of an update of the
plugin per line; it is not used.

Continuous integration (GitHub Actions) runs `./gradlew buildPlugin test cliRefreshTest verifyPlugin
-PplatformLine=<line>` for 262 and 263 on every push to `main` and on every pull request, so a pull request shows one
check per line, and uploads the plugin ZIPs (and, if a run fails, the test and verification reports) as artifacts.
Pushing a tag `release/<version>` runs the same `buildPlugin test cliRefreshTest verifyPlugin` for both lines and, only
if both pass, attaches the ZIP built against 262, the one that serves 2026.2.1 and later, to a draft GitHub release, so
a tag on a commit whose tests or verification fail creates no draft; it neither signs the plugin nor publishes it to
JetBrains Marketplace.

The version is uploaded to JetBrains Marketplace outside CI, and Marketplace signs the ZIP it distributes. Once it
approves the version, the draft gets that signed ZIP in place of the one built by CI (it is the same file that
<https://metro.stau.me/download/> serves), its SHA-256 goes at the end of the notes, and the draft is published:

```sh
curl -fsSL -o stau-metro-<version>.zip \
  "https://plugins.jetbrains.com/plugin/download?pluginId=stau.metro&version=<version>"
shasum -a 256 stau-metro-<version>.zip
gh release upload release/<version> stau-metro-<version>.zip --clobber
gh release edit release/<version> --notes-file <notes with the SHA-256> --draft=false --latest
```

### Before a release

The tests and the Plugin Verifier do not catch everything that JetBrains Marketplace checks: a platform notice that
reaches the plugin on a background thread and touches the UI only fails in a real IDE. Before tagging a release, for
each platform line:

1. Start the sandbox IDE: `./gradlew runIde`, then `./gradlew runIde -PplatformLine=263`.
2. Open (import) a Gradle project with Java or Kotlin sources that the sandbox has not seen, and wait for the import
   and the indexing to end. The Stau Metro tool window appears.
3. Calculate the metrics, open the Summary and the charts, accept a hot spot, and edit a threshold of the profile.
4. Check the IDE error log (the red icon in the status bar, or **Help | Show Log**): it must show no exception from
   Stau Metro, in particular none that says a call was made outside the EDT.

A message bus listener or other platform callback that touches the UI moves to the EDT itself when the notice may
come from another thread, and has a test that sends the notice from a background thread (for instance
`MetricsToolWindowFactoryTest.testRootsChangedOnABackgroundThreadUpdatesTheToolWindowOnTheEdt`).

Other tasks:

- `./gradlew test -Pbenchmark=true` runs only the benchmark (`stau.metro.bench.MetricsRunBenchmark`) on the sources
  of Guava, Commons Math and Commons Collections; `-PbenchmarkJfr=<file>` also records a JFR session.
- `./gradlew test -Pbenchmark=true --tests stau.metro.bench.ReachableCountBenchmark` times the transitive
  dependency counts over a synthetic graph of 20,000 classes, against the breadth-first walk they replaced.
- `./gradlew test -Pbenchmark=true --tests stau.metro.bench.MethodCallMapMemoryBenchmark` measures the heap that the
  Number of times called counts keep for an interface method with 2,000 calls and 300 implementations.
- `./gradlew test -Pbenchmark=true --tests stau.metro.bench.RepeatedCalculationsBenchmark` times the NPath complexity
  of a switch of 20,000 groups and of a condition of 5,000 operands, and the four cohesion metrics of a class of 600
  methods, and prints their values.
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
