# Screenshots of the user help

The screenshots of metro.stau.me (the `docs-metro` repository, `es/images` and `en/images`) come from here. A sandbox IDE
of its own opens the sources of Apache Commons Collections 4.5.0 (the benchmark corpus), and a small plugin next to
Stau Metro drives it as a user would, paints each window to a PNG and closes the IDE. Nothing to click.

```bash
./gradlew runIdeScreenshots
```

The images go to `build/screenshots/*.png`, with a report in `build/screenshots/screenshots.txt` that names the shots
that failed. To take only some shots:

```bash
./gradlew runIdeScreenshots -PscreenshotsOnly=settings,comparison
```

Shots, in the order they are taken:

- `calculate-dialog`: the Calculate Metrics... dialog.
- `summary`, `results-table`: the Summary and the class tab of a run of the quick health check. The Summary has the
  commits that changed the file of each hot spot and its priority.
- `charts-distribution`, `charts-cumulative`, `charts-concentration`, `charts-map`: the four tabs of Charts... of the
  class WMC column.
- `metric-help`: Learn More... of that column.
- `profiles-dialog`: Metrics Profiles..., with the tree filtered to WMC.
- `threshold-editor`: Edit Thresholds... on a profile of the user.
- `comparison`: the class tab after Recalculate and Compare, with code changed since the run, and the actions of a
  comparison in the toolbar, such as Show Only Changed Rows.
- `baseline`: the Summary after Create Baseline from This Run and a change of the code that makes IteratorUtils and
  CollectionUtils more complex: they are hot spots again, and the rest of the accepted ones are hidden.
- `summary-smells`: the Summary of a run of the Design smells profile, with the Smells column.
- `history-evolution`: Evolution... of the class WMC column, on the series of IteratorUtils, after five runs saved in
  the history while the class gains and loses methods. The history of the sandbox is emptied first.
- `ide-overview`: the whole IDE frame, with a class in the editor and the class tab below.
- `editor-hints`: the editor on `Flat3Map`, with the hints above `size()` and `toString()` and the inspection on
  `toString()`.
- `settings`: Settings | Tools | Stau Metro.
- `project-settings`: Settings | Tools | Stau Metro | Project, with Share the measurement options with the project
  checked and not applied. If the page writes `.idea/stau-metro-run.xml`, the shot puts it back as it was.

They are taken in the light theme of the IDE with the plugin in English, at twice their size whatever the display, and
with the sizes of the published images: a dialog is the whole window with its title drawn in the title strip; a tool
window is its island and the gap around it; the IDE frame is its window without the native title bar. The shots that
change the code or accept hot spots put them back when they are done. A window does not get smaller than its minimum
size: when it cannot take the size of its shot, `idea.log` has a warning with that minimum. The shots of the tool window
(`summary`, `results-table`, `comparison`, `baseline` and `summary-smells`) are 984 x 500, the height at which the
toolbar of the results shows every action, those of a comparison included; in a lower tool window the IDE hides the last
ones behind the chevron of the toolbar, as it did at the 450 of the images published with 0.1.4. `profiles-dialog` is
924 x 647, the width Metrics Profiles opens at; the image published with 0.1.4 was 952 wide because the list of profiles
kept the dialog from being narrower.

Keep the screen awake and do not touch the sandbox IDE while it runs (a few minutes: it indexes the project first).
Once the images look right, copy them to `es/images` and `en/images` of `docs-metro`, the same file in both.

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
- `Painter` paints a window or a region of it at 2x.
- The plugin is the `screenshots` source set of `build.gradle.kts`, in its own jar: it never goes into the plugin ZIP.
  The project the IDE opens is laid out by `./gradlew screenshotsProject` from `tools/screenshots/project`.

To add a shot, add a step in `ScreenshotSession.start()`.
