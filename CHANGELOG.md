# Changelog

## [Unreleased]

### Added

### Changed

### Fixed

- In a comparison, a cell that changed has the background of the added, modified or deleted lines of the editor
  colour scheme, over the whole cell. The colour was set on the text only, where it was never painted, so the
  changes showed only by their `n/m`, `+` and `−`. A selected cell keeps the colours of the selection.
- The series of **Evolution...** are named **Sum of** and **Mean of** the metric (**Suma de** and **Promedio de** in
  Spanish). They were **Total** and **Average** followed by the name of the metric, which repeated the word for a
  metric such as Total Cognitive Complexity.
- The dialog of the profiles is titled **Metrics Profiles**, without the ellipsis of the button that opens it, and
  the headers of its **Add** menu, **IDE (Only for You)** and **Project (Shared in .idea)**, are short enough to be
  read whole.
- With the plugin in one language and the IDE in another, the scope section of the **Calculate Metrics...** dialog
  and the text of an empty table or tree are whole in the language of the plugin: they were "Proyecto Scope" and
  "Nothing to show" with the plugin in Spanish and the IDE in English.
- The notes under the options of **Settings | Tools | Stau Metro** are wrapped. Each was a single line, and the
  longest made the page wider than the dialog, with a horizontal scroll bar and their end out of sight.
- On macOS, **Export Results...** writes `report.sarif` or `report.json` when that is the name typed: the save
  panel adds `.csv` to it, and the file was written as `report.sarif.csv`, in CSV, without a word. The save dialog
  now opens in the directory of the project and offers a name after it, such as `my-project-metrics.csv`.
- In the small histogram of the threshold editor the labels of the thresholds are a row of text apart, above the
  tallest bar. They were drawn one over another, and over the lines.

## [0.1.2] - 2026-12-05

### Added

- A history of the runs of each project: every run that finishes is saved as a snapshot in the system directory of
  the IDE, never in the project, and the oldest are deleted beyond a limit. **Settings | Tools | Stau Metro** turns
  it off and sets the limit (on, 20 runs, by default). **Compare with Previous Run** in the toolbar of the results
  (the chord Ctrl+Alt+Shift+9 and then `P`, and Find Action) compares the results with the latest earlier run of the
  same scope and profile, with no file to choose. **Evolution...** in the menu of a metric column charts the column
  over those runs and the one shown: its total, its mean, or the value of the selected row. Like the other charts it
  needs the charts module of IntelliJ IDEA. Snapshots now also keep a stable key of their profile, which earlier
  versions ignore.
- Accepted hot spots and a baseline, so that on an existing project the Summary shows only what is new or worse.
  **Accept...** in the context menu of a hot spot of the Summary, or of a cell of a results table (the value of its
  column, or every value of the row on the name column), accepts the values beyond a threshold as they are, with an
  optional reason; **Remove Acceptance** undoes it. **Create Baseline from This Run** in the toolbar of the results
  accepts every value beyond a threshold of the run and drops the acceptances of the elements it measured that are
  within the thresholds now. The Summary and **Show Only Rows That Exceed a Threshold** hide what is accepted, and say
  how many; **Show Accepted Hot Spots** shows it again, marked as accepted. A value worse than accepted (above it for an
  "above" threshold, below it for a "below" one) is a hot spot again, and its explanation gives the value accepted.
  The acceptances are stored in `.idea/stau-metro-baseline.xml`, sorted by element and metric, to be shared through
  version control, and the headless command respects them. An element is matched by the key of its row, so a renamed
  or moved one shows up again. The cells of the tables and the exports are unchanged.
- Export of the hot spots as issues: SARIF 2.1.0 (`.sarif`), for GitHub code scanning and the SARIF viewers, and the
  generic format of external issues of SonarQube (`.sonar.json`, or a `.json` file for which the export dialog is told
  so), for `sonar.externalIssuesReportPaths`. Each metric of a hot spot is an issue whose rule is the metric, with its
  stable id and its name and summary in English, whatever the language of the IDE; its level is warning or error (in
  SonarQube, the severity of the rule: high when one of its issues is an error); its message has the value and the
  threshold; and its place is the file, relative to the project directory (SARIF: base `%SRCROOT%`), and the lines of
  the method, class or interface. The hot spots of packages, modules, file types and the project have no file and are
  left out. Both are in **Export Results...** and in the headless command (`--output metrics.sarif`,
  `--output metrics.sonar.json`, `--format sarif`, `--format sonar`). The README has a GitHub Actions job that uploads
  the SARIF file to code scanning; the formats are described in `docs/issues-export.md`.
- Export of the results to JSON, for scripts: a `format` member with the name and the version of the layout, the run
  (project, scope, profile, date, plugin version and the metrics that are partial or failed), every metric with its
  stable id, level and the thresholds applied, every value as a plain number with its severity, and the hot spots. It
  does not depend on the language of the IDE. The layout is in `docs/json-export.md`.
- The export asks what to write, in CSV, XML, HTML and JSON: everything, only the rows the tables show (with **Show Only
  Rows That Exceed a Threshold** on, only those) or only the Summary. In CSV the Summary has a line, and in XML an
  element, for each metric of each hot spot beyond a threshold; the XML says in `content` when the file is not
  everything.
- A headless command for continuous integration, `idea.sh stau-metro <project>` (`idea64.exe` on Windows), with the
  JVM option `-Djava.awt.headless=true`: it opens the project (a Gradle or Maven build is imported, and the command
  waits for the import and the indexing), calculates the metrics of an included profile, a user profile or a profile
  file over the project, a module or a directory, writes CSV, XML, HTML or a snapshot, and exits with 0 when no value
  fails, 1 when a value is beyond an error threshold (or a warning threshold, with `--fail-on-warnings`), 2 when a
  value got worse than in a `--baseline` snapshot and 3 on a usage or execution error. Failed and partial metrics are
  reported as the Summary reports them. The README has a section *Use in CI* with a GitHub Actions job.
- Continuous integration on GitHub Actions: every push to `main` and every pull request builds, tests and verifies
  the plugin for the 262 and 263 platform lines, and a `release/<version>` tag drafts a GitHub release with the
  plugin ZIP.
- **Measure generated code** in **Settings | Tools | Stau Metro**, off by default, includes generated code in the
  metrics.
- **Measure Kotlin scripts (.kts)**, **Include Gradle scripts (.gradle.kts)** and **Measure Kotlin of other platforms
  (common, JS, Wasm, native)** in **Settings | Tools | Stau Metro**, all off by default; with them off a run is as
  before. With them a run also measures the Kotlin scripts, the Gradle ones only when asked, and the Kotlin of the
  source sets of a multiplatform project other than the JVM (`commonMain`, `jsMain`, `wasmJsMain`, `iosMain`,
  `nativeMain`...). A script is measured as the class that Java sees for it (`p.Tool` for `p/tool.kts`, `Build_gradle`
  for `build.gradle.kts`): its functions, properties and statements make its class row, and its classes are nested in
  it (`Build_gradle.C`). A declaration of several source sets, such as an `expect` class and its `actual` ones, has a
  row for each, named with its source set (`p.Platform [shared.commonMain]`). Java sees no classes for those files, so
  the metrics computed on those classes (coupling and dependencies, inheritance, operations, times called, access to
  foreign data, tests, abstractness, the MOOD factors...) have no value for them and add nothing to the packages, the
  modules and the project, as the help of each says. A script is measured even when the IDE has no configuration for it
  (a Gradle script before the sync), but then what it refers to may not resolve, and the metrics that follow the
  references (calls, response...) count less. The Kotlin file and line counts count a script when it is measured.
- The Stau Metro tool window is there from the start in a project with Java or Kotlin sources, with an empty state
  that says what the plugin does and links to **Calculate Metrics...**; it no longer waits for the first calculation.
- **Calculate Metrics...** is also in the context menu of the Project view, over the files and folders to measure.
- Keyboard shortcuts, in the default keymap and so in the macOS one: the chord Ctrl+Alt+Shift+9 (Command+Option+Shift+9
  on macOS) followed by `C` to calculate, `R` to recalculate, `D` to recalculate and compare, `S` to compare with a
  snapshot and `E` to export. No single Ctrl+Alt+Shift+letter was free in the keymaps of the IDE. Recalculate, compare
  and export are also in Find Action, and work on the selected results tab.
- The CSV export asks for a separator (comma, semicolon or tab) and offers "Add BOM for Excel", so that Excel with a
  regional setting that lists with semicolons opens the file in columns and with the accents right. The choices are
  remembered; by default the file is as before (comma, no BOM).
- The CSV export has a second header line, which starts with `id`, with the stable identifier of each metric, for
  scripts. It can be turned off in the same dialog. The first header line is unchanged.
- Export of the results to a self-contained HTML report, with the project, scope, profile, date and plugin version,
  the Summary with the hot spots and a table per level whose cells are coloured by the thresholds. It loads nothing
  from the network, follows the light or dark mode of the system and does not rely on colour alone: a cell with a
  warning or an error also has a marker and a text for screen readers. It is in the language of the plugin.
- Copy (Ctrl+C, Cmd+C or the context menu) puts the selected rows of a results table, and of the hot spots of the
  Summary, in the clipboard, with their header row and the values as shown, separated by tabs for a spreadsheet, and as
  an HTML table for documents.
- **Only files changed since** in the scope dialog of **Code | Calculate Metrics...** limits the scope to the files
  changed since a branch or a commit (the main branch by default), plus the changes not yet committed. It appears only
  in projects that use Git; the Git plugin is an optional dependency. The package, module and project metrics of such
  a run cover only those files, and the name and the tooltip of the results tab say so.
- **Code | Repeat Last Calculation** (the chord Ctrl+Alt+Shift+9 and then `L`, also in the toolbar of the
  results) calculates again with the scope and the profile of the last calculation, without the dialog.
- Access to Foreign Data (ATFD) of methods and classes, and Weight of Class (WOC), the metrics of Lanza and Marinescu
  for God Classes, Feature Envy and Data Classes, for Java and Kotlin, with their reference thresholds (ATFD of a
  class above 5, WOC below a third).
- Module metrics for Java modules with a `module-info.java`: required modules, and those required transitively;
  exported packages, and their share of the packages of the module; opened packages and whether the module is `open`;
  and the services it uses and provides. A module without a `module-info.java` leaves the cells empty, and a module
  with one in the test sources too counts the production one.
- Metric hints in the Java and Kotlin editors: above each method and class, its cyclomatic and cognitive complexity
  or its weighted method complexity, and the threshold of the last used profile that a value goes beyond. Which
  metrics show is chosen, or the hints switched off, in **Settings | Editor | Inlay Hints | Other**.
- The inspection *Stau Metro: threshold exceeded* reports in the editor, the Problems tool window and
  **Code | Inspect Code** the values beyond the thresholds of a profile (the last used one by default), and is
  suppressed as any other inspection. Both work with the metrics an element's own code gives; the ones that need the
  rest of the project stay with **Calculate Metrics**.
- Maintainability Index (MI) of methods, normalized from 0 to 100 from the Halstead volume, the cyclomatic complexity
  and the lines of code, with its mean and its minimum per class; and NPath complexity (Nejmeh), the number of acyclic
  execution paths of a method, with its maximum per class, which saturates at 10⁹ and shows as >10⁹. Both for Java and
  Kotlin, where `when`, `?:`, `?.` and the lambdas of `let` or `also` have rules of their own, explained in the help.
  Their reference thresholds are MI below 20 (warning) and 10 (error), and NPath above 200 and 1000. They are in the
  Complexity profile and the editor inspection, and the method MI is in the Quick health check.
- Test metrics of modern suites, in Java and Kotlin: the classes annotated with JUnit 5 `@Nested` are part of their
  outer test class, so an outer class with only nested tests is a test case, a nested class is not a test case of its
  own, and the test methods and assertions of a class include those of its nested classes (each nested class keeps its
  own row); every `DynamicTest.dynamicTest(...)` call written in a `@TestFactory` method counts as a test method, with
  at least one for the factory; and the calls of Mockito's `verify`, `verifyNoMoreInteractions` and
  `verifyNoInteractions` (also `InOrder.verify` and BDDMockito's `then`) count as assertions; a chain of `assertThat` of
  AssertJ, Truth or Hamcrest is one assertion. The methods recognised by qualified name are listed in one class,
  `TestCalls`, and the help of the test metrics says what counts.
- Kotest and Spek tests in the test metrics of Kotlin. A class that extends a Kotest style (`StringSpec`, `FunSpec`,
  `DescribeSpec`, `BehaviorSpec`, `ShouldSpec`, `FreeSpec`, `WordSpec`, `FeatureSpec`, `ExpectSpec`) or Spek's `Spek`,
  told by its resolved supertype and not by name, counts each test of its DSL once (`"name" { }`, `test`, `it`,
  `then`, `should`, `scenario`, `expect`, and Spek's `it`, `test` and gherkin steps, disabled and `.config(...)` ones
  included); a spec with tests is a test case. These tests are lambdas, so they count for the class and its package,
  module and project and create no method rows. Kotest's `AnnotationSpec` `@Test` is a test annotation. Kotest's
  assertions count, as calls or infix (`x shouldBe 2`): every call starting with `should` that resolves to a function
  of `io.kotest.matchers` or `io.kotest.assertions`, also in JUnit tests of Kotlin or Java.
- An installation section and a screenshots placeholder in the README, a contribution guide, issue and pull request
  templates, and `docs/plans/`.
- Snapshot files carry a `format` attribute (now 1). A file without it reads as format 1, and a file of a newer
  format is rejected with a message that says so.
- Each results tab has a filter field above its table: type part of a name, in any case, or the initials of its camel
  humps (`os` finds `OrderService`), and only the rows that match stay. It combines with **Show Only Rows That Exceed a
  Threshold**, the Total and Average rows still cover the whole run, and what is typed stays across recalculations.
- Metric columns can be hidden and shown without touching the profile: **Hide Column** and a **Columns** submenu in the
  menu of a column, and a **Columns** button in the toolbar, which also has **Reset Layout**. The hidden columns are
  saved with the layout of the table of that profile, survive recalculating, and do not change the profile, its
  thresholds or the exports.
- **Reset Layout** forgets, for the tab and the profile, the sort, the order and widths of the columns and the hidden
  columns, and goes back to the default ones.
- Three class metrics that count the test classes that the dependents, transitive dependents and coupling between
  objects (CBO) of a production class leave out: Dependents (with tests), Transitive Dependents (with tests) and
  Coupling Between Objects (with tests), for Java and Kotlin classes. They give both views at once, with and without
  tests; the difference is the number of test classes that use the class. For a test class they give the same value
  as the base metric, and the CBO variant has no warning or error limits.
- Three class metrics of cohesion, for Java and Kotlin: Tight Class Cohesion (TCC) and Loose Class Cohesion (LCC)
  of Bieman and Kang, the share of the pairs of visible methods that use a field in common, directly or through a
  chain of methods, and the Lack of Cohesion of Methods of Henderson-Sellers (LCOM-HS), from 0 to 2. They take the
  methods and fields of LCOM, a call of a getter or of another method of the class uses what that method uses, and a
  class with fewer than two methods or without fields has an empty cell. TCC warns below 33%.
- Total, average and maximum cognitive complexity of the methods, per class, package, module and project, in Java and
  Kotlin (`cognitive-total`, `cognitive-avg` and `cognitive-max`, with the abbreviations CogCtotal, CogCavg and
  CogCmax), so that classes and packages can be compared by how hard their methods are to read, as they could be by the
  cyclomatic complexity. They count the same methods as the cyclomatic ones (the class ones as Weighted, Average and
  Maximum method complexity, the others as the Total and Average cyclomatic complexity) and take the value of each
  method row. They are in the full profile and in the Complexity profile, with help in English and Spanish. The classes
  have default thresholds of this plugin, with no published reference: 40 and 80 for the total, 4 and 8 for the
  average, and 15 and 25 for the maximum, the limits of the cognitive complexity of a method.
- The threshold editor of the results previews the thresholds on the whole run, not on the rows the table shows: a
  small histogram of the values with a line at the warning and error limits that moves as you edit them (where the
  IDE has the charts module), and how many elements exceed the warning and the error, which updates as you type.
  Without a run, the space of the histogram says so.
- The list of metrics of the threshold editor can be filtered by name or abbreviation.
- **Reset All** in the threshold editor returns every threshold of the profile to the catalog value, after asking;
  Cancel in the editor undoes it.
- The charts dialog exports the chart of the selected tab to a PNG or SVG file (1400 x 900 points, in the colours of
  the theme), with a name that starts from the metric and the chart. The map exports the group it shows, with where it
  is zoomed in.
- The distribution and cumulative charts have an optional logarithmic scale, log(1 + x), which keeps the zeros and says
  so in the axis title; the axis is labelled with the values, not with their logarithms.
- The charts dialog has a selector to switch to another metric of the table without closing it. The tabs are built
  again for the new metric, and the lines of the map are counted once for all of them.
- The map of the charts dialog works with the keyboard. It shows a focus ring and the arrows move between the
  rectangles. Enter goes into a package or file, or opens the code of an element in the editor; Shift+Enter selects the
  element in the results table; Escape comes out of a group (and closes the dialog from the whole map). A double click
  on the title of a package or file zooms into it, and a breadcrumb with a link says where the map is zoomed in. A
  screen reader reads the rectangle the focus is on.
- The top-level functions and properties of a Kotlin file have a row in the classes tab, that of the class Java sees
  for them: `p.UtilsKt` for `p/Utils.kt`, or the name given by `@file:JvmName`. It has the weighted method complexity
  and the average and maximum operation complexity of those functions and of the accessors written for those
  properties, the response for class, the operations (`cso`, `noac`), the lines (`loc`, `ncloc`) and every metric of
  the dependency map: coupling between objects, dependencies, dependents, cycles and level order. The metrics that do
  not apply to it, such as those of inheritance and LCOM, leave it empty. The files of a `@file:JvmMultifileClass`
  each have a row, of their own declarations, named after the class and told apart by their file. A file without
  top-level functions or properties has none. The package, module and project values do not change: those functions
  already counted there, and the class counts do not count the file class. The editor hints and inspection leave this
  row out.
- Project profiles, shared with the team: a profile can be kept with the project, in `.idea/stau-metro-profiles.xml`,
  so that everyone who opens the project, and a CI job that checks it out, uses the same metrics and thresholds. The
  file lists the profiles by name and their metrics by id, only those enabled or with a threshold, so that it reads
  well in a diff, and it keeps the metrics a profile names that no plugin offers now (Kotlin metrics without the Kotlin
  plugin, for instance). The **Add** menu of **Metrics Profiles...** creates a profile in the IDE or in the project, as
  a copy of the profile shown or blank, which is also how a profile is copied between the two. The lists show where
  each profile comes from: prebuilt (read-only), "(IDE)" or "(project)"; an IDE profile and a project profile may have
  the same name, and each keeps its own table layout.
- **Export...** in **Metrics Profiles...** writes the profile shown to an XML file with a format version, and
  **Import from File...** in the **Add** menu adds one to the IDE or to the project. The file of an IDE profile can be
  imported too; a file written by a newer version is refused with a message that says so.
- Kotlin idiom metrics, in a new **Kotlin idioms** profile that exists only while the Kotlin plugin is enabled:
  not-null assertions (`!!`), safe calls (`?.`) and elvis operators (`?:`) per method and class, the density of `!!`
  per line of code, the nesting depth of the scope functions `let`, `run`, `with`, `apply` and `also` (those of the
  standard library), lambdas per function and their nesting depth, `suspend` functions per class, interface,
  package and module, extension functions per package and module, and the extensions each class or interface
  receives. The class values include the row of the top-level functions and properties of a file (`p.UtilsKt`).
  `!!` has reference thresholds: more than 1 in a method (warning) or 3 (error), and a density above 2 % or 5 % in a
  class.

### Changed

- The profiles stored in the IDE configuration are marked "(IDE)" in the lists, instead of "(user)", to tell them from
  the project profiles.
- The dependency metrics build their map of dependencies faster: the package and the test condition of a class are
  looked up once per class, and a dependency already registered is not worked out again for each reference. The
  values do not change.
- Test classes are no longer dependents of production code, as at package level already: the dependents, dependent
  packages, transitive dependents and coupling between objects (CBO) of a production class or interface leave them out,
  so these values go down for classes used from tests. Test classes keep their own dependencies, and their help says
  what is counted.
- Generated code is left out of every metric: the files under source roots marked as generated (annotation
  processor, protobuf, jOOQ or OpenAPI output) and the files whose top-level classes are all annotated with
  `@Generated` (`javax.annotation.Generated`, `javax.annotation.processing.Generated`,
  `jakarta.annotation.Generated`, or any other annotation named `Generated` whose retention is not `SOURCE`).
- In Kotlin, a `companion object` is part of the class that declares it for coupling, dependencies, cycles and
  cohesion, as the static members of a Java class are: the class and its companion are no longer a dependency of each
  other, a member of the companion used from Kotlin or from Java counts for the class, and the row of the companion
  takes the values of its class. Its size metrics keep their own row. Coupling, dependency and cohesion values of
  Kotlin classes with a companion change accordingly.
- The XML export starts with the XML declaration, and its root element names the project, the scope and the plugin
  version. Each metric has an `id` attribute with its stable identifier; `name` is kept, but it follows the language of
  the plugin, so read `id`.
- The help of Cognitive Complexity explains the two differences with SonarQube (conditions count as nested and
  recursion counts once per method) and says that Sonar's limits cannot be carried over as they are.
- One plugin for IntelliJ IDEA 2026.2 and later, instead of one for each version line.
- Leaf class checks stop at the first direct subclass instead of searching all inheritors.
- The CSV header of a ratio metric ends in ` (fraction)`: its values are fractions (`0.25`), not percentages as in
  the tool window. The text is the same in every language of the plugin.
- Kotlin cognitive complexity: a labelled `return` (`return@forEach`, the `continue` of a lambda) no longer adds 1;
  a labelled `break@l` or `continue@l` still does.
- Kotlin cyclomatic complexity: in an exhaustive `when` without `else` (over an enum, a sealed type or a `Boolean`)
  the last entry takes the place of the `else` and is not a decision, so the `when` counts as the chain of `if` with a
  final `else` it replaces. Its `cc`, `ev`, `iv`, the class `wmc`, `ocavg` and `ocmax`, the package, module and
  project totals and averages, and the quality factors built on them drop by 1 for each such `when`; in the golden
  values, `label(Kinds)` goes from 3 to 2.
- The platform of a Kotlin file comes from the Kotlin Analysis API, not from an internal helper of the Kotlin plugin.
- Comparing with a snapshot warns about what could not be read from it: the metrics this installation does not know
  (from a newer version, or from a language plugin that is disabled, such as Kotlin) and the malformed values.
- The charts dialog builds each tab the first time it is selected instead of all of them on opening, so it opens faster.

### Fixed

- The lines of code of a class are no longer zero or negative when several nested classes share a line, as in
  `class A { record P(int x) {} record Q(int y) {} }`, which now has one line. A line that holds code of the outer
  class counts for it even if a nested class starts or ends there. When the lines of a class were zero, the relative
  lines of code of its methods have an empty cell instead of a division by zero.
- The lines of code of a Kotlin class or interface are no longer zero or negative when nested declarations share a
  line, as in `sealed interface Cmd { data object Start : Cmd; data object Stop : Cmd }` (it had -1 and now has one
  line) or `class Foo { companion object { const val TAG = "Foo" } }` (it had 0). The comment ratios and the relative
  lines of code of its methods, which divide by those lines, no longer divide by zero or by a negative value.
- JUnit 5 `@ParameterizedTest`, `@RepeatedTest`, `@TestFactory`, `@TestTemplate` and annotations marked with
  `@Testable` count as tests in the test metrics.
- The order and the widths of the columns of a results table are kept when the table shows fewer columns, for instance
  with the filter for warnings on.
- With "only warnings" on, the Total and Average of the table footer and the Minimum and Maximum of the thresholds
  editor are those of the whole run of the level, not of the rows shown.
- A file whose `package` statement does not match its directory counts in the package it declares, so package rows add up to the module row.
- The `permits` list of a sealed class or interface counts as a dependency, so sealed hierarchies show their cycles.
- Kotlin code outside functions is measured. The initialization of a class or object (its primary constructor, the
  supertype calls of its header, its `init` blocks and the initializers and delegates of its properties, such as
  `by lazy { }`) is a method row, `<init>`, as a Java constructor is, and the members of the object expressions and
  local classes written there have rows of their own, as in Java (`p.Screen$1.changed(String?)`). For Kotlin this
  changes the method values, `class.wmc`, `ocavg`, `ocmax`, `osavg`, `osmax`, `opavg` and `rfc`, and the method count
  and the total and average cyclomatic complexity of packages, modules and the project.
- Number of times called no longer fails on code with a cyclic class hierarchy (class A extends B, class B extends A).
- Two classes, interfaces or methods with the same qualified name in different modules, or in different source roots
  of one module, no longer share a row: each has its own, named after its module (and its source root when that is
  needed), as in `com.acme.Util [app]`, in the table, the snapshot and the export. Elements without a namesake keep
  their key, so older snapshots still compare. The same holds for Kotlin: two files with the same package and name in
  different modules or source sets, such as `p/Extensions.kt` in two modules, no longer lose the rows of their
  top-level functions (`p.ExtensionsKt.shout() [app]`).
- In Kotlin, only an unqualified `field` inside an accessor counts as a backing field, not `node.field` nor a local variable or parameter called `field`.
- TODO comments of a class or interface count only in the innermost class or interface with a row that holds them,
  so a TODO of a nested class no longer counts again in the class around it, in Java and in Kotlin. In the golden
  values, `tr.Locals` goes from 1 to 0: its TODO is in `Level1`.
- The method counts of packages, modules and the project count the methods that have a method row: a method of an
  anonymous or a local class declared inside a method (in Kotlin, a member of an `object` expression or a local class
  declared in a function) is part of that method, as for the average and total cyclomatic complexity. In the golden
  values, `com.acme.core` goes from 43 to 38 methods and the traversal fixture `tr` from 41 to 35, with their
  recursive packages, module and project.
- Enums and records count as root classes, as a class that only extends `Object` does, in Java and in Kotlin. In the
  golden values, `com.acme.core` goes from 14 to 17 root classes and `com.acme.tree` from 4 to 5, with their
  recursive packages, module and project.
- Halstead counts a qualified name such as `a.b.c` as one operand instead of three (`a`, `a.b` and `a.b.c`), and tells
  operands apart by their text without spaces, line breaks and comments, in Java and in Kotlin. In the golden values,
  `a.b.Y.back(X)` (`return x.total;`) and its class lose the operand `x`, which changes their Halstead measures and
  the quality criteria profiles of the method.
- A class declared inside an anonymous or a local class is part of the class that holds them in the dependency map,
  as it has no row of its own; Coupling factor and the Martin package metrics count it the same way. No golden value
  changes.
- Halstead metrics of Kotlin code count the safe call `?.` and the spread `*` of an argument as operators, as they
  already counted `!!` and `?:`. The Halstead values of Kotlin code that uses `?.` or a spread change.
- The warnings filter now counts a metric disabled in the profile after the run, like the Summary tab and the cell
  painting do, so the three agree.
- A user profile named like a prebuilt one (`complexity`, `mood`) no longer shares its table layout, so deleting it
  does not reset the layout of the prebuilt profile. Saved layouts are migrated.
- The toolbar buttons that follow the selection in the editor and show only the rows that exceed a threshold now
  follow a change of the plugin language in an open results tab, and every action of the plugin declares its update
  thread, so the IDE log no longer reports plugin errors for them.
- The warning shown when comparing with a snapshot of another origin escapes the scope and project names read from
  the file, so a name such as `R&D` or one with markup shows as written.
- Explain This Metric is in the column header menu also while comparing with a snapshot, as the header tooltip says.
- Saving a profile through a symbolic link writes the linked file and keeps the link, instead of replacing it with a regular file.
- Exporting to a file name without a directory writes to the current directory instead of failing.
- The last bar of a ratio histogram shows a range that reaches the real maximum when the ratio exceeds 100%.
- The method map no longer merges files of the same name from different source roots or modules into one box.
- The threshold editor refuses combinations that flag every value, such as a warning above 10 with an error below 20,
  and an error that is not stricter than the warning on either side. OK stays disabled, with a message that says which
  one it is.
- The threshold editor reads `.` and `,` as decimal separators in both languages; grouping separators are still
  rejected.
- In a comparison, the cells of a new element start with `+` and those of a removed one with `−`, and their text
  has contrast on the change colour, so they no longer differ only by colour.
- Spanish texts use "fichero", "biblioteca" and "una API" consistently, the chart tabs agree in gender, and the concentration summary uses the singular verb for one element.
- Sorting a table with many selected rows no longer freezes the IDE: the selection is restored in linear time.
- The progress bar of a calculation counts only the files it visits, so it reaches 100%; listing the files, preparing
  and collecting the results show their own text, and the scope is traversed once instead of three times.
- The histogram and the cumulative distribution no longer stretch their axis to a threshold far from the data; such a
  threshold is labelled at the edge of the chart with an arrow.
- The plugin loads in Android Studio, and in IntelliJ IDEA with the Charts plugin disabled: the charts are
  optional, and without the charts module of IntelliJ IDEA the Charts... item is not shown.
- The build script no longer uses the `val name by creating` syntax that Gradle 10 removes.
- The measurement of the element column's width releases the graphics context it uses.
- The profile editor shows a metric that the selected profile does not have as unchecked, instead of relying on an
  assertion that is off in production.
- In Kotlin, `@param` in the KDoc of a class documents a `val` or `var` parameter of its primary constructor, as `@property` does.
- In Kotlin, the receiver of an extension function and each context parameter count as parameters of the function.
- A malformed value in a snapshot drops only that value, not the rest of its metric, and the metric is shown as
  partial.
- A limit of your own that the catalog's other limit contradicts, such as a warning above 50 next to an inherited error
  above 20, now discards the inherited one, instead of flagging the values in between as errors with no warning. The
  threshold editor shows the discarded reference as not applied.
- Comparing with a snapshot tells whether it is of the same scope by an identity that does not depend on the
  language of the IDE: the kind of scope and the path relative to the project, the module name or the name of the
  named scope. Before, it compared the text the platform shows for the scope, so a snapshot saved with the IDE in
  English warned of another scope when compared with the IDE in Spanish, and two directories with the same displayed
  name went unwarned. The snapshot file keeps the identity in a new `scope_key` attribute, and the displayed name in
  `scope` only to show it; a snapshot without the identity, saved by an earlier version, is compared by the name as
  before. The format version stays 1: earlier versions skip the attribute.
- When the roots of a project change on a background thread, as IntelliJ IDEA 2026.2 announces them, the results tool
  window updates whether it is available on the event dispatch thread, so the IDE no longer reports threading
  errors from it.
- The histogram of the threshold editor is drawn on IntelliJ IDEA 2026.3 and later, where it stayed empty.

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

[Unreleased]: https://github.com/software-tau/metro/compare/release/0.1.2...HEAD
[0.1.2]: https://github.com/software-tau/metro/compare/release/0.1.1...release/0.1.2
[0.1.1]: https://github.com/software-tau/metro/compare/release/0.1.0...release/0.1.1
[0.1.0]: https://github.com/software-tau/metro/commits/release/0.1.0
