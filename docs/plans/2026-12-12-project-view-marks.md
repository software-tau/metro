# Hot spots in the Project view

## Goal

With an option of **Settings | Tools | Stau Metro** on ("Mark hot spots in the Project view", off by default), the
Project view shows after the name of each file, folder, package and module how many hot spots the last run found in
it or beneath it, in the colour of an error when one of them is in error and grey otherwise. A value that an
acceptance of the project covers is not counted, as in the Summary. Nothing is calculated again: the marks are read
from the results of a run that has already finished. Only the last run counts, whatever its scope: a run on a single
file replaces the marks of a run on the whole project.

## Where the run comes from

Two sources were possible:

- **The last run of the history** (`RunHistory`, a project service). Its runs are snapshot files: they name each element
  by the key of its row only, with no pointer to the PSI, so each class and method would have to be found again by
  name (in the indexes, after every run and every change of the baseline), and nothing at all is there when the
  history is switched off in the settings. The service tells nobody when it saves a run either.
- **The last run that finished in the IDE**, the one the results tool window shows. It is in memory, and each row
  keeps a smart pointer to its element (classes, interfaces, methods, packages) or the element itself (modules), which
  gives its file at once.

The marks use the second. No service published finished runs, so a project-level topic does it:
`MetricsRunListener.TOPIC` (`stau.metro.run`), published in the EDT by the two places that finish a run in the IDE, at
the end of their callback, once the run is shown and on its way to the history: `MetricsLauncher` (Calculate Metrics
and Repeat Last Calculation) and `RecalculateAction` (the recalculations of the tool window). Neither publishes a run
without results, which the history does not keep either. Nothing in `MetricsView` changes: the marks do not depend on
the tabs, and a tab closed later does not take the marks away; the next run replaces them. The headless command does
not publish.

Switching the option on does not mark the run of the selected results tab: finding that tab needs
`MetricsView.selectedIn` and the key of the view, both private to `stau.metro.ui.results`, and opening them up only
for this is more coupling than the case is worth. The marks come with the next run, as the note of the option says.

*Later change ([Ease of use](2026-12-26-ease-of-use.md)): the option marks at once the results that are open, because the
guide after the first run offers it with one click, and a click that shows nothing looks like a failure.*

## Design

- `HotSpotMarks`, a project service (`Disposable`, disposed with the project). A declarative project listener,
  `HotSpotMarksRunListener` (`plugin.xml`), hands it each finished run while the option is on, so the service is
  created only once there is something to mark. It listens to `BaselineListener.TOPIC` through a connection tied to it.
- **The run is not kept.** When a run finishes, the service finds off the EDT, in a non-blocking read action that
  expires with the service, `HotSpotPlaces`: the hot spots of `HotSpotFinder#find` *without* acceptances (every value
  beyond a threshold, the code path of the Summary, the exports and the headless command), each with the key of its
  row, its crossings (metric, value, limit, severity) and the nodes it is in. No PSI, no pointer and no value within the
  thresholds stay: once the tab of the run is closed the run can go, with its smart pointers.
- **A change of the acceptances only filters again.** `HotSpotPlaces#marks` drops the crossings that
  `Acceptances#covers` covers (the rule of the Summary, given the metric, the row key, the value and the crossed limit,
  all of them kept), takes the worst severity of the rest and adds each hot spot left to its nodes. It reads no PSI and
  needs no read action; it runs on a pooled thread, and a result that a newer request overtook is dropped. Then the
  Project view is refreshed (`ProjectView#refresh`) in the EDT.
- **A change of the profile shows from the next run.** Working out the hot spots again needs the run, which is not
  kept; a weak reference would make the marks follow a profile while the tab of the run is open and not after, which is
  harder to explain than "the thresholds of the run".
- Each hot spot is counted once in every node it is in:
  - a method, class or interface: its file (from the smart pointer), the folders above it in the content of the
    project, the package of its folder and the packages above it (over all modules and within the module of the
    folder), and its module;
  - a package: itself and the packages above it, its folders in the content (`PackageIndex`) and those above them, the
    same packages within the module of each folder, and those modules;
  - a module, found by its name (the key of its row; the `Module` the run holds is disposed by a new sync of the
    build): itself, its content roots and the folders above them.
  The project and the file types have no node: their hot spots are left out.
- `Marks` is immutable: maps from `VirtualFile` (files and folders), package name, package within a module and module
  name to a `Mark` (the number of hot spots and the worst severity).
- `HotSpotDecorator` (`projectViewNodeDecorator` in `plugin.xml`) is called for every node, in any thread. It returns
  at once with the option off or before the service exists (`getServiceIfCreated`), and otherwise looks the node up in
  one map by what the node holds: a module, a package of the Packages view (within its module when the view shows the
  modules, by its name alone when it does not, never a package of a library), a folder, a file, or an element shown in
  place of its file (the class of a Java file with one class, or a Kotlin class named like its file, whose parent node
  is a folder). An element inside a file node, or a member inside a class, is not marked: it would get the mark of its
  whole file. No PSI is resolved.
- With the option off the service keeps nothing: switching it off drops the hot spots and the marks and refreshes the
  Project view; switching it on marks from the next run, as the note of the option says.
- No static reference to a `Project`: the plugin stays unloadable.

## Tests

`HotSpotMarksTest` (a light Java fixture with a second module): where each hot spot goes (file, folders, packages,
packages within a module, module, nothing for the project), a module found by its name without the `Module` of the
run, an accepted value is not marked and a worse one is, the nodes that are marked and those that are not (a package
of a library or of another module, a Kotlin class in place of its file and one inside its file), the decorator without
a run, with the option off, with fragments already there, and the marks following a newer run, an acceptance and its
removal without the run being kept. `RepeatLastCalculationActionTest` and `MetricsViewTest` check that Calculate
Metrics and a recalculation publish their run once it is shown, and not a run without results.
`StauMetroConfigStateTest` and `StauMetroConfigurableTest` cover the option.
