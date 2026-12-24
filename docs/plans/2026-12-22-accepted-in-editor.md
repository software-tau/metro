# Accepted hot spots in the editor

## Goal

The acceptances of `.idea/stau-metro-baseline.xml` hide a hot spot in the Summary, the tables, the Project view, the
exports and the CI command, but not in the editor: the inspection *Stau Metro: threshold exceeded* went on reporting
values that the team had already accepted, while typing and in **Code | Inspect Code**. And a value seen in the editor
could only be accepted after a metrics run. Now what is accepted in the Summary is not reported in the editor, and the
other way round.

## What changes

- **Inspection**: a value that an acceptance covers (`Acceptances#covers`, the rule of the Summary) is not reported. A
  value worse than the one accepted is, and its description says at which value it was accepted.
- **Option "Report accepted values"** of the inspection, off by default: they are reported, marked as accepted.
- **Hints**: with **Only values beyond a threshold**, a covered value does not count as beyond one. Without that
  option every value is shown, as before, with its threshold.
- **Quick fix "Accept \<metric> \<value>..."**: asks for an optional reason, as **Accept...** of the Summary, and
  writes the same entry. It names the metric because an element can have several problems on its name, and the IDE
  merges the fixes that have the same text.
- The open files of the project are highlighted again when its acceptances change (`BaselineListener`).

## The key of an element

An acceptance names its element by the key of its row in the results, so the editor needs that key from the PSI:

- **The same code as a run.** `FileRowKeys` gives the keys of the rows of a file: for Java, the elements of
  `FileElements` with the name that `MetricsRun` files them under (moved out of it to be shared); for another language,
  a new method of `LanguageSupport`, which Kotlin answers from the rows that its computations use. So the `<init>` row
  of a class, the accessors, the extensions, the members of an object expression and the `#2` of a repeated key are
  those of a run.
- **Elements with the same name.** When two files declare the same key, a run qualifies both (`p.Util [app]`,
  `RowKeys`). The editor measures one file and does not look for others while it highlights.

### Reading

An acceptance applies to an element if its key is the plain one, or the plain one with any of the qualifiers that the
origin of the element can get (`RowKeys#possibleQualifiers`), as a partial run is already matched with the acceptances.
If several apply, the value is covered when any of them covers it. No search is needed, only a few lookups for each
value beyond a threshold, and none in a project without acceptances.

What this gives up: an acceptance with a plain key, made before another module had an element of that name, still
applies in the editor to both elements, while a run of the whole project reports them again under their qualified keys.
Finding that out would take a search of the project for each accepted value in each pass.

### Writing

The quick fix must write the key that a run of the whole project gives, or the Summary would not find it. Here a search
is affordable, as it happens once, on request and with a progress that can be cancelled: the files with the name of the
outermost declaration (from the word index), of the same package, that a run would visit (`TraversedFiles`) and that
have a row of the same level with the same key. With none, the key is the plain one; otherwise, the one that
`RowKeys#qualifiers` gives among them. The file class of Kotlin has no name in the code to look for: it is looked for
among the files with its name, and those that write it, as `@file:JvmName` does.

What is accepted from the results of a run of part of the project (a module, a directory, the changed files) goes
through the same search, as such a run does not know the elements it did not measure: **Accept...**, **Create Baseline
from This Run** and `--update-baseline` with a scope (`ProjectRowKeys#ofRows`). It takes the place of what was accepted
under the other keys the element can have. While the IDE indexes, the two actions wait for it to end, and say so. A run
of the whole project already has those keys.

## Reading the file of the acceptances

The platform reads the file when it creates the service, which the first to ask for it waits for. A highlighting pass
runs in a read action, and must not wait there: 0.1.5 fixed a freeze around that first reading.

- **While typing**, the pass takes the acceptances only if the service exists. If not, it asks for it in another
  thread, outside a read action, reports without acceptances meanwhile, and the files are highlighted again when they
  are read. It happens once for each project opened.
- **In batch** (Inspect Code, the inspections of a commit) nothing would correct the report later, so it does wait, as
  it already does for the profiles and the measurement settings of the project, which are read the same way. The first
  reading tells no listener, which was what made the freeze.

## Several problems at once

The fix is a `BatchQuickFix`: in the results of **Inspect Code**, applied to a group it asks for one reason, accepts all
the values in one change of the file, and removes those problems from the results. Without it the IDE would open a dialog
for each value.

It accepts the value the code has at that moment, not the one of the last highlighting. The preview is a text: a preview
applies the fix to a copy of the file, and this one writes to the project. It is not offered when the file of the
acceptances has a format this version does not know (`ProjectBaseline#isWritable`), nor for a value already accepted.
The source file does not change, so it is offered in a read-only one too.

An acceptance is removed as before, with **Remove Acceptance** in the results.

## Tests

- Accepted, worse, better and no longer accepted, in Java and in Kotlin; the option; the hints with and without theirs.
- In a project just opened, a pass while typing does not wait for the file, and Inspect Code does.
- The keys of the editor and those of a run of the same files: overloads, anonymous and local classes, `<init>`,
  accessors, extensions, the file class with and without `@file:JvmName`, a companion object and repeated keys.
- Two modules with the same class: an acceptance of a run of both applies to its element only, and the fix writes
  the key of that run.
- The fix writes the entry that **Accept...** writes; cancelled, it writes nothing; with several problems it asks once;
  it is not there with a file of a newer format.
- Accepting and removing highlight the open files again without an edit.
- The performance test, with every value accepted.
