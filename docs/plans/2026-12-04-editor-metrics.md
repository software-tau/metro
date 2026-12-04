# Metrics in the editor: hints over each method and class, and a threshold inspection

## Goal

See the metrics while writing code, without starting a run or opening the results tool window:

- **Hints** above the declaration of each method, class and interface with a small set of metrics, and, when a value
  goes beyond a threshold, which one and of which level: `v(G) 12 > warning 10 · CogC 8`.
- **An inspection**, *Stau Metro: threshold exceeded*, that reports the elements whose values go beyond the thresholds
  of a profile, so that they show in the Problems tool window and in **Code | Inspect Code**.

Both work for Java, and for Kotlin when the Kotlin plugin is enabled.

## Platform API

- Hints: a **declarative inlay hints provider** (`codeInsight.declarativeInlayProvider`) that places its hints with
  `AboveLineIndentedPosition`, as the inferred annotations of Java are shown. Code vision was the other candidate; the
  declarative provider was chosen because it is registered per language (Java in `plugin.xml`, Kotlin in the optional
  `stau.metro-kotlin.xml`), because each metric can be an option with its own default, switched on and off in
  **Settings | Editor | Inlay Hints | Other | Java / Kotlin | Stau Metro metrics**, and because the platform has a
  test fixture for it. Each language has its own provider id (`stau.metro.java`, `stau.metro.kotlin`), as every
  provider of the platform does; the implementation class is the same and does not use Kotlin classes.
  `AboveLineIndentedPosition` is still marked experimental, and the plugin verifier lists it: if it changes, only
  `MetricsInlayHintsProvider` places the hints.
- Inspection: one `LocalInspectionTool` registered once in `plugin.xml`, without a language, so that it has a single
  entry and a single set of options; it is available only for a file that a run would measure (a Java file, or a file
  that a `LanguageSupport` handles, which for Kotlin is registered in the Kotlin descriptor). Without the Kotlin plugin
  nothing Kotlin is loaded and the inspection and the Java hints work as before.

## Which metrics are local

Only metrics whose value for an element comes from the code of the element itself are computed in the editor: no
run inputs other than the per-file caches (`CurrentFileCache`, the Kotlin file rows), no searches for callers or
inheritors, no dependency map and no walk of the inheritance tree. Resolving names inside the element is allowed (it
is what highlighting does anyway). The list lives in `stau.metro.editor.LocalMetrics`:

| Level     | Local metrics |
|-----------|---------------|
| Method    | `cc`, `ev`, `iv`, `cognitive-complexity`; `nbd`, `conditional-nesting-depth`, `loop-nesting-depth`, `control-density`; `loc`, `ncloc`, `cloc`, `jloc`, `rloc`, `comment-ratio`, `true-comment-ratio`, `todo-comments`; `statements`, `executable-statements`, `branch-statements`, `control-statements`, `loop-statements`, `return-points`, `exceptions-caught`, `exceptions-thrown`, `null-checks`, `type-casts`, `assert-statements`, `method-calls`, `expressions`, `parameters`, `type-parameters`; `halstead-*`; `qcp-*` |
| Class     | `wmc`, `ocavg`, `ocmax`, `osavg`, `osmax`, `opavg`; `loc`, `ncloc`, `cloc`, `jloc`, `comment-ratio`, `true-comment-ratio`, `todo-comments`; `statements`, `constructors`, `inner-classes`, `type-parameters`, `commands`, `queries`, `naac`, `lcom`; `javadoc-field-coverage`, `javadoc-method-coverage`; `halstead-*` |
| Interface | `loc`, `ncloc`, `cloc`, `jloc`, `comment-ratio`, `true-comment-ratio`, `todo-comments`, `commands`, `queries`, `type-parameters`, `isa`, `javadoc-field-coverage`, `javadoc-method-coverage` |

Left out, and documented in the inspection description:

- callers and overriding: `method.times-called*`, `method.overrides`, `method.implementations`;
- the inheritance tree: `class.dit`, `class.noc`, `class.subclasses`, `class.interfaces-implemented`, the inherited and
  overridden operations and attributes (`noac`, `noic`, `nooc`, `naic`, `cso`, `csa`, `csoa`, `interface.iso`,
  `interface.isoa`), `interface.implementations`, `interface.subinterfaces`;
- the test metrics (`class.test-methods`, `class.test-assertions`), which judge a class by its superclasses;
- coupling and dependencies: `cbo`, `rfc`, `mpc`, the dependency, dependent, cyclic, package and level-order metrics;
- every package, module, file type and project metric.

Those stay with **Calculate Metrics**.

## How the values are computed and cached

- The calculators are reused as they are, through `MetricPass` (the same object a run uses for one metric): prepare,
  begin, process the file with its `FileElements`, end, with a sink that keeps the value of each element. A Java file
  is measured by the `MethodMeasure`s and `ClassMeasure`s; a Kotlin file by the `LanguageMeasure` of the Kotlin
  support, which reports each row with its declaration. So the editor shows exactly the value a run gives.
- Each batch of metrics of a file uses a fresh `SimpleRunContext` over the file alone, so the per-file inputs are
  shared by the metrics of the batch and nothing outlives it.
- The values are cached per file in the file's user data, stamped with the modification stamp of the PSI file: an
  edit of the file drops them, an edit elsewhere does not. Inside one version of the file each metric is computed at
  most once (two threads may race, and the second result is dropped), so the hints and the inspection share it. A
  metric that resolves names (Halstead, LCOM, method calls) is refreshed when its own file changes.
- A metric that throws on a file is logged as a warning and gets no values for that version of the file; a
  cancellation goes through.

## Thresholds

- The hints use the thresholds of the **last used profile** (the one Calculate Metrics selected last). The profile
  only gives thresholds there: the metrics shown are the ones switched on in the inlay settings, whether or not the
  profile enables them.
- The inspection has two options: the **profile** (by default the last used one, else any prebuilt or user profile;
  a profile that no longer exists falls back to the last used one) and **only error thresholds**. It checks the local
  metrics that the profile enables and that have a threshold.
- Thresholds are read through `ThresholdResolver` into a snapshot taken once per pass of the editor.
- When a profile is saved or reloaded (`PROFILE_CHANGED`), when another profile is selected (a new topic,
  `PROFILE_SELECTED`) or when the plugin language changes, the daemon is restarted for the open projects, so the hints
  and problems follow at once.

## Hints

Options (all in the inlay settings, per language), in this order in each hint:

| Option                         | Metrics                         | Default |
|--------------------------------|---------------------------------|---------|
| Cyclomatic complexity          | `method.cc`                     | on      |
| Cognitive complexity           | `method.cognitive-complexity`   | on      |
| Nested block depth             | `method.nbd`                    | off     |
| Source lines of methods        | `method.ncloc`                  | off     |
| Weighted method complexity     | `class.wmc`                     | on      |
| Source lines of classes        | `class.ncloc`, `interface.ncloc`| off     |
| Only values beyond a threshold | (filter)                        | off     |

A hint goes above the first line of the declaration after its doc comment, indented as that line. Its text is in the
plugin language; the tooltip names the metrics and the profile.

## Inspection

- One problem per crossing, on the name of the element (or the keyword that stands for it: `constructor`, `get`,
  `object`), at the severity of the inspection (warning by default), with the metric, the value, the level and the
  limit: `Cyclomatic Complexity is 23: beyond the error threshold (> 20)`.
- Suppression is the standard one of each language: `@SuppressWarnings` or `@noinspection` in the doc comment in
  Java, `@Suppress` in Kotlin.
- Display name, group and description follow the IDE language (they come from the plugin descriptor); the messages
  and the description shown in the settings follow the plugin language.

## Performance

`EditorMetricsPerformanceTest` generates a Java file of about 10,000 lines (250 methods of 38 lines with nested
control flow, in 5 classes) and its Kotlin twin, and computes the hints of the default options with an empty cache.
The limit is **1.5 s** for the best of five runs after a warm-up (on a developer machine it takes from under a hundred
milliseconds for the Java hints to a few hundred for the Kotlin inspection; the margin covers slow CI agents). The same test checks that a second collection on the unchanged file reuses
the cache, and that the inspection over the same file with the Quick health check profile stays under the same limit.

## Tests

- Local metrics: every local metric gives in the editor the values a run gives, on a Java and on a Kotlin fixture;
  the cache is reused and dropped on an edit; a non-local metric is not computed.
- Hints: texts, positions and options for Java and Kotlin, crossings of each level, the "only beyond" option,
  Spanish texts, and an end-to-end check through the platform's declarative hints fixture.
- Inspection: problems for Java and Kotlin, the profile option, the "only errors" option, metrics disabled in the
  profile or not local, and suppression in both languages.
- Registration: providers for Java and Kotlin with the options of `HintOption`, the inspection and its descriptions.
- Profile selection: the new topic is published when the selection changes.

## Out of scope

- Checking the plugin with the Kotlin plugin disabled (`tools/kotlin-off/run-without-kotlin.sh`) needs a running
  IDE; the demo README lists what to look at.
