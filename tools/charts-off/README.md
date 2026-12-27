# Charts-off check

Stau Metro without the charts module of the IDE: the plugin loads, calculates, exports and compares, the Map tab of the
results works, and the column menu of the results has no Charts... item. The automated checks are `ArchitectureTest`,
`WithoutChartsTest` and `verifyPlugin`, which includes the latest Android Studio. To see it in a running IDE:

1. IntelliJ IDEA 2026.3 with the Charts plugin disabled: `./run-without-charts.sh` (optional arg: checkout path). It
   runs `runIde` on 263 with `init-charts-off.gradle`, which adds `com.intellij.platform.charts` to the disabled
   plugins of the sandbox, and opens the Java demo project of `tools/kotlin-off/demo`. The build's own sandbox is
   used, and the next plain `runIde` enables Charts again.
2. In the sandbox IDE: Settings > Plugins should show Charts disabled and Stau Metro enabled.
3. Run Stau Metro on the project (**Code | Calculate Metrics...**) and check that the tool window shows values for
   `demo.Shapes`, `demo.Counter` and their methods, that the menu of a metric column (right click on its header) has
   no Charts... item, that the Map tab shows the code and Show on Map colors it by that metric, that export and Compare
   with Snapshot work, and that no error notification or `idea.log` entry about Stau Metro appears
   (`<checkout>/.intellijPlatform/sandbox/stau-metro/IU-2026.3/log_runIde/idea.log`).
4. Android Studio: build the plugin (`./gradlew buildPlugin`), install `build/distributions/stau-metro-<version>.zip`
   with Settings > Plugins > Install Plugin from Disk... and repeat step 3 on any Java or Kotlin project.
