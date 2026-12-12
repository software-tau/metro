# Kotlin coroutine risk metrics (MTR-172)

The **Kotlin idioms** profile (`docs/plans/2026-12-04-kotlin-idiom-metrics.md`) counts `suspend` functions but says
nothing about the uses of coroutines that leak work or block threads. This plan adds three counts of such uses:
`GlobalScope`, `runBlocking` in production code, and `async` whose result nobody awaits. They are Kotlin only and are
declared in `KotlinMetrics`, so they exist only while the Kotlin plugin is enabled.

What exists today (checked in `KotlinMetrics`, `metrics-catalog.xml` and the bundles): nothing about coroutines but
`*.suspend-functions`.

## Definitions

Each metric counts calls, and whether a call counts depends only on the call and the code around it, never on the row
it is measured in. So every level counts the same calls over a different piece of code:

- **Method**: the code of the method row (`KotlinCode`), its lambdas, local functions and object expressions
  included; for an `<init>` row, the initialization of its class. A method without a body has no value.
- **Class**: the code of the class itself, as `class.not-null-assertions`: its functions, accessors, initializers and
  enum entry bodies, without the nested classes that have a row of their own. The file class row (`p.KKt`) has the
  value of the top-level functions and properties of the file. An interface has no value.
- **Package, module and project**: every call of the Kotlin files of the package, module or project, through a
  `RowContribution` as `package.suspend-functions`. A Java file gives no row, so a package of Java files has no value;
  the project always has its row, 0 without Kotlin.

| Concept | Ids | Abbr. | Definition |
|---------|-----|-------|------------|
| `global-scope-uses` | `method.`, `class.`, `package.`, `module.`, `project.global-scope-uses` | GlobalScope | Each call of `launch`, `async` or `produce` whose receiver is written as a name that resolves to the object `kotlinx.coroutines.GlobalScope` (`GlobalScope.launch { }`, `kotlinx.coroutines.GlobalScope.async { }`, an import alias of it), and whose name resolves to `kotlinx.coroutines.launch`, `kotlinx.coroutines.async` or `kotlinx.coroutines.channels.produce`. |
| `run-blocking-calls` | `method.`, `class.`, `package.`, `module.`, `project.run-blocking-calls` | runBlocking | Each call whose name resolves to `kotlinx.coroutines.runBlocking`, in a file that is not under a test source root (`TestSources#isTest`, the notion of test code of every other metric of the plugin), and not inside a top-level `main` function: `fun main()` or `fun main(args: Array<String>)` (`suspend` or not, a `vararg` parameter too), declared in the file, with no receiver. |
| `async-without-await` | `method.`, `class.`, `package.`, `module.`, `project.async-without-await` | AsyncNoAwait | Each call whose name resolves to `kotlinx.coroutines.async` and whose `Deferred` the same function leaves unawaited (see below). |

### Which calls are resolved

The tree tells the candidates and only those are resolved (`KotlinTargets`), so a file without them costs one walk:

- a call is a candidate only if its callee is a simple name `launch`, `async`, `produce` or `runBlocking`;
- for `GlobalScope`, only the candidates `launch`, `async` and `produce` whose receiver is a name or a qualified
  name (`a.b.GlobalScope`); then the callee and, if it is one of the three functions, the name of the receiver;
- for `async`, the selector `await` of a reference to the local variable that holds the `Deferred` (below).

A function is identified by its qualified name: a Kotlin declaration of the sources or of a decompiled library by
`getFqName()`, or a method that Java sees (`BuildersKt.launch`) by its name and the package of its class (the class,
for the member `kotlinx.coroutines.Deferred.await`). A function of the project or of another library with the same
short name does not count. Without `kotlinx.coroutines` among the libraries nothing resolves and every value is 0, not
"no value".

### Async without await, a local approximation

The metric does not follow the `Deferred` into other functions. Starting from the value of the call (the call, or the
qualified expression `scope.async { }` that ends with it, through parentheses), it counts the call only in two cases,
where the function itself shows that nothing awaits it:

1. **The value is discarded.** It is a statement of a block that is not the last one, or the last statement of the
   block body of a function, accessor, secondary constructor, `init` block or loop body, which give that value to
   nobody; or the last statement of a lambda whose return type is `Unit` (`items.forEach { async { } }`,
   `launch { async { } }`), which the Analysis API tells (`KotlinTypes#returnsUnit`).
2. **The value is kept in a local `val` or `var`** (its initializer) **that the function never awaits nor hands on.**
   The references to the variable are found in the tree, in the block that declares it (shadowing respected,
   `KotlinExpressions.Constants#localDeclarationOf`), without resolving. A reference awaits it when it is the receiver
   of a call `await()` that resolves to `kotlinx.coroutines.Deferred.await`; it hands it on when it is anything but a
   receiver or the target of an assignment: returned, passed as an argument (`awaitAll(a, b)`,
   `listOf(a, b).awaitAll()`, `results.add(a)`), assigned to something else, the value of a lambda. A reference that is
   the receiver of anything but `await` (`d.cancel()`, `d.join()`, `d.isCompleted`) neither awaits nor hands it on.

Every other `async` is not counted, because its value goes somewhere the metric does not follow: chained
(`async { }.await()`), returned (`fun f() = async { }`), passed as an argument, stored in a property, the last value of
a lambda that does not return `Unit` (`list.map { async { } }`) or of a branch of an `if`, `when` or `try`.
The help says that the metric is local, so a `Deferred` handed to another function that never awaits it does not count.

### Left out

- **`with(GlobalScope) { launch { } }`** and other implicit receivers, and a `GlobalScope` reached through a variable
  (`val s = GlobalScope; s.launch { }`): the tree does not tell the receiver, and asking the compiler for the receiver
  of every `launch` would cost an analysis per call. The help says that only an explicit receiver counts.
- **`main` in an object** (`companion object { @JvmStatic fun main(...) }`): only a top-level `main` is exempt from
  `run-blocking-calls`, as a Kotlin entry point is usually written.
- **Dispatchers pinned by hand** (`withContext(Dispatchers.IO)` in code that is not infrastructure), optional in the
  card: there is no clear rule of which code is infrastructure, and `withContext(Dispatchers.IO)` around a blocking
  call is the advice of the Kotlin documentation, so a count of them would mostly flag correct code. Not added.
- **Other builders on `GlobalScope`** (`future`, `actor`, `broadcast`, `promise`): the card names `launch`, `async`
  and `produce`, the builders of the core library.

## Profile

The three concepts join **Kotlin idioms** (`KotlinMetrics.IDIOMS`), whose help already speaks of taking stock of
coroutines and whose `suspend-functions` is the neighbour of these counts; a profile of three concepts would add a
fourth Kotlin profile for little. The description and the "when" of the profile, the README and the plugin
description mention them.

## Catalog

Three concepts in the aspect COMPLEXITY, next to `not-null-assertions` (a risk that a reviewer should look at),
direction `HIGHER_IS_WORSE`, with a warning above 0 at the method and class levels (every use deserves a look; no
error threshold) and no threshold for the package, module and project sums, which grow with the code. References: the
Kotlin documentation of coroutines (`GlobalScope`, `runBlocking`, `async`). Help texts in English and Spanish.

Ids follow those of the other Kotlin idioms (`method.not-null-assertions`, `class.suspend-functions`): no `kotlin.`
segment, which no id of the plugin has.

## Implementation

- `KotlinCoroutines`: the rule of each call, the measures of the method and class rows and the row contributions of
  the package, module and project levels. The counted calls of a file are found once per file and run, in one walk,
  and kept while the file is in progress (`FileInProgress`, as `KotlinComputations.FileUses`); a level then counts
  those inside its code, without resolving again, and nothing when the file has none.
- `KotlinComputations#measure(String)` and `KotlinContributions` dispatch to it; `KotlinMetrics` declares the 15
  metrics (Java code has no value, as the other idioms).

## Tests

`KotlinCoroutinesTest`, with minimal stubs of `kotlinx.coroutines` declared in the fixture under the real package
names (as the Kotest and Spek tests do, MTR-102) plus the standard library:

- positives of each rule; `launch` on a scope of the project, and a project function named `launch` on
  `GlobalScope`, do not count; `runBlocking` in a test source and in `main` does not count, in a `main` of a class it
  does; `async` awaited (chained, through a local, `awaitAll`), returned, passed on or mapped does not count;
- the levels: method, `<init>`, class without its nested classes, file class, package, module and project;
- without the library, 0; Java code, no value;
- the profile.

The golden fixture has no `kotlinx.coroutines`, so the new metrics are all 0 there and are exceptions of
`GoldenNonZeroTest`, as the scope function depth is; the metadata reference and the documented thresholds gain them.
