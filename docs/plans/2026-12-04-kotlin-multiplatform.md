# Kotlin scripts and the non-JVM source sets of multiplatform projects

## Problem

A run measures only Kotlin source files of the JVM platform. The `.kts` scripts and the Kotlin of the other
platforms of a multiplatform project (`commonMain`, `jsMain`, `wasmJsMain`, `iosMain`, `nativeMain`...) add nothing,
although in a multiplatform project most of the code is in `commonMain`.

## Settings

**Settings | Tools | Stau Metro** gets a Kotlin group with three options, all off by default; with them off a run is
what it was.

- **Measure Kotlin scripts (.kts)**: the scripts, but for the Gradle ones.
- **Include Gradle scripts (.gradle.kts)**: `build.gradle.kts`, `settings.gradle.kts`, precompiled script plugins...;
  enabled only with the first one, which it needs.
- **Measure Kotlin of other platforms**: the Kotlin of the modules whose platform is not the JVM.

The card asks for "an option"; scripts and other platforms are separate concerns (a multiplatform project may want
`commonMain` without its build scripts), and Gradle scripts have to be asked for apart anyway, so there are three
check boxes. They are read when the run asks, as **Measure generated code** is. Changing them restarts the editor
highlighting, so that the hints follow.

## Which files

`KotlinLanguageSupport.handles` (through `KotlinFiles.isMeasured`): a Kotlin file of the JVM that is not a script, as
before; a script if scripts are measured (a `*.gradle.kts` only if Gradle scripts are too); a source file of another
platform (the target platform of its `KaModule` is not the JVM) if other platforms are measured.

The IDE analyses a script only when it has a script configuration (a Gradle script after the Gradle sync), and
`AnalysisScope` leaves out the files that `ProblemHighlightFilter` rejects. A measured script is traversed anyway:
`LanguageSupport` gets two hooks, the files of a search scope that a support measures although the filter rejects
them (Kotlin: the measured `.kts` files, from the file name index) and whether it measures such a file;
`TraversedFiles` adds them to the files of the scope, as it adds the generated sources. Without a configuration the
references of a script do not resolve, so the metrics that resolve (calls, response, Halstead operands) count less.

The file counts of Kotlin (`module.kotlin-files`, `project.kotlin-lines`...) count a script when the settings measure
it.

## The Java view

The light classes, the `PsiClass` that Java sees for Kotlin, exist only for the source files of the JVM: for a script
and for a file of another platform `KtFile.getClasses()` is empty (`KtFileClassProviderImpl`). So those files have no
nodes in the dependency graph, no methods that Java sees and no hidden functions. Every metric computed on that view
leaves them empty, and says so in its help:

- methods: times called (and its product and test variants), overrides, implementations, access to foreign data;
- classes and interfaces: every metric of the dependency map (coupling, dependencies, dependents, cycles, package
  dependencies, level order...), the hierarchy (DIT, NOC, subclasses, interfaces implemented, implementations,
  subinterfaces), the operations (CSO, added, inherited, overridden, ISO; the file class row included), the inherited
  attributes and the sizes that add them (CSA, CSOA, ISOA), access to foreign data, and the tests (test methods and
  assertions of a class);
- packages, modules and the project: root and leaf classes, encapsulation, the tests (test cases, test methods,
  assertions), and the metrics that Java computes from the dependency map, the inheritors or the classes of the
  graph (Martin's package metrics, package dependencies and cycles, the MOOD factors).

The gate is explicit, not left to the absence of nodes, so that a value is never a guess (access to foreign data
would count every attribute as foreign, the leaf count would take every class for a leaf): `KotlinFiles.hasJavaView`
says whether a file has the view, `KotlinJavaView.needs(Metric)` which metrics need it. The Kotlin measures and
contributions of those metrics skip a file without the view; `LanguageSupport.hasJavaView(PsiFile)` lets
`VisitingAccumulator` skip it for the Java accumulators that see Kotlin through `processSupportFile`, and the
dependency map does not walk it. The help of each of those metrics gets a note from the language support
(`LanguageSupport.helpNote`), in English and Spanish, so it shows only with the Kotlin plugin.

Everything else is computed from the Kotlin tree and its resolution, and has the values it has for the JVM: lines,
comments, complexity, statements, Halstead, calls and response, cohesion, attributes, commands and queries, the class
counts, the methods and lambdas, the documentation.

## Keys

A file of another platform has the keys of the JVM (`p.C`, `p.KKt.f()`, `p.KKt` for its file class). An `expect class
C` in `commonMain` and its `actual class C` in `jvmMain` and `iosMain` have one key, and the run qualifies them as any
two declarations with one key (MTR-26, MTR-30): with the module, which is the source set in a project imported from
Gradle (`p.C [shared.commonMain]`, `p.C [shared.jvmMain]`), or the module and the source root when one module has
several.

## Scripts

A script is a file whose top-level declarations are those of its body (`KtScript.getDeclarations()`): its functions,
properties and classes, and its statements (`KtScriptInitializer`). Java sees a class for the script, named after the
file (`Build_gradle` for `build.gradle.kts`, `p.Tool` for `p/tool.kts`: `KtScript.getFqName()`), so:

- the script has the file class row (MTR-101) when it has top-level code (a function, a property or a statement),
  with that name as key and the file as element; its code is that top-level code, the statements included (they are
  the constructor of that class), for the lines and the response;
- its functions and accessors are `Build_gradle.f()`, `Build_gradle.x.get()`, and the members of the object expressions
  and local classes of its property initializers and statements `Build_gradle$1.g()`;
- its classes are nested in that class: `Build_gradle.C`, `Build_gradle.C.m()`; they are not top-level classes.

Two `build.gradle.kts` of two modules have the same key and are qualified with their modules.

## Tests

- `KotlinLanguageSupportTest`: which files are measured with each option, which have the Java view, which scripts are
  listed for the traversal, and which metrics get the note in their help.
- `KotlinScriptsTest`: the rows, keys and values of a `.kts` and a `.gradle.kts`, the file class row, the Kotlin file
  counts, the traversal of a script that the IDE does not analyse, and a run of every metric over scripts without
  failures and without values of the Java view for them.
- `KotlinMultiplatformTest`: a simulated multiplatform project (`shared.commonMain` common, `shared.iosMain` native and
  the test module, of the JVM, as `shared.jvmMain`); with the option off nothing of the other platforms has a row;
  with it on the `commonMain` and `iosMain` rows are told apart from those of the JVM by their source set; the same
  code in a JVM and a common module gives the same values for every metric that does not need the Java view and none
  for every metric that does (but the zero of the project and module rows, which exist whatever they hold), without
  failures.
- Settings: the state with the new options (`StauMetroConfigStateTest`) and the configurable, with the Gradle option
  enabled only with the scripts (`StauMetroConfigurableTest`); the help note (`MetricHelpRendererTest`).
