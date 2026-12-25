# Changelog

## [Unreleased]

### Added

- In a project that uses Git, the Summary shows how many commits changed the file of each hot spot in the last 12
  months, and a **Priority**, the excess multiplied by the commits. Sort by it to see first what is complex and changes
  often. The months (**Months of Git history**), and whether to count, are set in **Settings | Tools | Stau Metro**.
  The JSON and HTML exports include the commits.
- The Summary names, in a **Smells** column, the design smells of Lanza and Marinescu that a hot spot has: **God
  Class**, **Feature Envy**, **Brain Method**, **Intensive Coupling** or **Dispersed Coupling**. The tooltip has the
  values that show each one. The column appears when the profile measures the metrics of the rule, as **Design smells**
  does. The JSON and HTML exports and the Markdown summary of the CI command include them. The hot spots and the exit
  codes do not change.
- A value beyond a threshold can be accepted from the editor, without a metrics run. The quick fix **Accept ...** of the
  inspection *Stau Metro: value beyond a threshold* asks for an optional reason and writes the same entry as
  **Accept...** in the results. In the results of **Code | Inspect Code** it accepts all the problems selected with one
  reason.
- The hot spots can be written as a report of GitLab Code Quality, which GitLab shows in the merge requests. Use
  `--output <file>.codequality.json` or `--format codequality` in the CI command, or **Export Results...** in the IDE.
  The paths start at the root of the Git repository, also for a project in a subdirectory of it. The user help has a job
  for `.gitlab-ci.yml`.
- **Code | Metrics Profiles...** opens the profiles without going through **Calculate Metrics...**, and a **+** in the
  header of the tool window starts a calculation.
- **Edit Thresholds...** works for the results of a built-in profile: it saves a copy as an IDE profile and shows the
  results with it. The history of the copy starts with those results, and the earlier runs stay with the built-in
  profile. It also works with the Summary selected, on the metric of the hot spot.
- **Accept with Its Methods...**, in the menu of a class of the Summary, accepts the class and its methods beyond a
  threshold with one reason. Its dialog and the one of **Accept...** name the values, and their button is **Accept**.
- After **Create Baseline from This Run**, **Undo** in the notification gives back the acceptances there were. If
  accepted values got worse, the action asks before it accepts them as they are now.
- The help of a metric opens from the menu of a hot spot and from the quick fix **Explain ...** of the inspection. It
  also opens with a Ctrl+click (Command+click on macOS) on a value above a method or class. It shows the value of the
  element and the thresholds of its profile.
- The help of a metric links to the related ones, which open in the same window, with **Back** and **Forward**. The
  whole window works with the keyboard.
- **Charts...** is in the toolbar of the results too, with the shortcut Ctrl+Alt+Shift+9, G (Command+Option+Shift+9, G
  on macOS). The menu of a hot spot has **Charts...** and **Evolution...**, and **Export Chart...** also writes the
  chart of **Evolution...**.
- A comparison says above the tables what the results are compared with and from when, with links to show only the
  changed rows and to dismiss the comparison. What got worse is in bold, as that notice says. The times have seconds
  when both runs are of the same minute.
- While a filter hides rows, the table says how many it shows (`Rows: 5 of 340`), with the link **Show All Rows**.
- **Jump to Source** is in the menu of every row. Every disabled button of the toolbar, and **Export Chart...**, says in
  its tooltip why it is disabled.
- **Calculate Metrics**, **Metrics Profiles**, the thresholds, **Export Results** and the settings pages have a **Help**
  button, which opens their page of the user help.
- After writing an export, a snapshot or a chart, a notification says where the file is, with a link to open it or to
  show it in the file manager.
- The count of accepted hot spots in the first line of the Summary is a link that shows or hides them.
- When a CI run without a project baseline or a snapshot fails, the command says how to accept the values that the code
  already has.

### Changed

- **Some values change although your code does not.** The items below that name a metric, here and in **Fixed**, say
  which ones. After updating, a run can have new hot spots, and values accepted before may not match. Then update the
  project baseline (**Create Baseline from This Run**, or `--update-baseline` in the CI command) and write the snapshots
  again.
- Mutable Static Fields and Public Mutable State count the properties of a Kotlin companion object on the class that
  declares it, as Java does with static fields. The row of the companion object has 0. So a class can go beyond a
  threshold, and a value accepted on `Account.Companion` has to be accepted again on `Account`. The companion object of
  an interface or of an annotation class keeps its own value.
- The row of the top-level functions and properties of a Kotlin file has seven metrics that were empty, so it can now go
  beyond their thresholds: Total, Average and Maximum Cognitive Complexity, Average and Minimum Maintainability Index,
  Maximum NPath Complexity and Message Passing Coupling.
- **Excess** shows the worst metric of the element: the largest excess among its errors or, without errors, among its
  warnings. Before, an error 5% beyond its threshold could show the `+5,900%` of a warning of the same element. Now it
  shows its own `+5%`. Over a threshold of 0 it reads `15 over 0`, which was `+15`, and goes after the percentages of
  the same severity. The order of the hot spots changes for both reasons in the Summary, in every export and with
  **Worst First**.
- In the Summary, a class with a method worse than itself, or listed only for its methods, shows the icon of the worst
  one, faint, and its excess and priority, in gray. When you sort by **Excess**, the class takes the largest among its
  own and its methods', as with **Priority**. So a method far beyond a threshold is not buried in a folded class. The
  tooltip of the cell names the method, the metric and its value.
- Method Hiding Factor and Foreign Data Providers are informative: neither a high nor a low value is good by itself. A
  comparison marks their changes as neither better nor worse, unless your profile gives them a threshold.
- Average Method Size is now **Average Statements per Method**, and Maximum Method Size is **Maximum Statements per
  Method**. The metrics whose name ended in *(product code)* end in *(production code)*: Lines of Code, Source Lines
  of Code, Classes and Times Called. Several Spanish names change too. The identifiers and the abbreviations stay, so
  profiles, baselines, snapshots and the issues of other tools still match. The XML export and the rules of the issue
  exports have the new names.
- The hints above methods and classes take their thresholds from the profile of the inspection *Stau Metro: value beyond
  a threshold*, not always from the one selected in **Calculate Metrics...**. When the selected profile has no threshold
  for the metrics of the editor, as **Dependency metrics** does not, both use **Quick health check**.
- The hints appear only near a threshold or beyond it. **Only near or beyond a threshold**, a new option that is on by
  default, leaves out the methods and classes whose values are all far from their thresholds, such as those under half
  of the lowest one. Turn it off to see every hint, as before.
- A value beyond only a warning threshold is a weak warning in the editor. To give it the severity of the inspection, as
  before, turn off the new option **Report values beyond a warning threshold as weak warnings**.
- The inspection does not report the values accepted in `.idea/stau-metro-baseline.xml` until they get worse than
  accepted, as the Summary does, and the hints of **Only values beyond a threshold** leave them out. The new option
  **Report accepted values** of the inspection reports them, marked as accepted. The open files follow the acceptances
  as they change.
- In the CI command, `--compare-with <file.met>` is the new name of `--baseline`, which still works. "Baseline" now
  means only the project baseline, and a `.met` file is a snapshot. Giving both options is an error.
- What the CI command prints and its Markdown summary say *the snapshot* where they said *the baseline*, also in the
  headings and in a column, such as `### Values beyond a threshold they were not beyond in the snapshot: 3`. If a script
  looks for the old texts, change it. A run whose metrics have no thresholds ends with
  `Result: nothing to judge, as no metric of the run has thresholds (exit code 0)`, not with `Result: no value fails`.
- The first line of the Summary, which the CI command prints, reads `Hot spots: 3 of 120 elements · errors: 1`. It was
  `Elements with problems: 3 of 120 · in error: 1`. `--help` shows the options in groups, with examples, and more errors
  say what to do.
- A changed value in a comparison reads `5 → 23`, from the value before to the value now. It was `23/5`, the other way
  round.
- **Export Results...** asks first for the format and, under **Content:**, for the part to write, and then for the file.
  A name without a known extension gets that of the format chosen, not always `.csv`. **Save Snapshot...** proposes a
  name with the project, the date and the time.
- In the Summary, the first click on the header of the icon, of **Smells** or of a column with numbers puts the worst
  first. In any column, the second click reverses the order and the third one goes back to the initial order. The plugin
  remembers the sort for the next results. Until you sort the Summary or another table, the header of its elements says
  **worst first**.
- The metrics with thresholds are the first columns of a table shown for the first time with a profile. A table that you
  have already opened keeps its order: choose **Reset Layout** in the menu of a column.
- In the charts, the ranges of **Distribution** no longer start below 0 when no value is negative. **Cumulative** says
  `90% are ≤ 30`, which was `P90 30`. **Map** marks with a corner what is beyond an error threshold.
- The toolbar of the results has another order. **Create Baseline from This Run** and **Remove Acceptances of Missing
  Elements** are in the menu of its **Baseline** button, the second one disabled when the project has no accepted
  values. **Dismiss Comparison** is there only in a comparison. The title of a results tab starts with the time.
- The settings page has the option of generated code and those of Kotlin together, under **Measurement options**. It
  also has links to the options of the hints and of the inspection.
- **Cancel** in **Calculate Metrics...** leaves the selected profile and the options as they were. **Duplicate Current
  Profile** and **Export...** in **Metrics Profiles...** take the profile as it is shown, with the changes not applied
  yet. The name proposed for a copy is **Copy of ...**.
- The help of every metric is rewritten. It says first how to read the value and what to do about it, and then why it
  matters and how it is counted.
- In Spanish, percentages have a space before the sign (`33,3 %`) on the screen, in the HTML report and in the output of
  the CI command. The files for other programs do not change. A threshold can be typed with or without the sign.
- Other labels have a new name:
  - **Metrics**, the column of the Summary, was **Beyond thresholds**.
  - **Show Only Rows Beyond a Threshold** was **Show Only Rows That Exceed a Threshold**.
  - **Show only rows beyond a threshold**, in **Calculate Metrics**, was **Show only results that exceed a threshold**.
  - **Navigate with Single Click** was **Follow Selection in Editor**.
  - The inspection *Stau Metro: value beyond a threshold* was *Stau Metro: threshold exceeded*.
  - **Last selected: ...**, in that inspection, was **Last used (in Calculate Metrics)**.
  - **Calculate**, in the dialog **Calculate Metrics**, was **Analyze**, in **Specify Scope to Calculate Metrics**.
  - **Measurement options**, those that decide which files are measured, were the measurement settings.
  - **Lowest value** and **Highest value**, in the thresholds, were **Minimum** and **Maximum**.
  - The series **Total of ...** and **Average of ...** of **Evolution...** were **Sum of ...** and **Mean of ...**.
  - The profiles marked **(built-in)** were marked **(system)**.
  - In Spanish, **Correcto**, in the charts, was **Dentro**. The problems of the inspection read
    `Complejidad ciclomática 23: rebasa el umbral de error (> 20)`, without *vale*.
- The messages of the SARIF and SonarQube issues and the Markdown summary of the CI command have values with two
  decimals at most, or as many as tell a value from its threshold.

### Fixed

- In 2026.3, Stau Metro loads with the Git plugin disabled, without what needs Git: **Only files changed since** and the
  commits of the hot spots. Before, the IDE left the whole plugin out.
- What is accepted from a run of a module, a directory or the changed files is stored by the name that a run of the
  whole project gives to each element. Such a run also finds what was accepted, and what to compare with, when another
  module has an element of the same name. Before, those elements could show up again as hot spots, as new or as removed.
- The CI command with `--changed-since` ends with exit code 3 when the `--scope` has no Java or Kotlin file at all,
  instead of passing whatever changes. For a module of a Gradle build, such as `shop.app`, the message names those
  inside it that have the code, such as `shop.app.main`.
- The CI command imports a Gradle build whose root directory has only the settings file when `.idea` has only the files
  of Stau Metro, such as the project baseline. Before, it measured nothing and ended with exit code 3. If the directory
  has a Maven build too, `-Dproject.open.type=Gradle` chooses the Gradle one, as without `.idea`.
- The CI command can run again over a clean checkout on a machine that keeps the directories of the IDE, such as one of
  your own or a job that caches them. Before, the second run did not import the Gradle build and ended with exit code 3.
- The CI command ends with exit code 3 when the project has no source roots, or none of them is on disk, and the scope
  has Java or Kotlin code other than scripts, which cannot be measured. Before, a run that measured only the scripts
  could pass.
- SonarQube 10.3 to 10.7 import the `.sonar.json` export, whose rules lacked the `cleanCodeAttribute` that those
  versions require.
- **Export Results...** writes the SARIF and SonarQube issues with the same paths as the CI command, relative to the
  directory of the project, also when one of its modules is outside it.
- Java overloads that differ only after the seventh parameter, or only in the bound of a type parameter, have a row
  each. Before, one replaced the other, and accepting one accepted both: accept those values again.
- In Java, `array.length`, `array.clone()` and `int[]::new` no longer count as the use of another class. In the code
  that has them:
  - Access to Foreign Data, Foreign Data Providers, Number of Accessed Variables, Coupling Intensity, Coupling
    Dispersion, Coupling Between Objects and Dependencies go down.
  - Locality of Attribute Accesses goes up. It and Coupling Dispersion may also be left without a value.
  - Transitive Dependencies, Level Order and Adjusted Level Order may go down, also in the classes that depend on that
    code.
- For Java code, a Kotlin companion object is part of its class, as it already was for Kotlin code. Coupling Dispersion,
  Coupling Intensity, Access to Foreign Data, Foreign Data Providers, Locality of Attribute Accesses and Number of
  Accessed Variables change in the Java methods that use one. They also change in the code that uses the getters and
  setters of the objects of a Kotlin library.
- In Kotlin, a `return` inside a lambda with the label of the function leaves the function. Return Points and Essential
  Cyclomatic Complexity go up in the functions that have one.
- In Kotlin, Exceptions Caught counts once a class written in two ways, so it goes down. Assert Statements counts only
  the calls of `kotlin.assert`: it goes down where the project has an `assert` of its own, and up where the call is
  written `kotlin.assert(...)`.
- Number of Accessed Variables goes down in the Kotlin extensions that name a member of another receiver inside a lambda
  or an object.
- Times Called, also for production and for test code, counts the uses of a Java getter or setter as a Kotlin property.
  It goes up in projects with both languages.
- Async Without Await goes up: it counts an `async` followed by `join()`, `cancel()` or another call that leaves its
  result.
- Test Assertions goes up: it counts `then` of Mockito-Kotlin and `InOrder.verifyNoMoreInteractions`.
- Rethrows Without Cause counts more ways to lose the cause: a text of the exception kept in a local variable, and the
  message of its cause. It counts a thrown `error(...)` of Kotlin exactly once. It does not count a call named `format`,
  `valueOf` or `formatted` that returns an exception.
- Method Inheritance Factor and Attribute Inheritance Factor leave out what a class hides or already has from its
  superclass, so they go down. Attribute Inheritance Factor also counts the Kotlin properties that a Java class
  inherits, which can raise it.
- Method Hiding Factor and Attribute Hiding Factor change in projects with protected nested classes, whose public
  members are seen only by the package and the subclasses.
- Polymorphism Factor counts the object expressions, the local classes and the enum entries with a body of Kotlin, as it
  did the anonymous and local classes of Java.
- Class Size (Operations), Class Size (Operations and Attributes) and Operations Inherited go down in the records that
  implement an interface. They leave out the methods of the interface that the record has without writing them.
- Public Mutable State has a value in the files with a Kotlin `val` declared with `by` or `get()` and without a type. It
  failed on them.
- Maximum Cognitive Complexity has no value in a project without any method, instead of 0.
- The **Total** and **Average** rows, the HTML report and **Evolution...** do not add up the metrics of a package that
  include its subpackages, which counted the same code once for each package above it. Those cells are blank.
- In a comparison, the **Average** row is not marked as changed when no value changed. The **Changes** tab of the charts
  counts apart the elements that a run of the changed files did not measure.
- **Recalculate** and **Recalculate and Compare** save the open files first, so that a run of the changed files includes
  those just edited.
- Other minor fixes:
  - Tooltips and hints show whole the names with a `<`, such as `<init>`.
  - The help of Cognitive Complexity says how its values differ from those of SonarQube, and that of Cyclomatic
    Complexity what its number of tests covers.
  - Two buttons of the toolbar no longer have the icon of the one next to them.
  - A run without results says what to do next, and the dialog of the thresholds says at the bottom when a threshold you
    cannot see is wrong.

## [0.1.6] - 2026-12-22

### Changed

- The CI command `stau-metro` ends with exit code 3 when the profile has a threshold that is not a number nor `off`, or
  an `enabled` that is not `true` nor `false`, such as `errorAbove="20,5"`: it took the threshold of the catalog, or left
  the metric out, and could pass. It also says on the standard error which metrics and attributes of the profile it does
  not know.
- **Create Baseline from This Run** is not available for a run of the changed files, as `--update-baseline` already was
  not with `--changed-since`: it replaced or removed what was accepted of the packages, modules and project with the
  values of those files only.
- The SARIF export also writes the fingerprint that GitHub code scanning matches its alerts by, made from the metric and
  the element, so that an alert stays the same, and dismissed if it was, while the code around it changes. The first
  upload with this version closes the alerts that there were and opens them again as new ones: dismiss again those that
  you had dismissed. The upload action now warns about each hot spot that the fingerprint is not the one it computes;
  the upload is right.

### Fixed

- A run of the CI command over part of the project, with `--changed-since` or `--scope`, matches the baseline and the
  accepted hot spots for a class whose name another module or source root has too, instead of failing with values that
  were already there.
- Creating an object in Kotlin by the name of a type alias, such as `IllegalStateException()` or `ArrayList()`, counts
  as the creation it is in Message passing coupling, Response for class and the Halstead metrics.
- The metrics shown above classes and methods in the editor follow a change of the thresholds, the profile, the language
  or the measurement settings at once, not after the next edit.
- An `--output` of the CI command that is also the file of `--baseline` or `--profile`, or of another `--output`, is an
  error: it replaced that file, and the next run passed against its own values.
- The project profiles and the accepted hot spots that cannot be read, such as a profile with a name that is not valid,
  stay in their file of `.idea` when another one changes, instead of being removed. A file in the format of a newer
  version is not changed: the actions that would do it are disabled or say why, and `--update-baseline` ends with exit
  code 3.
- Saving or deleting a profile of the IDE no longer replaces or deletes the file of another one, or one that cannot be
  read, when the files were renamed or edited by hand.
- A Kotlin `companion object` is part of its class in Coupling factor, Abstractness and Distance from the main sequence,
  as it already was in Number of dependencies: it counted as one more concrete class, which lowered Coupling factor and
  Abstractness.
- In Kotlin, calling a function that has the name of a parameter or a local variable in scope, or calling one as an
  infix function (`a add b`), links the methods in Lack of cohesion of methods, TCC, LCC and LCOM-HS; and the first one
  counts in Coupling intensity and dispersion, and not as an access to the variable.
- A method or field with package access of a superclass of another package is not inherited: Class size (operations),
  Class size (operations and attributes), Operations inherited, and Method and Attribute inheritance factor counted it.
- A hot spot with an accepted value is marked as worse than the snapshot when another of its metrics goes beyond a
  threshold, or when the accepted one gets worse than what was accepted.
- In Java, a labelled `break` out of a `switch` counts in Number of branch statements and in the quality criteria
  profiles, `a == null == b` is one null check and not two, a constant cast such as `(byte) 1` is a single operand of the
  Halstead metrics, and a cast to a type other than a primitive one or `String` is not a constant in Number of
  expressions.
- The test methods of a module do not include those of the classes declared inside a method, as those of the package and
  the project already did not, and a method without a return type, in code being written, is not a query of its
  interface.
- Constants defined from one another in long chains do not slow down nor cut short the Halstead metrics and Number of
  expressions, and the long `else if` chains, the cohesion metrics and the inheritor searches are measured with less
  work.
- The help of the profiles of complexity, class count, JUnit tests and Javadoc coverage names the metrics that they
  have, and that of Number of dependencies says that the classes of a `permits` clause count, as they do.
- In Kotlin, a `set` with an expression body (`set(value) = update(value)`) has one return point and not two, and a call
  that leaves out a required parameter written after a `vararg` is not taken for recursion in Cognitive complexity.
- The initializer of an explicit backing field of Kotlin (`field = MutableStateFlow(0)`) is part of the initialization
  of its class (`<init>`), and a destructuring declaration at the top level of a script (`val (a, b) = load()`) is part
  of its code: no row had them.
- The CI command does not hang, nor changes its exit code, when the project does not close: it waits a minute at most.
- The CI command ends with an error when the project argument is empty, as an unset variable leaves it, instead of
  measuring the current directory.
- The page of the settings of the project follows the changes of its file after **Apply** too.
- A comparison with a run of the files changed since a reference with a colon, such as a date, does not warn of another
  scope.
- The XML export replaces the characters that XML does not allow, so that the file can always be read.
- The logarithmic axes of the charts show whole numbers only when the values are.
- The map of the charts counts the lines again after a failure when it is built again, **Export Chart** is not available
  when there is no map to export, the exported image does not cut its texts when the IDE is zoomed, and a triple click
  zooms once.
- An NPath complexity beyond its maximum is `>10⁹`, without a difference, in the Cumulative and Changes charts too.
- The Project view does not show the marks of an older run when the last one has no hot spots.
- **Recalculate** and **Recalculate and Compare** keep the results shown, and say why, when the new run has nothing to
  show.
- The items of the menu of a column, and **Show in Table** in the Summary, act on the column or the hot spot they were
  opened on, also when the table changes meanwhile: they acted on another one, or failed.
- Each results tab keeps its own sort when it is updated, also when another tab of the same profile was sorted by
  another column.
- The Total and Average rows come back when a filter that left no rows is cleared.
- The rows of the results tables have their height when the theme of the IDE was changed with the **Stau Metro** tool
  window closed: they were too low, one against the next, until the next calculation.
- **Charts** and **Evolution** do not open for a results tab that was closed meanwhile.
- **Next Hot Spot** goes on from the hot spot selected with a click, also after it leaves the list.
- The link to all the levels and the columns of the Summary follow a change of the language of the plugin.
- The notice of **Create Baseline from This Run**, and other texts with a number, are in the singular for one.
- Typing in the editor does not start again the update of the results shown, and the results table and the thresholds
  dialog do not work out their totals and extremes at each paint.

## [0.1.5] - 2026-12-19

### Added

- **Remove Acceptances of Missing Elements**, and `--prune-baseline` with `--update-baseline`, take out of
  `.idea/stau-metro-baseline.xml` the acceptances of elements that a run of the whole project no longer finds.
- `--timeout <minutes>` sets how long the CI command `stau-metro` waits for the project to open, import its build and
  index.
- `--changed-since <ref>` makes the CI command measure only the files changed since a branch, tag or commit, such as
  `origin/main`, and those not committed, as **Only files changed since** does in the IDE, within `--scope` if given:
  a pull request is judged by what it changes. Only methods, classes and interfaces fail, as the values of packages,
  modules and the project cover only the changed files. A change without a Java or Kotlin file ends with exit code 0, a
  shallow clone without the branch or the history it needs with exit code 3 and a hint to fetch it (`fetch-depth: 0`),
  and with `--baseline` the elements the run did not measure are not taken as gone.
- **Next Hot Spot** and **Previous Hot Spot** (the chord Ctrl+Alt+Shift+9 and then `N` or `Shift+N`, also in Find
  Action) open the hot spots of the Summary one after another, in the order it lists them and with the level chosen,
  and select each one there. The **Next Occurrence** and **Previous Occurrence** of the IDE do the same while the
  Summary is the selected tab of the results, also from the editor when Stau Metro is the last tool window used.
- **Copy as Markdown** in the menu of the rows of a results table and of the Summary puts the selected rows in the
  clipboard as a Markdown table, to paste in a pull request, an issue or any other Markdown document: the visible
  columns with the values as the table shows them, and a value beyond a threshold marked with ⚠️ or ⛔. The Summary
  puts its global line above the table, and **Copy All as Markdown** copies every hot spot of the Summary, the methods
  of a collapsed class included.
- **Mark hot spots in the Project view**, an option of **Settings | Tools | Stau Metro**, off by default: after the
  name of each file, folder, package and module, the Project view shows how many hot spots the last metrics run found
  in it, in red when one of them is an error. Only the last run counts, so a run on a single file replaces the marks.
  Accepting a hot spot takes it away from the count.
- Five method metrics of Lanza and Marinescu, for Java and Kotlin: Coupling intensity (CINT) and Coupling dispersion
  (CDISP), the operations of other classes that a method calls and how spread they are; Number of accessed variables
  (NOAV); and Locality of attribute accesses (LAA) and Foreign data providers (FDP), which tell whether a method uses
  the data of its own class or that of a few others. A new prebuilt profile, **Design smells** (`design-smells`, also
  for `--profile` in the CI command), gathers them with the metrics of God Class, and its help gives the rules that
  combine their thresholds to find God Classes, Feature Envy, Brain Methods and intensive or dispersed coupling.
- When the results are compared with a snapshot or an earlier run, **Show Only Changed Rows** in the toolbar hides the
  rows whose values did not change, together with **Show Only Rows That Exceed a Threshold** and the filter by name; a
  change in a hidden column counts, and a metric with values in only one of the runs, such as one turned on since,
  does not, although its cells are coloured. **Sort by Change** and **Sort by Relative Change** in the menu of a metric
  column put first the rows that got worse the most, by the direction of the metric or else of its thresholds; new and
  removed rows go last. The tooltip of a changed value gives the change, as `+3 (+25%)`, and an export of the rows
  shown, **Copy** and **Copy as Markdown** take only the rows shown.
- **Share the measurement options with the project**, on the new page **Settings | Tools | Stau Metro | Project**,
  keeps the options of generated code, Kotlin scripts, Gradle scripts and the Kotlin of other platforms in
  `.idea/stau-metro-run.xml`, which goes before the options of each IDE: committed, everyone who opens the project and
  the CI command measure the same files. The file is written only when those options change, a file written by a newer
  version is kept as it is, and the CI command says which options it used.
- `--fail-on-incomplete` makes the CI command end with the new exit code 4 when a metric failed or is partial in the
  run, as the Summary lists them, instead of passing without having measured everything; values that fail the
  thresholds or the baseline still give 1 or 2 first.
- Three Kotlin metrics of risky uses of coroutines, per method, class, package, module and project, in the **Kotlin
  idioms** profile: GlobalScope uses (`launch`, `async` or `produce` on `GlobalScope`), Production runBlocking calls
  (`runBlocking` outside test sources and a top-level `main`) and Async without await (an `async` whose result the
  function discards or keeps in a variable that it never awaits nor hands on). Each use makes its method and class a
  hot spot.
- The CI command writes the JSON export of the IDE, with the tables and the Summary, with `--output metrics.json`
  (`.sonar.json` is still the SonarQube issues), and a summary in Markdown with `--output summary.md`, to add to the
  summary of a GitHub Actions job or post on the pull request: the global line of the Summary, the failing values
  worst first with their file and line, new and worsened ones apart with `--baseline`, the accepted ones counted, and
  whether the run measured only the changed files. In GitHub Actions, the summary in Markdown links each file and line
  to the commit measured. The summary is in English whatever the language of the IDE.
- Design metrics for Java and Kotlin. Manual type dispatch counts the `instanceof` and `is` tests and the type patterns
  of `switch` and `when`, leaving out those over a sealed hierarchy of the project and those in `equals`. Mutable field
  ratio gives the share of instance fields that are not `final` (`var` in Kotlin) of a class, package, module and the
  project, and Mutable static fields counts the static fields that are not `final`. The **Design smells** profile
  gains them. Empty catch blocks, Log-only catch blocks and Rethrows without cause count the `catch` blocks that
  swallow an exception and the exceptions thrown from a `catch` that lose the one caught, for methods and classes, in
  a new prebuilt profile, **Exception handling** (`exception-handling`, also for `--profile` in the CI command).
- `--update-baseline` makes the CI command write the accepted hot spots of `.idea/stau-metro-baseline.xml` from its
  run, the same file that **Create Baseline from This Run** writes in the IDE, instead of judging the values: it ends
  with exit code 0 once the file is written and 3 if it cannot be. Run it on your machine or in a manual job, with the
  profile of the CI, to adopt the gate on an existing project or after changing thresholds, and review the change of
  the file in a pull request.
- Three more Kotlin metrics in the **Kotlin idioms** profile: Nested implicit it, per method (lambdas whose implicit
  `it` hides that of a lambda around them), Public mutable state, per class, package, module and project (public `var`
  properties and public properties of a mutable collection type, not those with a `private set`), and When
  expressions over type, per sealed or enum class and interface (the `when` expressions of the analysed Kotlin code
  that go through its cases, the places to visit when a case is added).

### Changed

- In Kotlin, the return points take a `when` without `else` over an enum, a sealed type or a `Boolean` with a branch
  for each as exhaustive, as the cyclomatic and NPath complexity already did: when every branch of such a `when`
  returns or throws, the end of a function without a value is not reached and is no longer a return point, as in a
  Java method that ends with a switch over a sealed type. **Values change**: such a function goes down by 1. Compared
  with a run or a baseline of an earlier version, those functions show as changed with the same code.
- Sorting a large results table by a column or by **Worst First**, and typing in its **Filter by name** field, no
  longer freezes the IDE: the rows are worked out in the background, under the "Updating the results..." state, and the
  filter waits until you pause typing.
- A new run or an update of a large results table with text in **Filter by name**, hiding the sort column and
  **Reset Layout** no longer freeze the IDE, and the "Updating the results..." state no longer covers the filter field
  or flashes on short updates.
- Snapshots, those of the history of runs included, are written and read without holding the whole file in memory,
  and **Evolution...** reads only the column it shows from each earlier run: on large projects they take far less
  memory, and **Evolution...** opens sooner. The format of the files does not change: earlier versions read the new
  ones, and the other way round.
- The design complexity counts a `case` of a `switch` or an entry of a `when` whose branch has a call in the condition
  of an `if` or a loop inside it, as it already did for the branch of an `if`. **Values change**: the design complexity
  of a method with such a `case` or entry may go up, and with it the totals, so compared with a run or a baseline of
  an earlier version those methods show as worse with the same code.
- **Faster**: the footer of the results tables, which no longer counts the elements of the whole run each time it is
  painted, and the export of hot spots to SARIF and SonarQube, which no longer reads the whole file for each issue, on
  large projects; the NPath complexity of a Java method or a Kotlin function with a very large `switch` or `when`, or a
  very long chain of `&&` or `||`, as a generated lexer has, which is calculated in a fraction of the time; and the
  cohesion metrics (TCC, LCC, LCOM-HS and LCOM4) of a Java class, which share one analysis of its methods instead of
  repeating it. The values do not change.
- The CI command `stau-metro` waits at most 30 minutes for the project to open, import its build and index, and then
  ends with exit code 3 and says what it was waiting for, instead of holding the job until the CI service times it out.
- The CSV and XML exports end every line with a line feed on every system, as the HTML, JSON, SARIF and SonarQube
  ones already did, instead of the line separator of the system: on Windows the files had `\r\n`, so a report that is
  versioned or compared in CI changed with the runner. Files exported on Windows by an earlier version differ from the
  new ones in those line ends only.

### Fixed

- The IDE no longer freezes when the first metrics run of a project that already has accepted hot spots in
  `.idea/stau-metro-baseline.xml` finishes: the results were told of the acceptances while these were still being
  read, and waited for them forever. The CI command was not affected.
- The **Calculate Metrics...** dialog grows when a profile with a longer description is chosen, instead of scrolling
  its content and leaving **Only files changed since** and **Show only results that exceed a threshold** out of view,
  and gets lower again with a shorter one, instead of leaving a gap above the list of profiles. Nor is there a gap under
  the description any longer: its height is that of its text in the width the dialog shows it in.
- The **Metrics Profiles** dialog shows the value of each threshold next to its mode at the size it opens with, also in
  Spanish: the values were out of view until the dialog was made wider.
- In the IDE, comparing a run of **Only files changed since** with an earlier run no longer counts the hot spots of
  the files it did not measure, or those of packages, file types, modules and the project, as no longer hot spots.
- In the IDE, comparing a run of **Only files changed since** with an earlier run no longer shows the methods, classes
  and interfaces of the files it did not measure as removed rows, nor keeps them with **Show Only Changed Rows**. One
  gone from a class it measured still shows as removed; a removed top-level class and the elements of a deleted file
  are left out.
- When either run compared is of **Only files changed since**, packages, file types, modules and the project are no
  longer counted as no longer hot spots nor marked as new or worse, and the CI command no longer fails them against
  such a baseline, which it now says is partial. Their tables show the values of the run alone: no row is marked as
  changed, new or removed or kept with **Show Only Changed Rows**, the Total and Average rows are not compared, and
  the charts offer no **Changes** tab for them.
- Compare with Snapshot and the CI command no longer warn of another scope when a run of **Only files changed since**
  is compared with a run of the same changed files or of the scope they changed within.
- Comparing with a snapshot or an earlier run of **Only files changed since**, as **Compare with Previous Run** does in
  a series of such runs, no longer marks the hot spots and rows of the files it did not measure as new, keeps them with
  **Show Only Changed Rows** or counts them as added in the **Changes** tab of the charts: they are not compared, while
  those added to a class it measured are still new. The Total and Average rows show the values of the run without a
  change from those of only some files. A notice above the results, whatever tab is selected, and Compare with
  Snapshot say that the snapshot covers only the files changed since its reference, instead of warning of another
  scope, as the notice says of a run of such files that its packages, modules and project cover only them. With such
  a `--baseline`, the CI command judges the elements of the files it did not measure by the thresholds alone, as
  without a baseline, and fails them with exit code 1 instead of 2.
- The CI command no longer walks every directory of the project before opening it, which took long in large
  repositories: only those that the file caches of an earlier start of the IDE know, never `.git`, `.gradle` or
  `node_modules`; the rest is read from disk when it is needed.
- When a build cannot be imported for a reason without a message, the CI command no longer says "null".
- The Summary keeps its scroll position when it refreshes, for example after **Accept...** or **Remove Acceptance** of a
  hot spot, instead of going back to the top of the list.
- Cancelling the **Calculate Metrics...** dialog no longer keeps the project in memory after it is closed, until the
  dialog is opened again.
- **Repeat Last Calculation**, **Recalculate** and **Recalculate and Compare** are disabled while their scope is still
  being calculated, and if one is run all the same it calculates nothing and says so: running one of them twice
  started two calculations of the same scope at once, which could fail or leave files unmeasured.
- The Number of times called metrics take far less memory when many methods override one that is called often, such
  as the implementations of a widely used interface.
- **Only files changed since** now says why it cannot list the files when the branch or commit has no history in common
  with the current one, as a `gh-pages` branch or a shallow clone (`git clone --depth`) that lacks the history, and in a
  shallow clone suggests `git fetch --unshallow`, or says that a branch missing from it has to be fetched, instead of
  showing the error text of Git.
- In Kotlin, the editor hints no longer show on a class the values of the method metrics (`v(G)`, `CogC`...) of its
  initialization when the class metrics are off, and the problem of the **Stau Metro: threshold exceeded** inspection
  for that initialization says that it is the initialization of the class that goes beyond the threshold.
- When a metric failed at the end of a calculation, a class or method with the same name in two modules or source
  roots could get, from the metrics that ended after it, a third row named without its module or source root, as
  `com.acme.Util` next to `com.acme.Util [app]` and `com.acme.Util [lib]`.
- A metric that fails for a moment in the editor, for example while the IDE is indexing, no longer stays without hint
  or problem until you edit the file: it is calculated again in the next pass.
- The editor no longer measures the decompiled file of a Kotlin library class, which got meaningless hints.
- **Export Chart** encodes and writes the image in the background instead of freezing the IDE, and the files that
  **Export Chart**, **Export Results**, **Save Snapshot** and the export of a profile write show up in the Project
  view as soon as they are written, a file that is replaced included, which an editor that has it open now reloads.
- The widths of the results columns follow a change of the IDE scale (**Settings | Appearance | Zoom** or the system
  scale, or another screen), so a column keeps its size on screen instead of getting too narrow or too wide. The widths
  you saved before do not change.
- **Compare with Previous Run** and **Compare with Snapshot...** no longer show their comparison on other results when
  **Recalculate** or **Recalculate and Compare** shows a new run while they read the file, nor on a closed tab; and
  closing a results tab stops the work of updating it, also with the run of a **Recalculate** that ends later, which is
  still kept in the history of runs.
- A Kotlin file on which the compiler fails no longer leaves Extensions Received (ExtRecv) of classes and interfaces
  without values for the whole run: that file counts nothing and the others keep their counts.
- Sorting the Summary, or expanding and collapsing its classes (also with **Expand All** and **Collapse All**), keeps
  the selected hot spot in view when it was in view.
- The **Metrics Profiles** dialog can be made narrower again: the list of profiles was as wide as the longest question
  of a prebuilt profile and kept the dialog wider than the size it opens at.
- The **Calculate Metrics...** dialog no longer gets wider with the longest question of a prebuilt profile, which made
  it wider in Spanish than in English, nor cuts its list of profiles, **Metrics Profiles...** and the description of the
  profile on the right when it is made narrower: the list takes the width there is, cutting the profile chosen when it
  does not fit, and its popup still shows each profile whole.

## [0.1.4] - 2026-12-11

### Changed

- Stau Metro needs IntelliJ IDEA 2026.2.1 or later, or another IDE of build 262.9437 or later: in 2026.2 and 2026.2.0.1
  the Kotlin plugin lacks part of the API that the Kotlin metrics use, and measuring a Kotlin file failed there.
- In Java, the cyclomatic complexity no longer counts the last `case` group, if it has no guard, of a `switch` without
  `default` that the compiler requires to be exhaustive, such as a switch expression over an enum or a switch over a
  sealed type, nor a group with an unconditional pattern such as `case Object o`: that group is the `default`, as the
  last entry of an exhaustive `when` is the `else` in Kotlin. **Values change**: a method goes down by 1 for each such
  switch, as may its essential and design complexity, and with it the WMC and average and maximum operation complexity
  of its class, the Quality Criteria Profile metrics and the totals and averages, while its maintainability index goes
  up a little. Compared with a run or a baseline of an earlier version, those methods show as improved with the same
  code.

### Fixed

- In **Metrics Profiles**, the tree of metrics keeps its width: the sentence that stands in the place of the threshold
  preview, "No results to preview on: …", was on one line and squeezed the tree to a sliver. It now wraps, as do the
  lines above the charts, so the keyboard help of **Map** no longer widens the charts window.
- In **Evolution...**, the y axis of the series of an element gives the abbreviation of the metric and the name of the
  element without its package (`WMC of IteratorUtils`): the qualified name did not fit and was cut at both ends.
- **Export Results...** with **Only the rows shown** writes the rows each table shows, also when a tab has text in its
  **Filter by name** field; it wrote every row that the name filter hid. While the tables wait for an update, the
  export writes the results they still show.
- In **Metrics Profiles**, deleting a profile in which an invalid threshold was typed no longer leaves **OK** and
  **Apply** blocked by "The custom threshold of ... is not valid".
- On macOS, **Export Chart...** keeps the format of the name typed (`cc.svg` was written as a PNG named
  `cc.svg.png`) and asks before replacing a file of that name, as **Export Results...** does, and the save dialog
  opens in the project directory.
- The SARIF and SonarQube exports and the Summary of the other exports leave out the hot spots accepted in the
  baseline, in the IDE and in the CI command, so GitHub code scanning no longer opens an alert for each of them.
- The CI command finds a project profile of `.idea/stau-metro-profiles.xml` by its name (`--profile Team`), before
  an IDE profile of the same name.
- A run that measures no Java or Kotlin file, as **Only files changed since** a branch when only a `README.md` changed,
  opens no empty tab and stays out of the history, and the CI command ends with exit code 3 for it.
- A run with **Include test sources** unchecked is no longer of the same scope as one with the test sources: its
  name says "without test sources", **Compare with Previous Run** and **Evolution...** do not mix the two, and the CI
  command warns when its `--baseline` is a snapshot without them, whose test methods all count as new.
- **Only files changed since** a branch, within a module or a directory, also measures the files created there since
  the previous run when you **Recalculate** or **Repeat Last Calculation**.
- The **Packages** metric of the project counts the packages of Kotlin files too, so it matches the rows of the package
  table in Kotlin and mixed projects.
- In Kotlin, the ATFD (access to foreign data) of the `<init>` row of a class counts only the foreign data that its
  constructor, `init` blocks and property initializers use, no longer that of its functions, accessors, nested classes
  and companion object.
- The **Exported Packages Ratio** of a module no longer passes 100 % when the descriptor exports packages that the run
  does not measure, as with a partial scope or an excluded generated package.
- In Java, a `switch` statement over a type that does not resolve, such as an enum of a library missing from the
  classpath, is no longer taken as exhaustive: its NPath complexity counts the path that leaves it, and a `void`
  method that ends with it counts its implicit return among its return points.
- The total, average and maximum cognitive complexity of a package, module or project no longer fail with an IDE
  error when a field initializer holds a very long chain of calls.
- The CI command measures the project as it is on disk: with a configuration directory that an earlier run of the
  IDE had used, it measured the files as that run saw them, without those created or changed since.
- The transitive dependency and dependent counts take far less memory on large projects, which could run out of it.
- With two results tabs of the same profile, hiding or showing a column, moving it, changing its width or
  **Reset Layout** in one tab does the same in the other, and **Hide Column** and the **Columns** menu of each tab
  match the columns it shows (after hiding a column in one tab, **Hide Column** did nothing in the other).

## [0.1.3] - 2026-12-06

### Fixed

- Opening the **Code** menu or the context menu of the Project view no longer reports an "IDE error occurred" that
  blames Stau Metro.
- In Spanish, the texts of importing and exporting a profile show their accents and quotes.
- In a comparison, a cell that changed has the background of an added, modified or deleted line over the whole cell.
- On macOS, **Export Results...** keeps the format of the name typed (`report.sarif` was written as a CSV named
  `report.sarif.csv`), and the save dialog opens in the project directory.
- With the plugin and the IDE in different languages, the scope section of **Calculate Metrics...** and the text of
  empty tables are in the language of the plugin.
- Minor UI fixes: the series of **Evolution...** no longer repeat a word ("Total Total..."), the **Metrics Profiles**
  title and **Add** menu headers read whole, the notes of the settings page wrap, the threshold labels of the small
  histogram no longer overlap, and the results tabs no longer overlap after switching the plugin language.

## [0.1.2] - 2026-12-05

### Added

- **History of runs**: every run is kept as a snapshot (the last 20 by default, set in the settings).
  **Compare with Previous Run** needs no file, and **Evolution...** charts a metric over the runs.
- **Accepted hot spots and baselines**: accept a hot spot, or every hot spot of a run, so that the Summary shows only
  what is new or worse. They are kept in `.idea/stau-metro-baseline.xml`, to share through version control.
- **Headless command for CI**: `idea.sh stau-metro <project>` calculates the metrics, writes a report and fails the
  build on the thresholds or a baseline. See *Use in CI* in the README.
- **New export formats**: JSON, a self-contained HTML report, and the hot spots as SARIF (GitHub code scanning) or
  SonarQube external issues. An export can be limited to the rows shown or to the Summary.
- **CSV for Excel**: choice of separator, optional BOM, and a second header line with the id of each metric.
- **Metrics in the editor**: hints with the complexity above each method and class, and the inspection
  *Stau Metro: threshold exceeded* in the editor, the Problems view and **Inspect Code**.
- **Project profiles**: a profile can live in `.idea/stau-metro-profiles.xml`, shared with the team and CI, and any
  profile can be exported to a file and imported.
- **Changed files only**: measure the files changed since a branch or a commit, in Git projects.
  **Repeat Last Calculation** runs again without the dialog.
- **New metrics**: Maintainability Index, NPath, cognitive complexity per class, package, module and project, cohesion
  (TCC, LCC, LCOM-HS), ATFD and WOC, `module-info` metrics, and coupling variants that include tests.
- **Kotlin**: a **Kotlin idioms** profile (`!!`, `?.`, `?:`, scope functions, lambdas, `suspend`, extensions), a row
  for the class of a file's top-level functions (`p.UtilsKt`), and optional `.kts` scripts and multiplatform sources.
- **Modern tests**: JUnit 5 nested and dynamic tests, Kotest and Spek specs, and the assertions of AssertJ, Truth,
  Hamcrest, Mockito `verify` and Kotest.
- **Results tables**: filter by name, hide and show columns, reset the layout, and copy the selected rows.
- **Charts**: export to PNG or SVG, logarithmic scale, switching the metric without closing, and a keyboard-driven map.
- **Threshold editor**: a histogram that previews the thresholds on the whole run, a filter of the metrics and
  **Reset All**.
- **Easier to reach**: the tool window is there from the start, **Calculate Metrics...** is in the Project view, and
  shortcuts use the chord Ctrl+Alt+Shift+9 (Cmd+Option+Shift+9 on macOS) followed by a letter.
- Minor additions: an option to measure generated code, a format version in snapshot files, installation steps in the
  README, a contribution guide and continuous integration on GitHub Actions.

### Changed

- **Generated code is left out** of the metrics: generated source roots and classes annotated with `@Generated`.
- **Test classes are no longer dependents** of production code, so the dependents and CBO of classes used from tests
  go down.
- **Kotlin**: a `companion object` is part of its class for coupling, dependencies and cohesion; a labelled `return`
  no longer adds cognitive complexity; and an exhaustive `when` without `else` counts one decision less.
- **One plugin** for IntelliJ IDEA 2026.2 and later, instead of one per version line.
- **Faster**: the dependency map, the leaf class checks and the charts dialog, which builds each tab when first shown.
- Minor changes: IDE profiles are marked "(IDE)" instead of "(user)"; the XML export has an XML declaration and metric
  ids; CSV headers of ratios end in "(fraction)"; comparing with a snapshot warns about values it could not read; and
  the help of Cognitive Complexity explains how it differs from SonarQube.

### Fixed

- **Lines of code** of a class are no longer zero or negative when nested declarations share a line, in Java and
  Kotlin.
- **Kotlin code outside functions** is measured: constructors, `init` blocks and property initializers make an
  `<init>` row.
- **Elements with the same name** in different modules or source roots no longer share a row; each is named after its
  module, as in `com.acme.Util [app]`.
- **The plugin loads in Android Studio** and with the Charts plugin disabled: the charts are optional.
- **Comparisons** recognise the scope of a snapshot whatever the language of the IDE, mark new and removed elements
  with `+` and `−`, and drop only the malformed values of a snapshot.
- **Threshold editor**: it refuses thresholds that would flag every value, accepts `.` and `,` as decimal separator,
  and its histogram is drawn on IntelliJ IDEA 2026.3.
- **Sorting** with many selected rows no longer freezes the IDE, and the progress bar of a calculation reaches 100%.
- **More accurate metrics**: JUnit 5 parameterized and other test annotations, packages declared apart from their
  directory, sealed `permits`, TODOs of nested classes, methods of anonymous classes, enums and records as root
  classes, Halstead operands, and Times Called with cyclic hierarchies.
- **More accurate Kotlin metrics**: `field` in accessors, `@param` on constructor properties, extension receivers and
  context parameters as parameters, and `?.` and spread as Halstead operators.
- Minor UI fixes: column layout kept with the warnings filter, totals of the whole run in the footer, toolbar buttons
  that follow a language change, Explain This Metric while comparing, histogram axes and last bar, method map boxes,
  escaped names in warnings, and consistent Spanish texts.
- Other minor fixes: saving a profile through a symbolic link, exporting to a bare file name, a user profile named like
  a prebuilt one, own limits that contradict inherited ones, and threading errors in the IDE log.

## [0.1.1] - 2026-12-01

### Changed

- The plugin has its own icon, a gauge, in place of the platform template one.

## [0.1.0] - 2026-11-28

### Added

- First release: **Code | Calculate Metrics...** measures a Java or Kotlin (JVM) project, or a chosen scope.
- Metrics for methods, classes, interfaces, packages, modules and the project: size, complexity, coupling,
  cohesion, inheritance and documentation.
- A Summary tab with the hot spots, the elements that go beyond a threshold, worst first.
- Reference thresholds from a metrics catalog, and profiles to inherit, customize or switch them off per metric.
- Charts: distribution, cumulative distribution, concentration, changes since a snapshot, and a map of the code.
- Export of the results to CSV and XML.
- Help texts for every metric, in English and Spanish.

[Unreleased]: https://github.com/software-tau/metro/compare/release/0.1.6...HEAD
[0.1.6]: https://github.com/software-tau/metro/compare/release/0.1.5...release/0.1.6
[0.1.5]: https://github.com/software-tau/metro/compare/release/0.1.4...release/0.1.5
[0.1.4]: https://github.com/software-tau/metro/compare/release/0.1.3...release/0.1.4
[0.1.3]: https://github.com/software-tau/metro/compare/release/0.1.2...release/0.1.3
[0.1.2]: https://github.com/software-tau/metro/compare/release/0.1.1...release/0.1.2
[0.1.1]: https://github.com/software-tau/metro/compare/release/0.1.0...release/0.1.1
[0.1.0]: https://github.com/software-tau/metro/commits/release/0.1.0
