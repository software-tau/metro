# Ease of use

## Goal

Seventeen changes that make the plugin easier to start with, to read and to act on. They come from comparing it with
similar tools (MetricsReloaded, MetricsTree, CodeMetrics, Code Complexity, CodeMR, CodeScene, SonarQube for IDE, NDepend,
Codacy, LSPF Analysis, Hotspots Veyra). In this order, what decides a doubt:

1. **The numbers are right.** Nothing here changes the value of a metric, and every new view shows the value that a run
   gives. A view that cannot be sure says so instead of guessing.
2. **It is obvious.** Someone who never read the help knows what to press. The usual case needs one click and no choice.
3. **It is pleasant.** It looks like a part of the IDE, in light and dark themes, without clutter or flicker.

## Rules for every change

- **Take away before adding.** A new button needs a reason not to be in a menu that already exists. An option has a good
  default, and most people never open the settings.
- **Say what happens, where it happens.** Empty states, disabled buttons and errors say what to do next, with a link that
  does it.
- **Nothing in the way.** No modal dialog that nobody asked for. A suggestion can be dismissed, and does not come back.
- **The components of the platform**: `JBUI` sizes, `JBColor` and the named colors of the theme, `AllIcons`, `ActionLink`,
  `InlineBanner`, `SearchTextField`. Color never says something alone: there is also an icon, a shape or a text.
- **The keyboard and screen readers reach everything**, with accessible names.
- **Off the EDT**: reading PSI, Git, files or the history. The IDE stays fluid in a project of 10,000 classes.
- **Both languages**, with the words of [CONTRIBUTING](../../CONTRIBUTING.md#one-word-for-each-thing).
- **The optional parts stay optional**: the plugin works with Kotlin, Git, Charts and the MCP server disabled.

## The tool window

```
Stau Metro   [Current File]  [26 Dec 10:12 · Quick health check · Project x]           + ⋮ —
```

- **Current File** is always the first tab, and cannot be closed: the open file, live (7).
- While there are no results there is a **Project** tab with the empty state, whose first link measures the whole project
  with one click (2). The first results take its place.
- In the results, the tabs are `Summary | Map | Methods | Classes | Interfaces | Packages | Modules | Project`: short names,
  and the map next to the Summary (13).
- The toolbar of the results loses buttons: what is about comparing goes in one **Compare** popup, and what chooses what is
  seen in one **View Options** popup, as in other tool windows of the IDE.

## The changes

### 1. What is new after an update

One notification, once per version and only after an update, not after installing: *Stau Metro was updated to 0.2.0*. If
values change between the two versions, it says so in one sentence. Links: **What's New** (the release notes) and, when the
project accepts values measured with an earlier version, **Measure Whole Project** to update them.

### 2. The first run in one click

**Measure Whole Project** measures the project, with its tests, with the selected profile and without a dialog. It is what
the CI command measures, so a baseline can be made from it. It is the first link of the empty state, which says the
profile that it uses, and an action that can be found by name. **Calculate Metrics...** goes on being the way to choose.

### 3. Filters in the Summary

Above the table, in one line: the filter by name of the other tabs, and **Severity**, **Metric** and **Smell** as drop-down
links that say their choice (`Severity: errors`). They only offer what the run has, and say how many hot spots each choice
leaves. When they hide rows, a notice as that of the tables: `Shown: 28 of 363` and **Show All Rows**. The links of the
levels stay, and count what the filters leave.

### 4. When Git ignores what has to be shared

After writing a file of `.idea` that the team needs (the project baseline, the project profiles, the shared options), if Git
ignores it, the notification says that nobody else will get it. **Stop Ignoring It** changes the `.gitignore` when the line
that ignores it is one that the plugin understands (`.idea`, `.idea/`, `/.idea/`, `.idea/*`), as the README explains, and
opens it to review. In any other case, a link explains how.

### 5. What to do after the first run

With many hot spots and nothing accepted, a banner over the Summary says how to begin: **Show the 10 Worst**, **Create
Baseline** (see only what is new from now on) and **Mark Them in the Project View**, which takes effect at once. Only
closing it or creating the baseline ends it for the project: who looks at the worst ones first still needs the way to the
baseline.

### 6. What adds up to a value

A click on a value of a hint opens a popup with the parts of that number, worst first or in the order of the code: `+3  if
(a && b)  line 120 · nested 2 deep`. Choosing one goes to it. **Show in the Code** writes the `+3` at the end of each line
until Esc. The same popup opens from a hot spot, a cell and the Current File tab.

- Cognitive Complexity and Cyclomatic Complexity (what adds, and how much), Weighted Method Complexity and the class totals
  that add up methods (each method), and Nested Block Depth (the chain of blocks of the deepest one).
- **The parts always add up to the value**, because the code that counts is the one that lists them. Nothing is counted in
  another place. A test checks it over the whole corpus, in Java and in Kotlin.
- Any other metric opens its help, as now.

### 7. The Current File tab

The elements of the open file with the values that the editor calculates, live: at the left the classes and methods, worst
first or in the order of the code; at the right the metrics of the selected one, each with its value, its threshold and a
bar that shows how close they are. The row follows the caret, and a click goes to the code. The first line says how the file
is: *3 of 42 elements beyond a threshold*. A widget in the status bar says the same in an icon and a number, and opens it.

### 8. What a commit makes worse

An option of the commit, **Check metrics before each commit**, compares the changed files with the last commit. If a
value goes beyond a threshold, or further beyond, the commit window says how many, with **Review** and **Commit Anyway**.
What was already there and did not get worse is never mentioned. **Code | Check My Changes** does the same at any moment, in
a tab that lists them, before → after.

- It is off at the start, and never stops a commit: after 10 seconds the commit goes on, and a notification says so.
- The version of the last commit is measured in a copy in memory. The metrics that also depend on other code, such as the
  Maintainability Index and the Lack of Cohesion of Methods, could have another value there, so they are not compared, and
  the tab names them.

### 9. Only the new code

**Only new code** leaves in the editor and in the Current File tab the elements that changed since the branch left the
main one or, without Git, since the last commit. It is one switch, in the Current File tab and in the settings, with nothing
to choose, and says since when. **Inspect Code** and the CI command do not use it.

### 10. Continuous integration without copying

**Set Up Continuous Integration...** writes the job. The dialog asks for GitHub Actions or GitLab, the profile and whether to
judge only the changed files in the pull requests, and shows the file while they are chosen. If the project has no baseline
it offers to create one, and it uses 4 for what Git ignores. It never replaces an existing file without asking.

### 11. AI assistants

- **Copy as AI Prompt**, on a hot spot, in the Current File tab and as a quick fix: what is beyond a threshold, where, what
  adds up to it (6), what the help says to do, and to keep the behavior and the tests.
- **Tools for the MCP server of the IDE**, when it is enabled: the metrics of a file, the hot spots of the last run and the
  help of a metric. They only read.

### 12. How the project evolves

Beside the count of hot spots of the Summary, a small line with the count of each run in the history and the difference
with the previous one. A click opens **Evolution...** with the series **Hot spots**, with errors and warnings apart. Every
run is judged with the thresholds and the acceptances of now, so the line compares code and not settings. For the same
reason it leaves out the runs that measured something else, with another list of excluded code or another version of the
plugin, and says how many.

### 13. The map as a tab

The map of **Charts...** becomes a tab of the results, without the charts plugin. **Color by** offers the hot spots, the
priority and the commits, and any metric of the run. A click selects, a double click opens, and the breadcrumb says where the
zoom is.

### 14. Grouped results

**Group by Package**, in the Summary, puts the hot spots under their package, and the packages under their module when there
are several, with how many there are in each one. The classes go on having their methods inside.

### 15. An HTML report that can be used

The report sorts by a click on a header, filters by name and severity, and begins with the figures of the run and the map.
One file, without anything from the network, that works without scripts too, as when a CI server blocks them.

### 16. Hints that can be read

`▲ Cyclomatic 12 > 10 · Cognitive 15`, with a mark on what is beyond a threshold, `✖` for an error, and not
`v(G) 12 > warning 10 · CogC 15`. An option gives the abbreviations back.

### 17. Code that is not measured

**Exclude from Metrics**, on a directory or a file in the Project view and on a package of the results. The list is in the
settings of the project, with patterns (`src/legacy/**`), and is shared with the team and the CI in
`.idea/stau-metro-run.xml`. It counts for the runs, the editor and the command. The results say how many files were left out.

## Review of the usability

With the 17 changes done, three reviews looked at the plugin as a whole: the use of a real IDE as a newcomer, as a daily user
and as the lead of a team; the look of each screen, in the light and the dark theme; and the keyboard, the screen readers and
the texts. What came out of them:

- **Nothing changes behind the back of the user.** The dialog of **Calculate Metrics...** says when the profile that is chosen
  is also the one of the editor. The CI dialog proposes the profile of the results that are shown, and says when the job would
  fail with what the project has not accepted.
- **The guide of the first run** stays while there is more to look at than what is accepted.
- **The map** has names that go on in a second line, a ▲ for a warning besides its color, and the keys that it answers to.
- **The charts** draw the bars of one or two elements, show the thresholds in the evolution, and have a text for the screen
  readers.
- **More rows** fit in the Summary: one notice at a time, the counts in one line and the filters in another. Each row says
  first what makes it an error, and beyond which threshold.
- **What can be done with a row** is in sight, beside the filters, and Alt+Enter opens the same menu. So are **Group by
  Package** and **Find Design Smells...**, which nobody found in the menus. The rows take the keyboard when the results
  open, and not a link of a notice, which Enter would follow.
- **A baseline** asks first when it would accept the values of files with changes that are not committed.
- **A comparison** marks what changed with a soft color and an arrow, and does not cover the severity.
- **The commit check** does not warn about a class that was already beyond a threshold and only grows with its new methods,
  and what changed most goes first in the tab of the changes.
- **What adds up to a value** opens from any value with parts, also in **Current File** and in the changes.
- **The dialogs** say what each option does under it, in the small gray text of the IDE.

## Review before the release

A second review read the whole plugin, not only what is new, in eight parts: the metrics of Java and of Kotlin, the run with
its command and Git, the files that it writes, the editor, the results, the dialogs with the charts and the map, and the
release. Each finding was reproduced before it was corrected, and has a test. The changelog lists them. What they have in
common:

- **What nobody wrote.** Some metrics of cohesion and size did not follow the accessors of the records and of Lombok, nor
  the Kotlin members that Java does not see. They count now like those that are written.
- **What the user wrote elsewhere.** The settings pages write only what was changed in them, a baseline updated from a
  module keeps what the project accepts, and an output cannot replace a file that the project shares.
- **A pass that measured nothing.** The command follows the symbolic links, and says when files changed and none of them
  is measured.
- **What cannot be read.** The columns follow the zoom of the IDE, and a profile written by hand says which part of it has
  no effect.

Left as it was: in an IDE project opened through a symbolic link, **Only new code** depends on what the Git integration of
the IDE gives.

## Audit of the metrics

The review found wrong values that were as old as the plugin, because its checks compared the values with those of
before, and not with the definition of the metric. An audit then took the 195 metrics one by one, in seven families. The
expected values came from the text of the help, by hand or with a calculator of their own over real code, and never from
the plugin.

- **Java** without Lombok was almost right. Most of the faults were in Kotlin, in Lombok, and in the metrics that search
  the whole project, such as **Times Called**.
- **The faults had few causes.** Java does not see a part of Kotlin (value classes, type aliases, overrides with other
  types), a name was compared with a name instead of asking the compiler, and some code is read without a call in the
  text, as in a destructuring declaration or a record pattern.
- **The command measured wrong values** on a machine that keeps the directories of the IDE: the files of a new directory
  were not in the index.
- **The cases stay.** Each directory of `src/test/resources/definitions` has code and the values that the definition
  gives, and `MetricDefinitionsTest` compares them with those of the plugin. A new metric, or a change in what one
  counts, needs its case there.

Left as they were, because they need a decision or are rare: `1 shl 3` and `"a$M"` count as constants in Kotlin, a Kotlin
iterator inherits `remove()`, a type `T.N` depends on `T` and on `N`, and a project that also has its own classes in a
library may take those of the library.

## Out of scope

A grade from A to F or a debt in money, a query language, and refactoring by an AI of the plugin.
