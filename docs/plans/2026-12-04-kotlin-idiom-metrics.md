# Kotlin idiom metrics (MTR-100)

Metrics that only make sense for Kotlin: the null-safety operators, nested scope functions, lambdas, extension
functions and `suspend` functions. They are declared in `KotlinMetrics`, so they exist only when the Kotlin plugin is
enabled (`stau.metro-kotlin.xml` is an optional descriptor), and they make up a new prebuilt profile, **Kotlin
idioms** (`kotlin-idioms`).

## Where the values come from

- Method and class rows are those of `KotlinRows`, keyed by `KotlinKeys`, as every other Kotlin measure. The Java
  computation of a method or class metric gives a Java element no value, except for *Extensions received* (see
  below).
- "The code of a method" is that of its row (`KotlinCode`), its lambdas, local functions, local classes and object
  expressions included; for an `<init>` row, the initialization code of its class, without the members of its object
  expressions and local classes, which have method rows of their own. "The code of a class" is that of the class
  itself: its functions, accessors, initializers, property initializers and the bodies of its enum entries, but not
  the code of a nested class that has a row of its own (as `class.statements`).
- The file class row of the top-level functions and properties of a file (`p.KKt`) has the class values of
  `!!`, `?.`, `?:`, the `!!` density and the `suspend` functions, over its code (`KotlinCode#ofFileClass`) and its
  method rows (`KotlinRows#fileClassMethodsOf`).
- A method row without a body (abstract) has no value for the code counts and depths, as for the Java code metrics.
- Package and module metrics add up the Kotlin files through a `RowContribution`; a Java file gives no row.

## Definitions

| Id | Level | Aggregation | Definition |
|----|-------|-------------|------------|
| `method.not-null-assertions`, `class.not-null-assertions` | method, class | SUM | Each `!!` (a postfix expression whose operator is `!!`). |
| `method.not-null-assertion-density`, `class.not-null-assertion-density` | method, class | RATIO | The `!!` over the non-comment lines of code (`method.ncloc`, `class.ncloc`); 0 when there are no such lines. |
| `method.safe-calls`, `class.safe-calls` | method, class | SUM | Each `?.` (a safe qualified expression). |
| `method.elvis-operators`, `class.elvis-operators` | method, class | SUM | Each `?:`. |
| `method.scope-function-depth` | method | NONE | The deepest chain of scope function calls, each inside a lambda passed to the previous one. A scope function call is a call of `let`, `run`, `with`, `apply` or `also` with a lambda argument whose name resolves to the function of the standard library (`kotlin.let`, `kotlin.run`, `kotlin.with`, `kotlin.apply`, `kotlin.also`): a function of the project with one of those names does not count. Only calls with one of the five simple names and a lambda are resolved, so the cost is bounded. Chained calls (`x.let { }.also { }`) are not nested. 0 when the method has none. |
| `method.lambdas` | method | SUM | Each lambda expression and anonymous function (`fun(x: Int) = x`), as `package.lambdas` counts them. |
| `method.lambda-depth` | method | NONE | The deepest chain of lambdas and anonymous functions, each inside the previous one; 0 without any. |
| `class.suspend-functions`, `interface.suspend-functions` | class, interface | SUM | The functions of the class (its method rows, `KotlinRows#methodsOf`) with the `suspend` modifier, abstract ones included. |
| `package.suspend-functions`, `module.suspend-functions` | package, module | SUM | The `suspend` functions among the method rows of the Kotlin files of the package or module. |
| `package.extension-functions`, `module.extension-functions` | package, module | SUM | The functions with a receiver type among the method rows of the Kotlin files: top-level and member extension functions; not local ones, nor extension properties. |
| `class.extensions-received`, `interface.extensions-received` | class, interface | SUM | The extension functions (as above) of the Kotlin files of the run whose receiver type resolves to the class or interface (`T?` too; a type parameter, a function type or a type alias does not). Java classes get a value too, since Kotlin extends them. |

### Receiver types

"Which types receive the most extensions" needs a row per type, so it is answered at the class and interface level
(`extensions-received`), for the types of the run (Kotlin and Java). Receivers of libraries (`String`, `List`) have
no row in the results; the package and module totals (`extension-functions`) count their extensions all the same.
The counts come from a run input (`KotlinExtensionReceivers`) built before the traversal: one smart read action per
Kotlin file that the run measures (`RunContext#getTraversedFiles`), resolving only the receiver type of each extension
function through the PSI references (`KotlinTargets`), and adding the receivers of a file only once its read action
completes.

## Thresholds

Only for `!!`, by this project's convention (detekt flags every `!!` with `UnsafeCallOnNullableType`, which is too
strict for a summary):

- `method.not-null-assertions`: warning above 1, error above 3.
- `class.not-null-assertion-density`: warning above 2 %, error above 5 %.

## Catalog concepts

`not-null-assertions` and `not-null-assertion-density` (complexity, higher is worse), `safe-calls` and
`elvis-operators` (complexity, neutral), `scope-function-depth` and `lambda-depth` (complexity, higher is worse),
`function-lambdas`, `suspend-functions`, `extension-functions` and `extensions-received` (size, neutral). Each has
its help texts in English and Spanish.

## Tests

`KotlinIdiomsTest` covers every metric, the example of the card (`a!!.b?.c ?: d` gives one of each, and
`x.let { it.run { also { } } }` gives a scope depth of 3), a project function named `let` that does not count, the
Java rows that get no value, the `<init>` and file class rows, and the profile. The golden files and the metadata
reference gain the new metrics. The fixture of `AllMetricValuesGoldenTest` gains a package of its own,
`com.acme.idioms`, so that every new metric but the scope function depth has a value other than zero (the fixture has
no standard library, so no scope function resolves); only the aggregates that hold that package change (the module of
the app, the project, the recursive rows of `com` and `com.acme`, and the Kotlin file type). The fixture of
`CrossLevelConsistencyTest` gains suspend and extension functions, for the two new concepts with package and module
levels.
