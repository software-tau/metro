# Change frequency in the Summary

## Goal

The Summary orders the hot spots by how far they go beyond their thresholds, which does not say which ones to fix
first: a complex method that changes every week costs more than one just as complex that nobody has touched for years.
In a project with Git, the Summary also shows how many commits changed the file of each hot spot in the last months,
and a priority that combines both, to sort by. Without Git the Summary is as it was. The default order, the hot spots
and the exit codes of the CI command do not change.

## What it shows

Two columns, between **Excess** and **Beyond thresholds**:

- **Commits**: the commits of the period that changed the file of the element.
- **Priority**: `HotSpot#maxExcess() × commits`. An excess of +150% in a file with 12 commits is 18. A file that no
  commit changed has priority 0 whatever its excess, also an infinite one.

The column is not called "Changes": in a comparison the Summary already has a **Change** column (New, Worse).

Both sort as the others do, by a click on the header, the largest first. Sorting by **Priority** is the order that
combines complexity and change; there is no other control for it.

An element without a value (below) shows an empty cell and goes after all the others when the largest go first. A
class listed only for its methods is empty too, as in the other columns, and sorts by its worst method.

## How the commits are counted

One `git log` per repository, never one per file or per method:

```
git log --no-merges --topo-order --full-history --no-show-signature --since=<date>T00:00:00 -M --name-status -z
        --format=tformat:>%h <commit> -- '*.java' '*.kt' '*.kts'
```

- **Granularity: the file, not the element.** `git log -L` per method would tell the commits of each one, at the cost
  of a process that rewalks the history for each hot spot. The tooltip of the cell and the help say that the count is
  of the file, so that all the hot spots of a file have the same one.
- **Merges** are left out: their changes are already in the commits they merge. With paths given, Git leaves out by
  default whole branches that did not change the final result; `--full-history` keeps them.
- **Renames are followed** inside the period. The log goes from the newest commit to the oldest: at a rename from `A`
  to `B`, the older commits of `A` count for the file that `B` is today. A rename source is always a path that the
  commit removes, so no other entry of that commit names it and the entries can be read one by one. Git pairs a removed
  and an added file by their likeness (50% or more, its default), so a file rewritten while it was moved starts again.
- **The paths** are limited to the Java and Kotlin files, plus the extensions of the files asked about (a language
  added by another plugin), which keeps the output and the search for renames small.
- **Period**: 12 months by default, from the start of the day, by the date of the commit (not of its author, which a
  rebase keeps).

| Case | What is shown |
| --- | --- |
| A file with no commit in the period, or not committed yet | 0 |
| A repository without commits | 0 for its files |
| A file outside every repository of the project | Empty |
| A package, a module, a file type or the project | Empty: which files count for them is another question |
| A **shallow clone** | Empty for its files, and a notice above the Summary says why: the count would be false |
| Git fails | The same, with the message of Git |
| Several repositories, also one inside another | Each file counts in the innermost one that holds it |
| No file has a value | No columns |

**Partial clones** (`--filter`) lack objects that Git downloads when it needs them, and a count in the background must
not download the history of a large repository. In a clone without old file contents (`blob:...`) only the renames that
do not change the file are followed (`-M100%`), which needs no contents: checked with `GIT_TRACE`, `-M` made Git
fetch and `-M100%` did not. In one without old folders (`tree:0`) or with another filter, no count is possible without
downloading, so it is treated as a shallow clone.

## Design

- `stau.metro.frequency`, without any class of Git:
  - `CommitCountProvider`, the extension point `stau.metro.commitCountProvider`: whether the project has repositories
    (cheap, for the EDT) and the commits of some files since a date. Same pattern as `ChangedFilesProvider`.
  - `CommitCounts`, its answer: the commits by file, and the problems, in the language of the plugin.
  - `ChangeFrequency`, what the Summary and the exports read: the commits by hot spot, the date they are counted
    from, the problems, and the priority. Immutable, without PSI.
  - `ChangeFrequencyCounter`: finds the file of each hot spot from the pointer of its row, each in a short read action
    of its own, and asks the provider with no read action held.
- `stau.metro.git`, registered in `stau.metro-git.xml`:
  - `GitCommitCountProvider`, and `GitCommitLog`, which runs the commands and reads the output.
  - `GitCommitCache`, a project service: the counts of each repository, for its current commit, date and extensions. A
    refresh of the Summary, or a new run on the same commit, only asks Git for the current commit.
- `HotSpot`, `HotSpotFinder` and `HotSpotReport` do not change: the frequency depends on the date and on the history
  and not on the code, so it is kept apart from what the quality gate and the baseline read.
- **After the results, never before them.** `MetricsDisplay` shows the update as until now and then counts off the EDT
  (`BackgroundWork`, cancelled by a newer update and with the tab). When the count is ready the Summary takes it,
  keeping the selection, the expanded classes, the sort and the scroll. The columns appear with the first count of a
  tab; from then on a new run keeps them, with the previous numbers until the new ones come, so that they do not come
  and go nor lose their widths.
- `HotSpotTableModel` has a fixed number for each column, and the table makes only those that the results have, in the
  order they are shown. The sort keys then name the same column whatever others there are.
- **Settings | Tools | Stau Metro**: an option to count the commits, on by default, and the months, from 1 to 120. The
  option exists because the count runs Git without being asked, which a very large repository may not want. Without
  the Git plugin neither is shown.

## Exports

- **JSON**: in `summary`, `commitsSince` (the date) and, in each hot spot with a value, `commits`. The members are
  missing when there is no count, so `format.version` stays at 1. The priority is not written: it is
  `max(crossings.excess) × commits`, and `docs/json-export.md` says so.
- **HTML**: the two columns in the Summary, and a line that says what they are and since when.
- **CSV, XML, SARIF, SonarQube**: unchanged.
- An export writes the count that the Summary shows at that moment.
- **The CI command does not count commits**, in none of its formats. Its value would change with the date and not with
  the code, and CI services check out shallow clones by default.
- **Copy** and **Copy as Markdown** take the columns shown, so they include both.

## Out of scope

- A metric of the catalog with thresholds, or a condition of the quality gate.
- Authors, ages and other analyses of the history.
- Values for packages, modules and the project.

## Tests

- `GitCommitCountProviderTest`, over repositories made with the `git` command: several commits, merges, a branch that a
  merge discarded, renames (one, a chain, a name used again), commits before the period, files not committed, names
  with spaces and accents, a repository without commits, a nested repository, a shallow clone, partial clones, and the
  cache.
- `ChangeFrequencyTest`: the priority and its limits.
- `HotSpotTableModelTest`, `HotSpotTableTest`: the columns with and without data, the sort by each
  one, the rows without a value, and what is kept when the count arrives.
- `CommitsOfTheSummaryTest`: the results are shown before the count ends, a newer update cancels it, and nothing is
  asked without a provider or with the option off.
- JSON and HTML with and without the data; the settings.
