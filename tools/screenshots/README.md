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

Shots: `calculate-dialog`, `summary`, `results-table`, `charts-distribution`, `threshold-editor`, `settings`,
`comparison`. They are taken in the light theme of the IDE with the plugin in English, at twice their size whatever the
display, and with the sizes of the published images: a dialog is the whole window with its title drawn in the title
strip; a tool window is its island and the gap around it.

Keep the screen awake and do not touch the sandbox IDE while it runs (a few minutes: it indexes the project first).
Once the images look right, copy them to `es/images` and `en/images` of `docs-metro`, the same file in both.

## How it works

- `ScreenshotsActivity` starts when the project opens, only if `stau.metro.screenshots.out` is set (the task sets it).
- `ScreenshotSession` sets up the IDE (light theme, the JDK the IDE runs on as the project JDK, only the Stau Metro tool
  window) and takes the shots one after another, waiting for each window with Swing timers.
- `Painter` paints a window or a region of it at 2x.
- The plugin is the `screenshots` source set of `build.gradle.kts`, in its own jar: it never goes into the plugin ZIP.
  The project the IDE opens is laid out by `./gradlew screenshotsProject` from `tools/screenshots/project`.

To add a shot, add a step in `ScreenshotSession.start()`.
