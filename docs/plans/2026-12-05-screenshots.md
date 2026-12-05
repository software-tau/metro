# Screenshots of the user help (MTR-10, MTR-12)

## Goal

The user help at metro.stau.me has ten screenshots taken on 2026-11-28 with a harness that only existed in a temporary
copy of the plugin. MTR-10 puts a harness in this repository, so that the series can be repeated with every version;
MTR-12 uses it for the screenshots that are missing (threshold editor, comparison of two runs, settings) and for the two
that changed (the calculation dialog, MTR-6; the distribution chart, MTR-7).

## How the published screenshots look

- They come from the sandbox IDE, not from a headless test: the IntelliJ Light theme of 2026.2 (islands), its fonts,
  the tool window with its header, stripe and toolbar.
- PNG at twice their size (2x): a 782 x 410 dialog is a 1564 x 820 image.
- A dialog image is the whole window, with its title drawn centred and bold in the strip at the top, because the title
  bar cannot be painted into an image. On macOS the dialogs of the IDE have no native bar: the strip is the empty top of
  their root pane, and the title is drawn over it.
- A tool window image is the island of the tool window with the gap around it.
- The project is the sources of Apache Commons Collections 4.5.0, the corpus of the benchmark, as one module named
  `commons-collections4`. The plugin is in English.

## Design

- **A plugin of its own**, `stau.metro.screenshots`, in `tools/screenshots`: a source set of this build compiled against
  the plugin and the platform, packed in its own jar and never in the plugin ZIP.
- **A task of its own**, `./gradlew runIdeScreenshots`, a custom `runIde` of the IntelliJ Platform Gradle Plugin with
  its own sandbox: its `prepareSandbox` adds the screenshots jar, and the task opens the Commons Collections project,
  laid out in `build/screenshots/commons-collections4` (sources from the benchmark corpus and a project definition from
  `tools/screenshots/project`).
- **Nothing to click.** With `-Dstau.metro.screenshots.out` set, a project activity switches to the default light
  theme, gives the project the JDK the IDE runs on, waits for the indexing, and takes the shots one after another:
  each one drives the plugin as a user would (its registered actions, the actions of the results toolbar, the column
  actions), waits for the window, sizes it, paints it to `build/screenshots/<name>.png` and closes it. Then it closes
  the IDE. `-PscreenshotsOnly=a,b` takes only some.
- **No machine-specific data**: every path is relative to the build directory, the JDK is the IDE's own.

## What the first runs taught

- The IntelliJ Platform Gradle Plugin puts the patched `plugin.xml` of Stau Metro in every processed resources
  directory, so the screenshots jar takes its descriptor straight from `tools/screenshots/src/main/resources`, and the
  source set compiles against `sourceSets.main`'s classpath (extending the configuration misses part of the platform).
- The sandbox needs `-Didea.trust.all.projects=true` (otherwise the Trust Project dialog waits for a click) and
  `-Duser.language=en -Duser.country=US`, so that the numbers are written as in the published images.
- A Swing timer runs without the lock that a commit of the documents needs, and is not a write-safe context: the waits
  count the time with a timer and hand the work to `invokeLater`, and the code change runs with `ModalityState.nonModal()`.
- Settings is a non-modal window titled `Settings – <project>`, not a `DialogWrapper`; the scope dialog is an anonymous
  subclass of `BaseAnalysisActionDialog`. Windows are matched by class hierarchy or title.
- The comparison calls what Recalculate and Compare calls (`MetricsRunner`, then `MetricsView.updateWithDiff`): invoking
  the registered action from the harness did not always run it.

## Shots

| Name | What | Page of the help |
|---|---|---|
| `calculate-dialog` | Code \| Calculate Metrics..., quick health check | start/first-analysis, guide/calculating-metrics |
| `summary` | Summary tab of a quick health check run | guide/summary |
| `results-table` | Class metrics tab of the same run | guide/results-window |
| `charts-distribution` | Charts of the class WMC, Distribution tab | guide/charts |
| `threshold-editor` | Edit Thresholds... on the class tab of a user profile | configure/thresholds |
| `settings` | Settings \| Tools \| Stau Metro | configure/settings |
| `comparison` | Class metrics after Recalculate and Compare, with code changed in between (a method of `IteratorUtils` coupled to three more classes, one of `CollectionUtils` to one more, both without Javadoc) | guide/comparing |

`summary` and `results-table` are already published: taking them again checks that the harness gives equivalent images
(MTR-10). Only the other five go to the help now (MTR-12).

## Out of scope

Screenshots of the features of 0.1.2 (baseline, evolution, editor hints, export dialog) and a headless variant for CI.
