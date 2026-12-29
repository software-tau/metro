# Screenshots of the user help

The screenshots of metro.stau.me (the `docs-metro` repository, `es/images` and `en/images`) come from here. A sandbox
IDE of its own opens the sources of Apache Commons Collections 4.5.0 (the benchmark corpus), and a small plugin next to
Stau Metro drives it as a user would, paints each window to a PNG and closes the IDE. Nothing to click.

```bash
./gradlew runIdeScreenshots
```

The images go to `build/screenshots/*.png`, with a report in `build/screenshots/screenshots.txt` that names the shots
that failed. To take only some shots:

```bash
./gradlew runIdeScreenshots -PscreenshotsOnly=settings,comparison
```

To take them with the plugin in Spanish, into `build/screenshots/es`:

```bash
./gradlew runIdeScreenshots -PscreenshotsLanguage=es
```

This sets the Language option of the plugin, not that of the IDE: the texts of the IDE, such as Cancel or Whole project,
stay in English, and so do the names of the hints and of the inspection in the settings, which follow the language of
the IDE. These are to look at the interface: the published ones have the plugin in English.

To take them in the dark theme of the IDE, into `build/screenshots/dark`, or `build/screenshots/es-dark` with the plugin
in Spanish:

```bash
./gradlew runIdeScreenshots -PscreenshotsTheme=dark
```

These are to look at the interface too: the published ones are those in the light theme.

Shots, in the order they are taken:

- `calculate-dialog`: the Calculate Metrics... dialog.
- `summary`: the Summary of a run of the quick health check, with the commits that changed the file of each hot spot and
  its priority.
- `summary-filters`: the Summary filtered by the name Utils, with how many hot spots it shows and the choices of Metric
  open.
- `summary-groups`: the Summary with Group by Package on.
- `summary-side`: the Summary in the tool window at the right side, where not all its columns fit.
- `hot-spot-menu`: the context menu of a class of the Summary.
- `accept-dialog`: Accept... on that class, with the option to accept its methods too.
- `results-table`: the class tab of the same run.
- `filtered-table`: that tab filtered by the name Utils, with how many rows it shows and the Show All Rows link.
- `dependency-cycle`: the package tab with the dependency cycle of its first package, opened with a click on the number
  of its Cyclic Dependencies.
- `cohesion-groups`, `class-response`, `class-coupling`: the class tab with what the LCOM, the RFC and the CBO of
  `AbstractLinkedList` count, opened with a click on each number and with one of their rows open: the groups of methods,
  the methods that it calls and the coupled classes.
- `view-options-menu`, `compare-menu`, `baseline-menu`: the popups of the buttons View Options, Compare and Baseline of
  the toolbar.
- `baseline-created`: the IDE with the notification of Create Baseline from This Run, in a repository that ignores
  `.idea`, which offers to stop ignoring the file.
- `ci-dialog`: Set Up Continuous Integration..., in that same repository.
- `toolbar-tooltip`, `toolbar-tooltip-disabled`: the tooltip of a button of the toolbar, and that of a disabled one,
  which says when it works.
- `export-dialog`, `export-formats`: Export..., and the same dialog with its list of formats open.
- `charts-distribution`, `charts-cumulative`, `charts-concentration`: the three tabs of Charts... of the class WMC
  column.
- `map`, `map-metric`: the Map tab of the same run, colored by the hot spots, as it opens, and by the WMC of the
  classes.
- `metric-help`: Explain This Metric of the first cell of that column, with the value of its row.
- `profiles-dialog`: Metrics Profiles..., with the tree filtered to WMC.
- `threshold-copy-name`, `threshold-editor-copy`: Edit Thresholds... on a built-in profile, which first asks for the
  name of its copy and then opens the copy.
- `threshold-editor`: Edit Thresholds... on a profile of the user.
- `empty-tool-window`: the tool window without any run, on its Project tab.
- `current-file`: the Current File tab, with `Flat3Map` in the editor.
- `current-file-side`: the whole IDE frame with that tab in the tool window at the right side, narrow and tall, and the
  number of the file in the status bar.
- `new-code`: the Current File tab with Only New Code, after a change of a method of `Flat3Map`.
- `my-changes`: the tab of Check My Changes, with a method that got worse, a new one beyond a threshold and one that got
  better.
- `commit-check`: the Commit tool window when the check of the metrics stops a commit of the same changes. Nothing is
  committed.
- `comparison`: the class tab after Recalculate and Compare, with code changed since the run, the notice that says what
  it is compared with.
- `baseline`: the Summary after Create Baseline from This Run and a change of the code that makes IteratorUtils and
  CollectionUtils more complex: they are hot spots again, and the rest of the accepted ones are hidden.
- `summary-smells`: the Summary of a run of the Design smells profile, with the Smells column.
- `excluded-code`: the Summary of a run of a project that excludes a package from the metrics, with the link that says
  how many files that is.
- `excluded-notification`: the whole IDE frame with the same results after Exclude from Metrics on another package, with
  what the plugin says when Git ignores the list and the notice that the list changed.
- `first-steps`: the Summary of the first runs of a project, with the banner that says how to start. The other shots are
  of a project where it was closed.
- `history-evolution`: four images after five runs saved in the history while IteratorUtils and CollectionUtils gain and
  lose methods. `summary-trend` is the Summary with the line of the hot spots of those runs, `compare-run` the list of
  Choose a Run to Compare With... over it, `hot-spots-evolution` the chart that a click on the line opens, and
  `history-evolution` is Evolution... of the class WMC column, on the series of IteratorUtils. The history of the
  sandbox is emptied first.
- `ide-overview`: the whole IDE frame, with a class in the editor and the class tab below.
- `editor-hints`: the editor on `Flat3Map`, with the hint and the inspection of `toString()`. `size()`, above it, has no
  hint because its values are far from their thresholds.
- `hint-tooltip`: the same editor with the tooltip of that hint.
- `value-breakdown`: the same editor with what adds up to the cognitive complexity of that hint, opened with a click on
  it.
- `value-in-code`: the same parts written at the end of the lines of the code, with Show in the Code.
- `linked-metric-help`: the help of a metric opened with Explain This Metric from what adds up to the first value of the
  hint, after following a link to another metric, so Back is enabled.
- `settings`: Settings | Tools | Stau Metro.
- `project-settings`: Settings | Tools | Stau Metro | Project, with some code excluded from the metrics, two of its paths
  without files, and Share the measurement options with the project checked and not applied. If
  `.idea/stau-metro-run.xml` is written, the shot puts it back as it was.
- `excluded-path`: Add... in the list of that page, with a path that it does not accept.
- `hints-settings`: Settings | Editor | Inlay Hints, on the hints of the plugin for Java.
- `inspection-settings`: the page of the inspection, with its description and options.

They are taken at twice their size whatever the display: a dialog is the whole window with its title drawn in the title
strip; a tool window is its island and the gap around it; the IDE frame is its window without the native title bar. A
menu, a tooltip or a list that is open is painted over its window, with its corners and its shadow. Every run starts
with the plugin as installed: the settings, the profiles and the history of the sandbox are reset. The shots that change
the code or accept hot spots put them back when they are done, and the notifications of a shot do not stay for the next
one.

Sizes, in points (an image has twice as many pixels):

| Shots | Size |
| --- | --- |
| The tool window | 984 x 500 |
| `hot-spot-menu`, `dependency-cycle` | 984 x 676, to hold the whole menu or cycle |
| `cohesion-groups`, `class-response`, `class-coupling` | 984 x 676, to hold the whole window |
| `empty-tool-window` | 984 x 300 |
| `current-file`, `new-code`, `my-changes` | 984 x 320 |
| `commit-check` | the one the IDE gives it |
| `summary-side` | 480 x 711 |
| `calculate-dialog` | 772 x 378 |
| `accept-dialog` | 654 x 313 |
| `export-dialog`, `export-formats` | 604 x 309 |
| `charts-*` | 784 x 607 |
| `metric-help`, `linked-metric-help` | 564 x 681 |
| `profiles-dialog` | 1064 x 687 |
| `excluded-path` | 567 x 167 |
| `threshold-copy-name` | 693 x 211 |
| `threshold-editor-copy`, `threshold-editor` | 984 x 687 |
| `history-evolution`, `hot-spots-evolution` | 744 x 547 |
| `ide-overview`, `current-file-side` | 1200 x 780 |
| `baseline-created`, `excluded-notification` | 1060 x 780 |
| `ci-dialog` | 1188 x 627 |
| `editor-hints`, `hint-tooltip`, `value-breakdown`, `value-in-code` | 984 x 600 |
| The settings | 1200 x 700 |

The dialogs have the size they open at, except the charts and the settings, so theirs changes with the interface and
with the language: in Spanish, `calculate-dialog`, `accept-dialog`, the export and `threshold-copy-name` are wider.
`idea.log` has the size each dialog opened at, and a warning with the minimum size of a window that cannot take the size
of its shot.

Keep the screen awake and do not touch the sandbox IDE while it runs (a few minutes: it indexes the project first). When
the sandbox IDE is not the active application, as with the screen locked, the shots are taken all the same, but the tab
of the run in the header of the tool window is gray instead of blue: take the images to publish with the screen
unlocked. Once the images look right, copy to `docs-metro` those that some page uses, with the same names: the English
ones, to `en/images` and to `es/images`. The others only serve to look at the interface.

## The Git history of the project

The Summary counts commits only in a project that uses Git, so `./gradlew screenshotsProject` makes a repository in the
project it lays out, with the `git` command and without the configuration of the machine. **Its history is made up: the
commits and the priorities of the images are not those of Commons Collections.** After a first commit too old to be
counted, some files have from 1 to 14 commits in the last 12 months, dated from the day of the run, so the images have
the same numbers whenever they are taken. The files and their commits are in `screenshotsProject`, in
`build.gradle.kts`; the last commit leaves the sources as they are in the library.

## How it works

- `ScreenshotsActivity` starts when the project opens, only if `stau.metro.screenshots.out` is set (the task sets it).
- `ScreenshotSession` sets up the IDE (its theme, the JDK the IDE runs on as the project JDK, only the Stau Metro tool
  window) and takes the shots one after another, waiting for each window with Swing timers.
- `Painter` paints a window or a region of it at 2x, with the popups open over it, as on screen, selected row included.
  A region without popups is printed, and a printed table does not show its selected row.
- `Popups` finds the popups, menus and tooltips open over a window, and moves the mouse, clicks and follows links with
  events of its own: the real pointer does not move.
- The plugin is the `screenshots` source set of `build.gradle.kts`, in its own jar: it never goes into the plugin ZIP.
  The project the IDE opens is laid out by `./gradlew screenshotsProject` from `tools/screenshots/project`.

To add a shot, add a step in `ScreenshotSession.start()`.
