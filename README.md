# Stau Metro

[![CI](https://github.com/software-tau/metro/actions/workflows/ci.yml/badge.svg)](https://github.com/software-tau/metro/actions/workflows/ci.yml)

Stau Metro is a plugin for IntelliJ IDEA and Android Studio that calculates code metrics for Java and Kotlin projects.
It is for developers and teams who want to see which classes and methods need work, and to keep new code from adding
more of them.

With it you can:

- **Measure your code**: the whole project, a part of it or only the files changed since a branch. There are nearly 400
  metrics of size, complexity, coupling, cohesion, inheritance, documentation and more.
- **See what to fix first.** The Summary lists the hot spots, the elements with a value beyond a threshold, worst first.
  In a project that uses Git, it also shows which ones change most often.
- **Understand each number.** A click on a complexity value shows what adds up to it, line by line. Every metric has
  help in English and Spanish: what it counts, whether a value is bad and what to do about it.
- **Choose the metrics and their thresholds** in a profile, and share it with your team. Several built-in profiles come
  with the plugin.
- **Accept what you will not fix now**, so that you see only what is new or got worse.
- **See the metrics while you write**: the tab **Current File** follows the open file, with hints above methods and
  classes, and an inspection.
- **Get help from your AI assistant**: copy a ready prompt for a hot spot, or let the assistant read the metrics through
  the MCP server of the IDE.
- **Do not make it worse**: check what your changes do to the metrics, also before each commit, and see only the metrics
  of the new code.
- **Follow the changes**: compare two runs, chart how a metric evolves, or see the code as a map.
- **Take the results with you**: CSV, XML, JSON, HTML or Markdown, and the hot spots to GitHub code scanning, SonarQube
  or GitLab.
- **Stop new problems in continuous integration**, with a command that fails the build ([Use in CI](#use-in-ci)).

To start, [install the plugin](#installation), open the Stau Metro tool window and click **Measure Whole Project**. To
choose what to measure and with which profile, use **Code | Calculate Metrics...**, which is also in the context menu of
the Project view.

The [user help](https://metro.stau.me/en/), in English and Spanish, explains [everything the plugin
does](#where-to-read-more). Bugs and requests go to the [issues](https://github.com/software-tau/metro/issues) of this
repository.

## Installation

From [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/36548-stau-metro): in **Settings | Plugins**, search
for Stau Metro in the **Marketplace** tab and click **Install**.

From disk:

1. Download the plugin ZIP from <https://metro.stau.me/en/start/installation>.
2. In IntelliJ IDEA open **Settings | Plugins**, click the gear icon and choose **Install Plugin from Disk...**.
3. Select the ZIP and restart the IDE.

The same ZIP serves IntelliJ IDEA 2026.2.1 and later.

## Requirements

- IntelliJ IDEA 2026.2.1 or later, or another IDE with Java support of build 262.9437 or later, such as Android Studio.
  The Kotlin plugin of 2026.2 and 2026.2.0.1 lacks part of the API that the Kotlin metrics use.
- The Kotlin plugin of the IDE, to measure Kotlin code.
- The Git plugin of the IDE, to measure only the changed files, to count the commits of the hot spots and to know what
  is new since the main branch.
- The MCP Server plugin of the IDE, only for an AI assistant to read the metrics.
- The charts module of IntelliJ IDEA (the Charts plugin from 2026.3 on), for the charts. Without it everything else
  works, and the menus of the results have no **Charts...** or **Evolution...**.

## Where to read more

| Topic | Page of the user help |
|---|---|
| Your first run, step by step | [Your first analysis](https://metro.stau.me/en/start/first-analysis) |
| Measuring a part of the project or only the changed files, and repeating the last calculation | [Calculating metrics](https://metro.stau.me/en/guide/calculating-metrics) |
| The order of the hot spots, the commits and the priority of each one, and the design smells of Lanza and Marinescu | [The Summary](https://metro.stau.me/en/guide/summary) |
| The results tables: filters, columns, sorting, **Copy as Markdown** | [The results window](https://metro.stau.me/en/guide/results-window) |
| Accepting values and the project baseline | [Accepted hot spots and baseline](https://metro.stau.me/en/guide/baseline) |
| The hints and the inspection, and which metrics the editor calculates | [Metrics in the editor](https://metro.stau.me/en/guide/editor) |
| Comparing with a snapshot or with the previous run, and the history of runs | [Comparing two runs](https://metro.stau.me/en/guide/comparing) and [History](https://metro.stau.me/en/guide/history) |
| The four charts of a metric: distribution, cumulative, concentration and changes | [Charts](https://metro.stau.me/en/guide/charts) |
| Exporting the results | [Exporting](https://metro.stau.me/en/guide/exporting) and, for scripts, [docs/json-export.md](docs/json-export.md) and [docs/issues-export.md](docs/issues-export.md) |
| What each built-in profile measures, **Design smells**, **Exception handling** and **Kotlin idioms** among them | [Built-in profiles](https://metro.stau.me/en/configure/built-in-profiles) |
| Making a profile, sharing it and changing its thresholds | [Metrics profiles](https://metro.stau.me/en/configure/profiles) and [Thresholds](https://metro.stau.me/en/configure/thresholds) |
| Generated code, Kotlin scripts and other platforms, and the marks in the Project view | [Settings](https://metro.stau.me/en/configure/settings) |
| Which Java and Kotlin code is measured, and how each row is named | [What is analyzed](https://metro.stau.me/en/reference/analyzed-code) |
| Every action and its keyboard shortcut | [Actions and keyboard](https://metro.stau.me/en/reference/actions) |

## Use in CI

The plugin adds a command, `stau-metro`, that the launcher of IntelliJ IDEA runs without a user interface. It opens a
project, calculates the metrics of a profile, writes the reports you ask for and ends with an exit code. So a build can
fail when the code goes beyond the thresholds.

The quick start installs version 0.1.6. This section describes the code of this repository, and [a few things are
different in 0.1.6](#differences-in-version-016).

### Quick start

These steps go from measuring the project to a build that fails only with what is new.

**Set Up Continuous Integration...**, in the menu of the Stau Metro tool window and under the **Baseline** button of the
results, writes the job for you, with a preview, and can create the baseline. The steps below do it by hand.

**1. Measure.** Add this job to your repository, as `.github/workflows/metrics.yml`. It works as it is. On every push
and pull request it measures the whole project with the built-in profile `quick-health-check` and keeps an HTML report.
It fails when a value is beyond an error threshold.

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
        # On an ARM runner, download idea-${IDEA_VERSION}-aarch64.tar.gz instead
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
            --output "$GITHUB_WORKSPACE/build/metrics/metrics.html"

      - name: Keep the reports
        if: always()
        uses: actions/upload-artifact@v7
        with:
          name: metrics
          path: build/metrics/
```

At the end of `STAU_METRO_ZIP`, put the version of the plugin that you have in the IDE. Some values change from one
version to the next, so with another version the values you accept in step 2 could fail. The same ZIP is at
`https://metro.stau.me/download/stau-metro-<version>.zip` and in the [GitHub
releases](https://github.com/software-tau/metro/releases).

**2. Accept what the code already has.** In a project with some history the first run usually fails, because many values
are already beyond a threshold. Accept them once, on the main branch. Close the IDE and, in the project directory, run
the command for your system. Replace `<IDE directory>` with the directory of an IntelliJ IDEA that has Stau Metro
installed.

On Linux and macOS:

```sh
# Linux
JAVA_TOOL_OPTIONS=-Djava.awt.headless=true \
  "<IDE directory>/bin/idea.sh" stau-metro . --update-baseline
# macOS
JAVA_TOOL_OPTIONS=-Djava.awt.headless=true \
  "/Applications/IntelliJ IDEA.app/Contents/MacOS/idea" stau-metro . --update-baseline
```

On Windows, from PowerShell:

```powershell
$env:JAVA_TOOL_OPTIONS = "-Djava.awt.headless=true"
& "<IDE directory>\bin\idea64.exe" stau-metro . --update-baseline
```

The command writes the project baseline, `.idea/stau-metro-baseline.xml`, and ends with exit code 0. You can also create
it in the IDE. Calculate the whole project with **Include test sources** checked and the profile **Quick health check**.
Then choose **Baseline | Create Baseline from This Run** in the toolbar of the results.

If you changed what your IDE measures, such as generated code or scripts, [share those
options](#which-files-are-measured) first. A CI machine starts with all of them off.

**3. Commit the project baseline.** Review the file and commit it. If Git does not list it, see [The files of Stau Metro
in .idea](#the-files-of-stau-metro-in-idea).

The job stays as it is, because the command always reads the file. From now on the build fails only when a value is
beyond an error threshold and nobody accepted it, or it got worse than accepted.

**4. Adapt it to your project**, when you need to:

- Judge a pull request only by [the files it changes](#only-the-files-a-pull-request-changes).
- Use [your own profile](#the-profile), with your thresholds. Then repeat step 2 with the same `--profile`.
- Show the values that fail [in GitHub, GitLab or SonarQube](#reports-for-other-tools).
- [Compare with a snapshot](#where-to-keep-the-accepted-values) if your project does not commit `.idea`.

The rest of this section is reference.

### The files of Stau Metro in .idea

The team and the CI share three files. The command reads each one if it is there, without any option for it.

| File | What it has | What writes it |
|---|---|---|
| `.idea/stau-metro-baseline.xml` | The project baseline: the values that the project accepts | **Accept...** and **Create Baseline from This Run** in the IDE, or the command with `--update-baseline` |
| `.idea/stau-metro-profiles.xml` | The project profiles, with their thresholds | **Metrics Profiles...** in the IDE |
| `.idea/stau-metro-run.xml` | The [measurement options](#which-files-are-measured) of the project and the code that it excludes | **Settings \| Tools \| Stau Metro \| Project** and **Exclude from Metrics** in the IDE |

Stau Metro never writes over one that it cannot read: resolve the conflict, or get the file back from version control.

Many projects have `.idea/` in their `.gitignore`. Replace that line with these ones:

```gitignore
.idea/*
!.idea/stau-metro-baseline.xml
!.idea/stau-metro-profiles.xml
!.idea/stau-metro-run.xml
```

The asterisk is needed. With `.idea/`, Git does not look inside the directory, and the exceptions do nothing.

**Stop Ignoring It**, in the notification that the plugin shows when Git ignores one of these files, makes this change.
It writes `**/.idea/*`, which also covers the `.idea` of nested projects.

With only these files in `.idea`, the command imports the Gradle or Maven build of the project directory, as it does
without `.idea`. If the directory has both builds, [a JVM option](#what-the-command-needs) says which one.

### Where to keep the accepted values

There are two ways to let through what the code already has. You can use both at once.

| | Project baseline | Snapshot |
|---|---|---|
| What it is | `.idea/stau-metro-baseline.xml`, with the values that the project accepts | A `.met` file with the results of a run of the main branch |
| How the command takes it | It always reads the file | `--compare-with <file.met>` |
| A value that was already beyond an error threshold | Fails as soon as it gets worse than accepted | Does not fail, however much it grows |
| How it changes | Value by value, in the diff of a pull request | All at once, when you write it again |
| Choose it | If your project can commit the file. It is the stricter one | If your project does not commit `.idea`, or you only want to stop new hot spots |

If the project commits the files of `.idea`, the job needs only the name of the project profile:

```sh
idea.sh stau-metro . --profile "<name of the project profile>"
```

If it does not, keep in the repository a file with the profile and a snapshot:

```sh
# On your machine, on the main branch: write the snapshot, and commit it
JAVA_TOOL_OPTIONS=-Djava.awt.headless=true \
  idea.sh stau-metro . --profile config/metrics-profile.xml --output config/metrics.met
# In the job, which sets JAVA_TOOL_OPTIONS as in the quick start
idea.sh stau-metro . --profile config/metrics-profile.xml \
  --compare-with config/metrics.met
```

**With the project baseline:**

- An accepted value does not fail and does not count as a hot spot. The report says how many values were accepted.
- A value worse than the accepted one is judged like any other.
- The SARIF log, the SonarQube issues, the GitLab report and the Summary of the HTML report and of the JSON export leave
  the accepted values out.
- To write the file with the command, see [Updating the project baseline](#updating-the-project-baseline).

**With a snapshot:**

- A value fails, with exit code 2, if it is beyond an error threshold that it was not beyond in the snapshot. With
  `--fail-on-warnings`, so does a value beyond a warning threshold that was within its thresholds there.
- Both runs are judged with the thresholds of the profile of this run.
- Elements are matched by their qualified names, so a renamed or moved element is a new one. Those that share a name are
  matched by their module and source root too.
- A metric that the snapshot has no values of is not compared, and none of its values fails until you write the snapshot
  again. The command says which metrics they are.
- You can also write the snapshot with **Save Snapshot...** in the results of the IDE, from a run with **Include test
  sources** checked. The command measures the test sources too, so without them every test method would be new.
- The command warns if the snapshot is of another scope or project, or was saved without the test sources.

### What the command needs

```sh
# Linux
idea.sh stau-metro <project> [options]
# Windows
idea64.exe stau-metro <project> [options]
# macOS
"/Applications/IntelliJ IDEA.app/Contents/MacOS/idea" stau-metro <project> [options]
```

The examples of this section say `idea.sh`: replace it with the launcher of your system. In PowerShell,
`JAVA_TOOL_OPTIONS` goes on a line of its own, as in step 2 of the [quick start](#quick-start).

- **IntelliJ IDEA 2026.2.1 or later** with the plugin in its plugins directory.
- **The JVM option `-Djava.awt.headless=true`.** The IDE starts without a user interface by itself only for its own
  commands (`inspect`, `format`...). Without the option it opens windows, which a CI machine without a display cannot
  show. Set it with `JAVA_TOOL_OPTIONS=-Djava.awt.headless=true`, or add the line to the `.vmoptions` file of the IDE.
- **No IDE running with the same configuration directory.** A CI machine has its own. On your machine, close the IDE or
  use other directories, as the job above does. Point `IDEA_PROPERTIES` at an `idea.properties` file with other
  `idea.config.path`, `idea.system.path`, `idea.plugins.path` and `idea.log.path`.
- **For a Gradle or Maven build**, a JDK to import with (`JAVA_HOME`) and the network access that its dependencies need.
- **For a project directory with both a Gradle and a Maven build**, the JVM option that chooses one:
  `JAVA_TOOL_OPTIONS="-Djava.awt.headless=true -Dproject.open.type=Gradle"`, or `Maven`. Without it the command ends
  with exit code 3 or, if the project has an `.idea` directory, measures only one of the builds.

### Options

| Option | Meaning | Default |
|---|---|---|
| `<project>` | The project directory: an IntelliJ IDEA project, a Gradle build or a Maven project | required |
| `--profile <profile>` | [The profile](#the-profile): a built-in, project or IDE profile, or a profile file | `quick-health-check` |
| `--scope <scope>` | `project`, `module:<name>` or `directory:<path>`, with the path relative to the project directory | `project` |
| `--changed-since <ref>` | [Only the files of the scope changed](#only-the-files-a-pull-request-changes) since a branch, tag or commit, such as `origin/main`, and those with uncommitted changes | the whole scope |
| `--fail-on-warnings` | A value beyond a warning threshold fails too, not only one beyond an error threshold | off |
| `--fail-on-incomplete` | A run where a metric failed or is partial fails too, with [exit code 4](#exit-codes) | off |
| `--output <file>` | A file to write. Its extension gives [the format](#output-files). Repeatable | none |
| `--format <format>` | [The format](#output-files) of a single `--output` with another extension | from the extension |
| `--link-base <url>` | Where the files of the Markdown summary link to: [the address up to the commit](https://metro.stau.me/en/guide/github#links-to-the-code), or `none` for plain text | the commit of the job in GitHub Actions, else `none` |
| `--compare-with <file.met>` | [A snapshot to compare with](#where-to-keep-the-accepted-values). `--baseline` is its earlier name and still works | none |
| `--update-baseline` | Accepts the values beyond a threshold in [the project baseline](#updating-the-project-baseline), instead of judging them. Not with `--compare-with` or `--changed-since` | off |
| `--prune-baseline` | With `--update-baseline`, also [removes the acceptances of missing elements](#removing-the-acceptances-of-missing-elements). Only with `--scope project` | off |
| `--timeout <minutes>` | How long to wait at most for the project to open, import and index, in whole minutes | `30` |
| `-h`, `--help` | Shows the usage | |

- An option takes its value as the next argument or after `=`: `--scope=module:app`.
- The paths of outputs, snapshots and profile files are relative to the current directory. When in doubt, give absolute
  ones.
- A Gradle build is imported with a module for each source set. So the code of its project `app` is not in the module
  `shop.app`, but in `shop.app.main` and `shop.app.test`. Give `--scope module:shop.app.main`, or
  `--scope directory:app` for both.

#### Output files

| Extension | `--format` | What the file has |
|---|---|---|
| `.csv` | `csv` | The tables of every category, with commas and the line of metric identifiers |
| `.xml` | `xml` | The tables of every category |
| `.json` | `json` | [The JSON export](docs/json-export.md) of **Export Results...** with **Everything**: the tables and the Summary, for scripts |
| `.html`, `.htm` | `html` | A self-contained report with the figures, the hot spots, a map and the tables, to sort and filter in a browser |
| `.sarif` | `sarif` | The hot spots, for [GitHub code scanning](#reports-for-other-tools) |
| `.sonar.json` | `sonar` | The hot spots, as [external issues of SonarQube](#reports-for-other-tools) |
| `.codequality.json` | `codequality` | The hot spots, for [GitLab Code Quality](#reports-for-other-tools) |
| `.met` | `snapshot` | A snapshot, for `--compare-with` or to open in the IDE |
| `.md`, `.markdown` | `markdown` | A summary in Markdown of what the command reports, for [the page of a GitHub job or its pull request](#reports-for-other-tools) |

The command writes every file before it decides the exit code, so a build that fails still has its reports.

#### The profile

`--profile` looks for the profile in this order:

1. A profile file, if the value ends in `.xml` or has a path separator.
2. A built-in profile by its id: `quick-health-check`, `complexity`, `lines-of-code`...
3. A project profile by its name, from `.idea/stau-metro-profiles.xml`.
4. An IDE profile by its name.
5. A built-in profile by its name.

A project profile goes before an IDE profile of the same name. The team and the CI share it, so the command measures the
same on every machine.

To use the profile of your team, make it a project profile and commit `.idea/stau-metro-profiles.xml`. Or keep it in the
repository as a file, written with **Export...** in **Code | Metrics Profiles...** You can also write the file by hand,
with the form of the profiles that the IDE stores in `<config>/stau-metro-profiles`:

```xml
<METRICS_PROFILE name="CI gate">
  <METRIC metricId="method.cc" enabled="true" warnAbove="10" errorAbove="20" />
  <METRIC metricId="class.wmc" enabled="true" />
</METRICS_PROFILE>
```

- A metric without its own thresholds takes the reference ones, as in the IDE.
- A metric that the file does not name, or one without `enabled`, is not calculated.
- A threshold is a number with a decimal point, or `off`, and `enabled` is `true` or `false`. Any other value is an
  error, with exit code 3, because the run would be judged without it.
- A metric or an attribute that this version does not know is ignored.
- The command says on the standard error what it ignored, also in a project profile or an IDE profile.

#### Which files are measured

Four options decide it: **Measure generated code**, **Measure Kotlin scripts (.kts)**, **Include Gradle scripts
(.gradle.kts)** and **Measure Kotlin of other platforms (common, JS, Wasm, native)**. Each IDE has its own values in
**Settings | Tools | Stau Metro**. A CI machine starts with a clean configuration, where the four are off.

To measure the same files everywhere, share the options with the project:

1. Open **Settings | Tools | Stau Metro | Project** and check **Share the measurement options with the project**.
2. Set the four options there.
3. Commit the file that the IDE writes, `.idea/stau-metro-run.xml` (the `.ipr` file in a project stored in one).

From then on they override the values of each IDE, in the IDE and in the command. [The user
help](https://metro.stau.me/en/configure/settings) explains when the IDE reads and writes the file. For the command,
these points matter:

- In a file written by hand, an option left out is off. It is not taken from the IDE.
- A file that this version cannot read exactly is applied as far as it can be read, and is never rewritten. The command
  warns on the standard error. It may come from a newer version, or have options, values or attributes that this one
  does not know, or an option twice.

The project can also exclude code, with **Exclude from Metrics** in the context menu of the Project view or in the same
settings page: `src/legacy`, `**/generated`, `**/*Dto.kt`. The paths start at the project directory, a directory
excludes everything in it, and upper and lower case are different. The list is in the same file. Version 0.1.6 and earlier ignore
it and measure that code, so update the IDEs and the CI job together.

Before it calculates, the command prints on the standard error where the options come from and their values:

```text
Measurement options that the project shares: generated code off, Kotlin scripts on, Gradle scripts off, Kotlin of other platforms off
```

### Exit codes

| Exit code | Meaning |
|---|---|
| 0 | No value fails. With `--update-baseline`, the project baseline was updated |
| 1 | A value is beyond an error threshold (or a warning threshold, with `--fail-on-warnings`) |
| 2 | With `--compare-with`, a value is beyond an error threshold it was not beyond in the snapshot (or a warning threshold, with `--fail-on-warnings`) |
| 3 | A usage or execution error |
| 4 | With `--fail-on-incomplete`, a metric failed or is partial, and no value fails. With `--update-baseline`, the project baseline was not updated |

When several apply, 3 goes first, then 1 or 2, then 4: a failing value says more than a metric that could not be
measured.

**Exit code 0** also means that there was nothing to judge: with `--changed-since`, no Java or Kotlin file changed, or
no metric of the profile has thresholds.

**Exit code 1 with `--compare-with`** is possible in one case. The snapshot comes from a run with `--changed-since`, and
the values that fail are in files that it did not measure.

**Exit code 3** means one of these:

- A wrong argument, no project directory (as an unset variable leaves it), or two options that do not go together.
- An `--output` that is also the file of `--compare-with`, of `--profile` or of another `--output`, or one of the files
  that the project shares in `.idea`. The command ends before it measures anything.
- A project, profile, module, directory or snapshot that cannot be found or read.
- A profile without enabled metrics, or with a value that cannot be read.
- A file of Stau Metro in `.idea` that is there and cannot be read, as with a merge conflict that is not resolved.
- A Gradle build that cannot be imported, or a project that is not ready within `--timeout`.
- A run without values.
- A project without source roots on disk, as when its build was not imported or the checkout lacks a submodule, if the
  scope has Java or Kotlin code other than scripts. That code cannot be measured, and the scripts alone would pass.
- With `--changed-since`, a scope without any Java or Kotlin file, changed or not.
- A reference of `--changed-since` that Git does not have or cannot compare with, as in a shallow clone.
- An output that cannot be written or, with `--update-baseline`, a project baseline that cannot be written.

**Exit code 4** depends on the metrics that failed or are partial, the ones that the Summary of the IDE lists:

- A metric fails when an error stops it for the whole run, not just for some files. Then it has no values.
- A metric is partial when it cannot be calculated for some files. Its values may lack what those files give.
- The command prints them on the standard error with or without `--fail-on-incomplete`. Without the option they do not
  change the exit code.
- Only the metrics of this run count, not those that failed in the snapshot.
- Use the option to notice, for example, that all the measuring of Kotlin failed after an update of the IDE.
- A run with `--changed-since` without any Java or Kotlin file to measure ends with 0, also with the option, unless a
  metric failed anyway.

### What the command does

**It opens the project** as the `inspect` command of the IDE does, so you do not have to prepare anything:

1. It opens the directory, and imports it if it has no `.idea`.
2. It waits for the startup activities, and lets the Gradle and Maven support of the IDE import the build.
3. It imports a Gradle build that is still not imported, as in a fresh checkout or when `.idea` has only the files of
   Stau Metro, and prints `Importing the Gradle build ...`. A failed import ends the run with exit code 3.
4. It waits for the indexing to end, and measures.

A root with only the settings file (`settings.gradle` or `settings.gradle.kts`) needs the JVM option
`-Dproject.open.type=Gradle` in two cases: `.idea` already links another build, or it has a module with source roots.
Without the option, the command does not import the Gradle build.

It waits at most 30 minutes for all of that, or what `--timeout` says. After that it prints what it was waiting for and
ends with exit code 3, so a start that hangs does not hold the job. Give `--timeout` a value lower than the time limit
of the job, which also counts installing the JDK and the IDE.

To save most of the indexing time, keep the `idea.system.path` directory between runs, in a cache.

**It prints** the result on the standard output: the scope, the profile, the first line of the Summary, the values that
fail, worst first and at most 50, and the files written. The progress, the warnings and the metrics that failed or are
partial go to the standard error.

**It leaves in the project** the `.idea/workspace.xml` that the IDE stores on closing and, after importing a build, the
`.idea` directory of the import. `inspect` does the same. The import can also change or remove the `.idea/modules.xml`
that the project had. After `--update-baseline`, commit only `.idea/stau-metro-baseline.xml`.

### After an update of the plugin

Some values can change from one version of the plugin to the next, although the code has not changed. So the command and
the IDE say when what they compare with is from another version:

- **A snapshot.** The command says it on the standard error, and the IDE above the results. They also say it when the
  snapshot has another list of excluded code or other measurement options.
- **The project baseline.** The command says it when a value fails, and the Summary when it has a hot spot that is not
  accepted. The file has the version that last updated it. A file from version 0.1.6 or earlier does not have it, and
  counts as one from an earlier version.

The notice does not change the exit code. To end it, update the plugin in the IDEs and in the job at the same time.
Then, on the main branch, review the values that fail, [update the project baseline](#updating-the-project-baseline) and
write the snapshot again.

### Updating the project baseline

`--update-baseline` writes `.idea/stau-metro-baseline.xml` from the run, as **Create Baseline from This Run** does in
the IDE. Use it to start on an existing project, after you change the thresholds of its profile, or [after an update of
the plugin](#after-an-update-of-the-plugin). Give it the same `--profile` and `--scope` as the job:

```sh
JAVA_TOOL_OPTIONS=-Djava.awt.headless=true idea.sh stau-metro <project> --profile "CI gate" --update-baseline
```

Run it on your machine or in a job that you start by hand, and review the diff of the file in a pull request. Do not run
it on every build: a build that accepts its own values never fails.

What it does with each value:

- Every value beyond a threshold of the profile is accepted as it is. If it was accepted before, it keeps its reason.
- The acceptance of a value that the run measured and is now within its thresholds is removed.
- The acceptances of the elements and metrics that the run did not measure stay, also when the element no longer exists.
- The acceptances of a metric without thresholds in the profile stay too. If the thresholds come back, they hide its
  values again. To remove them, edit the file.

How it ends:

- It does not judge the values, because it has just accepted them. It ends with 0 once the file is written, and prints
  where the file is, how many values it accepted and how many acceptances the file has.
- It ends with 3 if the file cannot be written. It checks that before opening the project: the file and `.idea` must be
  writable or, in a project stored in an `.ipr` file, that file. If writing fails later, the project keeps the
  acceptances it had.
- It ends with 3, before measuring, if a newer version of the plugin wrote the file in a format that this one does not
  know. The file does not change.
- It writes the `--output` files after the update, so they follow the new acceptances. A 3 can also mean that one of
  them could not be written. The standard output says which files were written.

With other options:

- **`--compare-with`** and **`--changed-since`** are usage errors with it, with exit code 3. The first one compares with
  a snapshot instead. With the second one, the values of the packages, the modules and the project cover only the
  changed files, and would be accepted as theirs.
- **`--fail-on-warnings`** changes nothing, because the values beyond a warning threshold are accepted too.
- **`--fail-on-incomplete`** does not write the file if a metric failed or is partial, and ends with 4. Without it, the
  file is written from the values there are. The acceptances of an element that a partial metric has no value for stay
  as they were.
- **`--scope`** decides what the values of the packages, the modules and the project cover. With `--scope module:app`,
  the value of the project covers only that module. If the project already accepts that value or a worse one, what it
  accepts stays. If not, the value of the module is accepted as the value of the project. So start the file from a run
  of the whole project. The names of the classes and their members are the same in every scope.

#### Removing the acceptances of missing elements

With `--prune-baseline`, `--update-baseline` also removes the acceptances of the elements that the run no longer finds,
because they were renamed, moved or deleted. It does it in the same write of the file. **Remove Acceptances of Missing
Elements** does the same in the IDE. The standard output says how many were removed, and lists them by metric and
element, at most 50.

- An acceptance is removed when the run calculated its metric and no metric of its category measured its element.
- The acceptances of a metric that the profile does not calculate stay. So does every acceptance of a category where a
  metric failed or is partial, or that measured no element.
- `--prune-baseline` needs a run of the whole project, because an element outside the scope is not missing. Without
  `--update-baseline`, or with a `--scope` other than `project`, it is a usage error, with exit code 3.

The command updates the baseline without removing any of these acceptances, and says why on the standard error, when it
cannot tell what is missing:

- The project does not share its measurement options in `.idea/stau-metro-run.xml`, or this version did not read that
  file exactly.
- The project has unloaded modules.
- The project has Kotlin files that the run could not measure, in an IDE without the Kotlin plugin.
- The run measured no Java or Kotlin file.

Review the diff before you commit it. If the Gradle or Maven import of the job was partial, the elements of the modules
it left out look missing, and the command cannot tell them from deleted ones.

### Only the files a pull request changes

With `--changed-since <ref>`, the command measures only the files changed since a branch, tag or commit, and those
changed or created and not committed. **Only files changed since:** does the same in the IDE.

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

      # ... JDK, IntelliJ IDEA and Stau Metro, as in the quick start

      - name: Calculate the metrics of the changed files
        # github.base_ref is empty on a push, if the workflow also runs on it
        if: github.event_name == 'pull_request'
        env:
          IDEA_PROPERTIES: ${{ runner.temp }}/idea.properties
          JAVA_TOOL_OPTIONS: -Djava.awt.headless=true
          BASE_REF: ${{ github.base_ref }}
        run: |
          "$RUNNER_TEMP/idea/bin/idea.sh" stau-metro "$GITHUB_WORKSPACE" \
            --changed-since "origin/$BASE_REF" \
            --output "$GITHUB_WORKSPACE/build/metrics/metrics.html"
```

**The history.** Git needs `<ref>` and the history back to where the branch left it. By default GitHub Actions checks
out only the commit of the pull request, without either. The command then ends with exit code 3 and says to fetch the
branch or the whole history. `fetch-depth: 0` fetches the whole history, and also the branch that the pull request goes
into, as `origin/<branch>`. On a push, `github.base_ref`, the name of that branch, is empty: measure the whole project
then, without `--changed-since`.

**What is measured:**

- The files that changed on the current branch since it left `<ref>` (`<ref>...HEAD` in Git), so not what changed on
  `<ref>` since then. Deleted files and those that Git ignores are left out.
- With `--scope`, only the changed files of that module or directory.
- The changes come from the Git repository that the project directory is in, and from the other repositories of the
  project that the IDE knows.

**What fails.** Only the values of methods, classes and interfaces are judged. The values of packages, modules, file
types and the project cover only the changed files, and the metrics built on the dependencies between classes see only
those files. The reports have them, as in the IDE, and the scope says so: `Scope: Only files changed since origin/main`.

**When there is nothing to measure:**

- If no Java or Kotlin file has changed, as in a pull request that only edits a `README.md`, the command prints
  `No Java or Kotlin file to measure has changed since 'origin/main'`. It still writes its reports, for the steps that
  upload them, and ends with 0.
- A `--scope` without any Java or Kotlin file, changed or not, is an error, with exit code 3, because every change would
  pass. For a module, the message names those inside it that have some, such as `shop.app.main` for the module
  `shop.app` of a Gradle build.
- With **Measure Kotlin scripts (.kts)** and **Include Gradle scripts (.gradle.kts)** on, the `build.gradle.kts` of
  `shop.app` counts as a file of that module. The command then ends without an error, although only a change to that
  script can fail.

**With `--compare-with`:**

- Write the snapshot from a run of the whole scope, on the main branch. Only the elements that this run measured are
  compared with it. The others do not count as removed, and the command does not warn that the snapshot has another
  scope.
- Do not use the snapshot of a run with `--changed-since`, which has only the files that changed then. If you do, the
  command warns you and judges the values like this:
  - An element that the snapshot does not have is new only if the snapshot measured its file, such as a method added to
    a class it has.
  - The elements of a file that the snapshot did not measure are judged by the thresholds alone, so they fail with exit
    code 1.
  - The packages, modules, file types and project are not judged.

**With the hot spots of other tools:**

- A SARIF log of such a run has only the hot spots of the changed files. Code scanning compares the alerts of a pull
  request with the ones its base branch has in the same category, so the alerts of the files not measured would show as
  fixed. Upload it with a `category` of its own, not the same as the runs of the whole project.
- The GitLab Code Quality report has no categories. Write it from a run of the whole project.

### Reports for other tools

- **GitHub.** The [GitHub page](https://metro.stau.me/en/guide/github) of the user help has the jobs that show the
  values that fail on the page of the job, in a comment on the pull request and as code scanning alerts.
- **GitLab.** The [GitLab page](https://metro.stau.me/en/guide/gitlab) has the job for Code Quality.
- **SonarQube.** Write the hot spots with `--output build/metrics/metrics.sonar.json`, and pass the file to the analysis
  with `-Dsonar.externalIssuesReportPaths=build/metrics/metrics.sonar.json`.

[docs/issues-export.md](docs/issues-export.md) describes the three formats of issues, and [File
formats](https://metro.stau.me/en/reference/file-formats) describes the Markdown summary.

### Differences in version 0.1.6

- Write `--baseline` where this section says `--compare-with`.
- There is no report for GitLab.
- **Create Baseline from This Run** is a button of the toolbar of the results, which has no **Baseline** button.
- **Set Up Continuous Integration...** and **Exclude from Metrics** do not exist, and the command measures the code that
  the project excludes.
- **Metrics Profiles...** opens from **Calculate Metrics...**, not from the **Code** menu.
- Nothing says that a snapshot or the project baseline is from another version of the plugin.
- `--changed-since` with a scope without any Java or Kotlin file ends with 0, not with 3.
- A project without source roots can pass, if the run measures its Kotlin scripts.
- A Gradle build with only the settings file in its root directory is not imported when `.idea` has only the files of
  Stau Metro. Add an empty `build.gradle` next to the settings file and commit it too.

## Building and testing

You need JDK 25. Gradle downloads it through the foojay resolver when no local JDK matches.

```sh
./gradlew buildPlugin                 # plugin for 2026.2.1 and later, built against 2026.2 (262)
./gradlew buildPlugin -PplatformLine=263   # the same plugin, built against 2026.3 (add test to test it there)
./gradlew test                        # unit and platform tests
./gradlew cliRefreshTest              # the CI command in three starts of an IDE: sources changed between them, --changed-since
./gradlew verifyPlugin                # Plugin Verifier on IntelliJ IDEA and Android Studio from 2026.2.1 on
./gradlew verifyClasses               # the JVM verifies the classes of the plugin with those IDEs (verifyPlugin runs it)
./gradlew runIde                      # sandbox IDE with the plugin installed
./gradlew runIdeScreenshots           # takes the screenshots of the user help in a sandbox IDE (tools/screenshots/README.md)
```

`./gradlew verifyPlugin` checks the plugin against IntelliJ IDEA 2026.2.1, the first build it declares (`sinceBuild`
262.9437). It also checks it against the latest IntelliJ IDEA and the latest Android Studio of each platform line from
2026.2 on. It downloads them all.

It runs `./gradlew verifyClasses` first, which makes the JVM verify every class of the plugin with the classes of those
IDEs (`tools/class-check`). The published ZIP is compiled against 2026.2 and also runs in 2026.3, where a class of the
platform may extend another one, and then the JVM can reject a class of the plugin that uses it. The tests with
`-PplatformLine=263` do not see it, because they compile the plugin against 2026.3.

The plugin declares no `until-build`, so JetBrains Marketplace offers it to every later IDE without an update per line.
To know in advance whether the next line breaks it, the workflow `Next EAP` (`.github/workflows/next-eap.yml`) runs
`./gradlew verifyPlugin -PverifyNextEap=true` every Monday and on demand (`workflow_dispatch`). It checks the plugin
only against the latest early access or release candidate build of IntelliJ IDEA. If a scheduled run fails, GitHub
emails the person who last changed its schedule. GitHub disables the schedule after 60 days without activity in the
repository.

Continuous integration (GitHub Actions) runs `./gradlew buildPlugin test cliRefreshTest verifyPlugin
-PplatformLine=<line>` for 262 and 263 on every push to `main` and on every pull request. So a pull request shows one
check per line. It uploads the plugin ZIPs as artifacts and, if a run fails, the test and verification reports.

Pushing a tag `release/<version>` runs the same tasks for both lines. If both pass, and only then, it attaches the ZIP built
against 262, the one that serves 2026.2.1 and later, to a draft GitHub release. A tag on a commit whose tests or verification
fail creates no draft. The workflow neither signs the plugin nor publishes it to JetBrains Marketplace.

The version is uploaded to JetBrains Marketplace outside CI, and Marketplace signs the ZIP it distributes. Once it
approves the version, finish the draft:

1. Replace the ZIP built by CI with that signed one, the same file as
   `https://metro.stau.me/download/stau-metro-<version>.zip`.
2. Add its SHA-256 at the end of the notes.
3. Publish the draft.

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

1. Start the sandbox IDE: `./gradlew runIde`, then `./gradlew runIde -PplatformLine=263`. In 2026.3, also install the
   ZIP compiled against 2026.2, which is the one that is published: `runIde` compiles the plugin again.
2. Open (import) a Gradle project with Java or Kotlin sources that the sandbox has not seen, and wait for the import
   and the indexing to end. The Stau Metro tool window appears.
3. Calculate the metrics, open the Summary and the charts, accept a hot spot, and edit a threshold of the profile.
4. Check the IDE error log (the red icon in the status bar, or **Help | Show Log**). It must show no exception from
   Stau Metro, in particular none that says a call was made outside the EDT.

Then, in the commit of the version:

1. Write the version in `baseVersion`, in `build.gradle.kts`.
2. Run `./gradlew patchChangelog`, which gives the **Unreleased** section of the changelog the version and the date.
   The tag of a version without a section fails.
3. Write the version in the examples of `docs/json-export.md`, `docs/issues-export.md` and
   `.github/ISSUE_TEMPLATE/bug_report.md`.

Publish the pages of the [user help](https://metro.stau.me) before the plugin: the notes of the version, the update
notification and the CI jobs that the assistant writes link to them. Once JetBrains Marketplace has the version, change
the one that [Use in CI](#use-in-ci) installs, and remove the differences with it.

If a change gives a metric another value, add the version to `ValueChanges.VERSIONS`, and the paragraph **Some values
change although your code does not** to its section of the changelog. The notification of an update reads that list, and
`ValueChangesTest` fails while the two do not agree. If the release gets another number, correct it there.

A message bus listener or other platform callback that touches the UI moves to the EDT itself when the notice may
come from another thread. It has a test that sends the notice from a background thread (for instance
`MetricsToolWindowFactoryTest.testRootsChangedOnABackgroundThreadUpdatesTheToolWindowOnTheEdt`).

Other tasks:

- `JAVA_TOOL_OPTIONS=-Djava.awt.headless=true ./gradlew runIde --args="stau-metro <project> ..."` runs the CI command
  in the sandbox IDE. Gradle reports an exit code other than 0 as a failed task.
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
