# Non-blocking read actions in a metrics run

## Problem

Every step of a run (`MetricPass#begin`, the processing of one file by every metric, `MetricPass#end`) runs in
`SmartReadAction`, a blocking read action (`ReadAction.computeBlocking`). A write action that the user starts while
a step is in progress (typing, saving) waits until the step ends, and the editor freezes for that long: for a large
file under the full profile, or for the end of an accumulator that walks a dependency graph, that is visible.

The read actions must yield: a pending write action cancels the step in progress, the write runs, and the step runs
again. That is only correct if a step that runs twice publishes nothing twice and nothing of the interrupted attempt.

## What survives a step

A step reads PSI and changes three kinds of state that outlive it.

1. **Values posted to the run.** Measures (`MethodMeasure`, `ClassMeasure`, `LanguageMeasure`) and the end of an
   accumulator post values to the `MetricsRun` as they go. Posting the same key again replaces the value, but an
   attempt interrupted after a write that changed the file may have posted rows that no longer exist.
2. **The state of an accumulator between files.** This is what each accumulator keeps:

   | Accumulator | State kept across files |
   |---|---|
   | `RowCountAccumulator` (14 calculators: class, method, lambda, test, Javadoc, comment, file measure, file type and module counts) | `RowCounts`: the rows created (a `LinkedHashSet`) and a count per row (`CountsByKey`) |
   | `RowRatioAccumulator` (7 calculators: average cyclomatic complexity, comment and true comment ratio, encapsulation, percent Javadoced, test ratio, file type comment ratio) | `RowRatios`: the rows and a numerator and a denominator per row |
   | `AbstractHidingFactorProjectCalculator` (MHF, AHF) | classes and package-visible members per package, number of members, public members and classes, total visibility, the support classes already counted |
   | `MethodInheritanceFactorProjectCalculator`, `AttributeInheritanceFactorProjectCalculator` | inherited and available, the support classes already counted |
   | `CouplingFactorProjectCalculator` | classes and couplings, the support classes already counted |
   | `PolymorphismFactorProjectCalculator` | overrides and possible overrides, the support classes already counted |
   | `NumPackagesCalculator`, `NumModulesInProjectCalculator` | the set of packages or modules seen |
   | `AbstractPackageCouplingCalculator` (Ca, Ce, A, I, D) | classes, abstract classes and efferent couplings per package, the afferent classes of each package, the support classes already counted |
   | `PackageDependencyCalculator` | the set of packages seen |
   | `VisitingAccumulator` (base of all of them) | the visitor, reused for every file; the row contribution of each language support (a cache) |

   An interrupted `processFile` leaves partial increments behind, and the retry would count them again. The visitor
   is not safe to reuse either: a `JavaRecursiveElementVisitor` keeps a stack of the reference expressions it is in,
   which an exception in the middle of a walk leaves dirty.

   `start` only keeps the context and creates the project row. `finish` must not change any of it, but
   `AbstractHidingFactorProjectCalculator#finish` adds to `totalVisibility`: a second `finish` would add again.
3. **Caches of the file in progress.** `CurrentFileCache`, the Kotlin `FileRows` and `FileHalstead`,
   `RelativeLinesOfCodeCalculator` and `InheritorMap` keep data while the run stays in the same `PsiFile`, and drop it
   when the file changes. A retry is the same `PsiFile` after a write that may have changed it: the data would be
   stale. `MetricsRun` keeps the method signatures of the file in progress the same way, but the runner already drops
   them around each file.

The measures themselves keep nothing across files (their visitors are local to each call), and the run inputs are
safe: `DependencyMap` is built before the traversal (see below), `ClassReferenceCache`, `MethodCallMap` and
`InheritorMap` store an answer only once its search has completed, and `ComponentGraph` stores only finished
components and reachable counts, so a cancellation in the middle leaves nothing partial.

The dependency map is built per file in `SmartReadAction` too, before the traversal. Its insertions are set
insertions (idempotent), but an attempt interrupted by a write that changed the file would leave classes of the old
PSI in the map.

## Design

### The read action

`SmartReadAction` becomes non-blocking: `ReadAction.nonBlocking(...).executeSynchronously()`, still in the thread of
the run, still waiting for smart mode before each attempt and checking it inside. The platform cancels the attempt
when a write action is about to start, waits for it to end and calls the action again; once the action returns, its
result stands. The action must therefore publish nothing before it completes, or publish it last, in a
non-cancelable section. On the EDT (tests only) it stays blocking: nothing can interrupt it there anyway.

### A step publishes only when it completes

In `MetricsRunner`, a step of one metric is:

1. drop what an interrupted attempt of this step left: the pending values and the staged changes of the accumulator;
2. run the work, isolated as today, but keeping a failure instead of reporting it (a failure seen while the read
   action is being cancelled is taken as the cancellation);
3. in a non-cancelable section: commit the staged changes, post the pending values to the run in order, and only
   then count and log the failure (the first failure of a metric is still the one logged with its stack trace).

The values go to a per-metric buffer (a `ResultSink` that records the calls) instead of straight to the run. A value
that the run rejects while being posted is a failure of the metric for that step, as it was when the computation
posted it.

A file is one read action for all the metrics, as today, but each metric commits as soon as it has processed the
file. An attempt that a write interrupts resumes with the first metric that had not processed the file: the work of
the metrics before it is not lost, and a file that takes long under many metrics still progresses between writes. A
write that changes the file between two attempts means that some metrics measured the old content and the rest the
new one; that is the same kind of inconsistency the run already has across files, which it reads at different
moments.

The end of a run is one read action per accumulator, as today. `finish` must leave the state unchanged, so that it
can run again; its values wait in the buffer like the others. What makes an end long is the dependency graph
(components, transitive counts), and `ComponentGraph` keeps what it has finished, so an end that runs again resumes
that work instead of repeating it.

### Staged accumulator state

`RunAccumulator` gets two default methods, `commit()` and `rollback()`, which the runner calls after a step
completes and before a step runs again. The default does nothing, which suits an accumulator without state.

`VisitingAccumulator` implements them over a `Staging`: every part of the state that it and its subclasses keep
across files is created from it (`StagedCount` for a number, `StagedSet` for a set, `CountsByKey` for counts per key).
A part keeps the changes of the step in progress apart; reads see both; `commit` merges them, `rollback` drops them.
`rollback` also drops the visitor, so that a walk cut in the middle never leaves its state to the next one. The table
above becomes:

- `RowCounts`, `RowRatios`: rows in a `StagedSet` (insertion order kept), counts in `CountsByKey`.
- The project factors and package couplings: their numbers become `StagedCount`, their sets `StagedSet`, their maps
  of counts `CountsByKey`; the afferent classes of each package become a set of (package, class) pairs plus a count
  per package.
- `AbstractHidingFactorProjectCalculator#finish` works on local variables.

No metric is rewritten: only the declarations of their state change, and the code that reads and writes it keeps
its shape. Tests that drive a `MetricPass` or an accumulator directly, without commits, still see every change.

### Caches of the file in progress

A small `FileInProgress` replaces the "same `PsiFile`" checks: the data is dropped when the run moves to another
file and also when the PSI modification count has changed since it was kept. PSI cannot change inside a read action,
so within an attempt the caches work as before; after a write that changed PSI the retry computes them again.

### The dependency map

While the build collects a file, the map stages what the file adds (the named classes with their top-level class,
and each use with its packages and test flags, all worked out in the read action) and adds it to its maps at the
end of the file, in a non-cancelable section; the failure of a file is logged there too. A direct `collect` outside
the build adds at once, as today.

## Decisions

- **No fallback to a blocking read.** A step that takes longer than the pauses between writes (continuous typing over
  a very large file) keeps restarting until the user pauses. The platform's non-blocking read actions behave the same
  way, and resuming at the first metric that had not processed the file keeps the lost work to one metric.
- **Granularity.** One read action per file, as today, rather than one per file and metric: a non-blocking read action
  costs more than a blocking one, and the full profile has 303 metrics.
- **Buffered values rather than undo.** The run replaces values by key, but undoing them would need the previous
  value of each key; the buffer is simpler and keeps the order of the posts.

## Tests

- The golden fixture of `AllMetricValuesGoldenTest` (Java and Kotlin, three modules, every built-in metric) run with
  every metric wrapped so that the first attempts of its begin, of the first file it processes or measures and of its
  end are interrupted by a real write action, once before the work and once after it: the values equal those of a
  run without writes.
- A measure interrupted by a write that renames the method it was measuring: no value is left for the old name.
- The dependency map interrupted on every file: the same dependencies as a build without writes.
- `CurrentFileCache` computes again after a PSI change in the same file.
- The runner tests that described the blocking behaviour (a write waits for the file in progress) now describe the
  new one: the write runs before the file ends and the file is processed again; a metric that had processed it is
  not called again.

## Measurement

`./gradlew test -Pbenchmark=true` before and after, comparing `metrics-run.txt` (time of the full and the quick
profile) and `value-digests.tsv` (which must be identical).

### Results

Both runs on the same machine, which other builds were loading at the time, so the run times vary widely between
runs of the same build.

| | Before | After |
|---|---|---|
| Full profile (303 metrics), median of 5 | 186973 ms (137441 to 221641) | 239782 ms (189275 to 428526) |
| Quick health check (25 metrics), median of 5 | 42025 ms (23423 to 56878) | 34780 ms (30858 to 61380) |
| Full profile, time outside the metrics | 679 ms | 2910 ms |
| Quick health check, time outside the metrics | 297 ms | 2276 ms |
| `value-digests.tsv` | | identical |

The values are the same. The time outside the metrics grows by about 2 s per run: a non-blocking read action per
file costs more than a blocking one, and the values a step reports now reach the run after the step, outside the
timed computation, instead of inside it. The medians are within the spread of the runs: only runs on a quiet
machine can show a difference of a few percent.
