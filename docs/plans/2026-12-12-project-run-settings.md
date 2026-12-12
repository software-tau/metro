# Measurement settings shared with the project, and `--fail-on-incomplete`

## Problem

Two things make the CI command `stau-metro` measure something else than the IDE of a developer, or pass when it should
not:

1. Which files a run measures depends on four options of **Settings | Tools | Stau Metro**, which are settings of each
   IDE installation (`StauMetroConfig`, in `stau-metro.xml` of the configuration directory): **Measure generated code**,
   **Measure Kotlin scripts (.kts)**, **Include Gradle scripts (.gradle.kts)** and **Measure Kotlin of other
   platforms**. A developer who turned one on and a CI agent with a clean configuration measure different files with the
   same profile, and a team has no way to fix them in the project.
2. The metrics that failed or are partial in a run are printed on the standard error but do not change the exit code. If
   every Kotlin measurement fails after an update of the IDE (a `LinkageError`, say), the CI command ends with 0 without
   having measured any Kotlin.

## Part A: the measurement settings of a project

### Storage

`ProjectRunSettings` is a project service and a `PersistentStateComponent<Element>` with
`@State(name = "StauMetroRun", storages = @Storage("stau-metro-run.xml"))`, as the project profiles (MTR-81) and the
baseline (MTR-89): the platform writes `.idea/stau-metro-run.xml` (the `.ipr` file in a project stored in one), reads it
again when it changes on disk (a pull, a checkout) and deletes it when the project does not share its settings. The CI
command opens the project as the IDE does, so it reads the same file with no code of its own.

The file holds the four options, always all of them and sorted by name, so that a reader of the file or of a diff sees
every value that applies without knowing the defaults:

```xml
<project version="4">
  <component name="StauMetroRun" formatVersion="1">
    <option name="includeGeneratedCode" value="false" />
    <option name="measureGradleScripts" value="false" />
    <option name="measureKotlinScripts" value="true" />
    <option name="measureOtherKotlinPlatforms" value="false" />
  </component>
</project>
```

- The file exists only while the project shares its settings: no file, no change for anybody.
- An option missing from a file written by hand is off, its default, not the value of the IDE: the file alone decides
  what is measured, which is the point. A value other than `true` or `false` is off too, and logged.
- `formatVersion` is 1. A file of a newer format is read as far as it can be, and a warning is logged; options this
  version does not know are left out.

### Writing the file

The file is versioned, so a save must never change it unless the user changed the options:

- `getState()` gives back the element read from the file, unchanged, until the options change on the settings page in
  this session; only then is the normalised form (all four options, sorted) written. A file written by hand in another
  order or layout stays byte for byte as it was.
- A file not read exactly (a newer `formatVersion`, an unknown option or attribute, an option given twice, a value
  that is not a boolean, content that is not options) is used as far as it was read and is read-only: the component
  never writes or deletes it, the settings page shows it without letting it be changed, the log says why, and the CI
  command prints a warning after the line of the settings.
- When the file changes on disk, `loadState` publishes `RunSettingsListener.TOPIC` on the bus of that project only, and
  a project listener restarts the highlighting of that project, so that the hints and the threshold inspection follow
  the new values. Changes made on the settings page publish the same topic. Only a change of the values that apply
  (`RunSettings.effective`) is published: a file rewritten with the same values, or one that goes while the IDE has the
  same values, restarts nothing. A change of the Kotlin options on the IDE page restarts only the projects that share
  none.

### Precedence

One accessor, `RunSettings.effective(project)`, gives the values a run of the project uses:

1. those of `.idea/stau-metro-run.xml`, if the project shares its settings;
2. else those of the IDE (`StauMetroConfig`), as before.

The four values go together: the file replaces the four options of the IDE, never one of them. The default project
(Settings for New Projects) never shares; a run without a project uses the IDE values.

Every reader of the four options goes through the accessor, so that a run, the editor (hints and the threshold
inspection) and the CI command agree:

- `TraversedFiles`: generated code (`isTraversable`, `generatedFilesLeftOutByTheScope`, `isTraversed`);
- `KotlinFiles`: scripts, Gradle scripts and other platforms (`isMeasured`, `isMeasuredScript`);
- `KotlinLanguageSupport#unanalysedFiles`: scripts.

Each one has the project at hand (the file's, or the scope's), and reads the values on each call, as it read the
settings of the IDE before.

The CI command prints on the standard error, before it calculates, where the settings came from and the values in
effect, for example `Measurement settings that the project shares: generated code off, Kotlin scripts on, Gradle scripts
off, Kotlin of other platforms off`, or `Measurement settings of the IDE, as the project shares none: ...`. The line
does not name the file, which is the `.ipr` file in a project stored in one. The Gradle scripts are shown as measured
only when the scripts are, which is what a run does.

### User interface

**Settings | Tools | Stau Metro** stays an application configurable with the options of the IDE only, as before, so
that its options never change meaning. A new child page, **Settings | Tools | Stau Metro | Project**, is a project
configurable (`projectConfigurable` with the parent's id as `parentId`, not shown for the default project, which cannot
share):

```
[ ] Share the measurement options with the project
    [ ] Measure generated code
    [ ] Measure Kotlin scripts (.kts)
        [ ] Include Gradle scripts (.gradle.kts)
    [ ] Measure Kotlin of other platforms (common, JS, Wasm, native)
Saved in .idea/stau-metro-run.xml (in the .ipr file of a file-based project): commit it, and these options apply to
everyone who opens the project and to the CI command, over those of each IDE in Settings | Tools | Stau Metro.
Unchecked, the file is deleted and the options of each IDE apply.
```

- Unchecked, the four options show the values of the IDE, which apply, and cannot be edited. Checking the box starts the
  project with them; Apply writes the file. Unchecking shows the values of the IDE again; Apply deletes the file. The
  values of the IDE are never changed by this page.
- A read-only file (see above) is shown with every control disabled and a note to edit it by hand.
- The IDE page gets one static note after the Kotlin options: a project can share its own values on the Project page,
  and for that project they go before these. It has no project, so it does not say whether the current one shares.

A selector "Settings for: IDE / This project" on one page was considered: it needs the same two sets of values and adds
a choice that means nothing for a project that does not share. Turning the whole page into a project configurable was
left out too: the options of the IDE would then depend on the project the dialog was opened from.

## Part B: `--fail-on-incomplete`

A new option of the CI command. With it, a run where a metric failed or is partial ends with the new exit code 4. Failed
and partial are what the Summary of the IDE and the standard error of the command already list
(`MetricsRun#getFailedMetrics` and `#getPartialMetrics`, through `HotSpotTexts#incompleteMetrics`): a metric that failed
in a step of the whole run, and one that failed on some files, whose values may be partial. Only the metrics of this
run count: a baseline whose metrics failed when it was written is warned about, as before, and its metrics without
values are listed as not compared.

The order of the exit codes, the first that applies:

1. 3, a usage or execution error, an output that cannot be written included, as before;
2. 1 or 2, values that fail the thresholds or the baseline, as before: they say more than "something was not measured";
3. 4, with `--fail-on-incomplete`, a metric that failed or is partial;
4. 0.

Without the option nothing changes: the failed and partial metrics are printed and the exit code ignores them. A run
where every metric failed has no values, which is already exit code 3.

With `--changed-since` and no Java or Kotlin file among the changes, the command ends with 0 as before: measuring
nothing is not a failed metric. The rule is the same as for any run, though: a metric that failed even so (in the steps
that run without files) makes it 4 with the option.

## Tests

- `ProjectRunSettings`: the XML round trip, the stable sorted output, no state without sharing, the file written in
  `.idea/` of a real project and deleted when sharing stops, a hand-written file with missing or wrong values; the
  element read given back until a change; a file not read exactly kept as it is; a change on disk published.
- A real project that opens and saves a hand-written file, one of format 2 and an unreadable one leaves them byte for
  byte, in the IDE and in the CI command.
- `RunSettings.effective`: the IDE values without the file, those of the project with it.
- An IDE run: generated code, a Kotlin script, a Gradle script and the Kotlin of other platforms measured or not by the
  project values against those of the IDE.
- The CI command: the file makes it measure a generated class that fails a threshold, and says which settings it used;
  without the file nothing changes. A test metric that throws gives 4 with `--fail-on-incomplete` and 0 without it, and
  1 when a value also fails; a `--changed-since` run with nothing to measure gives 0 with the option, and 4 when the
  metric fails even so.
- The Project page: sharing and unsharing write and delete the project values without touching those of the IDE; a
  read-only file cannot be changed; the platform creates the page under that of the IDE for a project.
