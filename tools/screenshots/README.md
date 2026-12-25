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
the IDE. The pages of the help in Spanish show the images in Spanish, whose texts they quote.

Shots, in the order they are taken:

- `calculate-dialog`: the Calculate Metrics... dialog.
- `summary`: the Summary of a run of the quick health check, with the commits that changed the file of each hot spot and
  its priority.
- `hot-spot-menu`: the context menu of a class of the Summary.
- `accept-dialog`: Accept... on that class, with the option to accept its methods too.
- `results-table`: the class tab of the same run.
- `filtered-table`: that tab filtered by the name Utils, with how many rows it shows and the Show All Rows link.
- `baseline-menu`: the popup of the Baseline button of the toolbar.
- `toolbar-tooltip`, `toolbar-tooltip-disabled`: the tooltip of a button of the toolbar, and that of a disabled one,
  which says when it works.
- `export-dialog`, `export-formats`: Export..., and the same dialog with its list of formats open.
- `charts-distribution`, `charts-cumulative`, `charts-concentration`, `charts-map`: the four tabs of Charts... of the
  class WMC column.
- `metric-help`: Explain This Metric of the first cell of that column, with the value of its row.
- `profiles-dialog`: Metrics Profiles..., with the tree filtered to WMC.
- `threshold-copy-name`, `threshold-editor-copy`: Edit Thresholds... on a built-in profile, which first asks for the
  name of its copy and then opens the copy.
- `threshold-editor`: Edit Thresholds... on a profile of the user.
- `empty-tool-window`: the tool window without any run.
- `comparison`: the class tab after Recalculate and Compare, with code changed since the run, the notice that says what
  it is compared with, and the actions of a comparison in the toolbar, such as Show Only Changed Rows.
- `baseline`: the Summary after Create Baseline from This Run and a change of the code that makes IteratorUtils and
  CollectionUtils more complex: they are hot spots again, and the rest of the accepted ones are hidden.
- `summary-smells`: the Summary of a run of the Design smells profile, with the Smells column.
- `history-evolution`: Evolution... of the class WMC column, on the series of IteratorUtils, after five runs saved in
  the history while the class gains and loses methods. The history of the sandbox is emptied first.
- `ide-overview`: the whole IDE frame, with a class in the editor and the class tab below.
- `editor-hints`: the editor on `Flat3Map`, with the hint and the inspection of `toString()`. `size()`, above it, has no
  hint because its values are far from their thresholds.
- `hint-tooltip`: the same editor with the tooltip of that hint.
- `linked-metric-help`: the help of a metric opened from that hint, after following a link to another metric, so Back is
  enabled.
- `settings`: Settings | Tools | Stau Metro.
- `project-settings`: Settings | Tools | Stau Metro | Project, with Share the measurement options with the project
  checked and not applied. If the page writes `.idea/stau-metro-run.xml`, the shot puts it back as it was.
- `hints-settings`: Settings | Editor | Inlay Hints, on the hints of the plugin for Java.
- `inspection-settings`: the page of the inspection, with its description and options.

They are taken in the light theme of the IDE, at twice their size whatever the display: a dialog is the whole window
with its title drawn in the title strip; a tool window is its island and the gap around it; the IDE frame is its window
without the native title bar. A menu, a tooltip or a list that is open is painted over its window, with its corners and
its shadow. Every run starts with the plugin as installed: the settings and the profiles of the sandbox are reset. The
shots that change the code or accept hot spots put them back when they are done.

Sizes, in points (an image has twice as many pixels):

| Shots | Size |
| --- | --- |
| The tool window | 984 x 500 |
| `comparison` | 984 x 520, the height at which the toolbar shows every action |
| `hot-spot-menu` | 984 x 560, to hold the whole menu |
| `empty-tool-window` | 984 x 300 |
| `calculate-dialog` | 772 x 397 |
| `accept-dialog` | 654 x 194 |
| `export-dialog`, `export-formats` | 582 x 509 |
| `charts-*` | 784 x 607 |
| `metric-help`, `linked-metric-help` | 564 x 681 |
| `profiles-dialog` | 1064 x 687 |
| `threshold-copy-name` | 693 x 211 |
| `threshold-editor-copy`, `threshold-editor` | 984 x 687 |
| `history-evolution` | 744 x 547 |
| `ide-overview` | 1200 x 780 |
| `editor-hints`, `hint-tooltip` | 984 x 600 |
| The settings | 1200 x 700 |

A tool window lower than that hides the last actions behind the chevron of the toolbar. The dialogs have the size they
open at, except the charts and the settings, so theirs changes with the interface and with the language: in Spanish,
`calculate-dialog`, `accept-dialog`, the export and `threshold-copy-name` are wider. `idea.log` has the size each dialog
opened at, and a warning with the minimum size of a window that cannot take the size of its shot.

Keep the screen awake and do not touch the sandbox IDE while it runs (a few minutes: it indexes the project first). When
the sandbox IDE is not the active application, as with the screen locked, the shots are taken all the same, but the tab
of the run in the header of the tool window is gray instead of blue: take the images to publish with the screen
unlocked. Once the images look right, copy to `docs-metro` those that some page uses: the English ones to `en/images`
and the Spanish ones to `es/images`, with the same names. The others only serve to look at the interface.

## The Git history of the project

The Summary counts commits only in a project that uses Git, so `./gradlew screenshotsProject` makes a repository in the
project it lays out, with the `git` command and without the configuration of the machine. **Its history is made up: the
commits and the priorities of the images are not those of Commons Collections.** After a first commit too old to be
counted, some files have from 1 to 14 commits in the last 12 months, dated from the day of the run, so the images have
the same numbers whenever they are taken. The files and their commits are in `screenshotsProject`, in
`build.gradle.kts`; the last commit leaves the sources as they are in the library.

## How it works

- `ScreenshotsActivity` starts when the project opens, only if `stau.metro.screenshots.out` is set (the task sets it).
- `ScreenshotSession` sets up the IDE (light theme, the JDK the IDE runs on as the project JDK, only the Stau Metro tool
  window) and takes the shots one after another, waiting for each window with Swing timers.
- `Painter` paints a window or a region of it at 2x, with the popups open over it, as on screen, selected row included.
  A region without popups is printed, and a printed table does not show its selected row.
- `Popups` finds the popups, menus and tooltips open over a window, and moves the mouse, clicks and follows links with
  events of its own: the real pointer does not move.
- The plugin is the `screenshots` source set of `build.gradle.kts`, in its own jar: it never goes into the plugin ZIP.
  The project the IDE opens is laid out by `./gradlew screenshotsProject` from `tools/screenshots/project`.

To add a shot, add a step in `ScreenshotSession.start()`.
