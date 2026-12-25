# Kotlin `when` over each sealed or enum type (MTR-173)

MTR-173 adds three metrics to the **Kotlin idioms** profile (`docs/plans/2026-12-04-kotlin-idiom-metrics.md`): nested
implicit `it`, public mutable state, and the number of `when` expressions over each sealed or enum type. The first two
only read the code of their row and follow the conventions of the other idioms; this plan is about the third, whose
value comes from other files. The two others are summed up at the end.

What exists today (checked in `KotlinMetrics`, `metrics-catalog.xml` and the bundles): nothing counts the `when`
expressions over a type. `KotlinTypes#isExhaustive` asks the compiler whether a `when` covers its subject, with the
rule of the cases (`KotlinWhenCases`, MTR-132) when that call does not link, and `class.extensions-received` is a class
metric whose value comes from the Kotlin files of the run through a run input (`KotlinExtensionReceivers`).

## Definition

| Concept | Ids | Abbr. | Definition |
|---------|-----|-------|------------|
| `when-over-type` | `class.when-over-type`, `interface.when-over-type` | WhenOver | For a sealed class or interface or an enum class of the run, Kotlin or Java: the `when` expressions of the Kotlin files of the run whose subject is of that type and that go through its cases. |

A `when` counts for the type T when:

- it has a subject (`when (x)`, `when (val x = f())`), and
- the type of the subject is T: a class type whose class is T, nullable or not (`Shape?`), through a type alias; a
  subject of another type (`Any`, a type parameter, a supertype of T) counts for nothing, and
- one of its entries names a case: an `is` or `!is` condition, or a condition that names an object or an enum entry
  (`Loading ->`, `Color.RED ->`). A `when (shape) { else -> }` or one that only compares with values goes through no
  case.

An `else` entry does not matter: a `when` with `else` over a sealed type still goes through its cases, and a new
subtype still has to be looked at there (it falls silently into the `else`). Guards (`is Circle if ...`) are cases too.
Each `when` counts once for one type; a nested `when` counts for its own subject.

The value answers "how many places must I visit when I add a subtype or an entry": the shotgun surgery of a closed
hierarchy. Every sealed or enum type of the run has a value, 0 without any `when`; any other class or interface has
none.

### The subject's type

Asked to the compiler, as `isExhaustive` asks it whether the cases are covered: `KotlinTypes#subjectClass` gives the
class of the expression type of the subject (the declared type of the subject variable when it has one) through the
Analysis API (`getExpressionType`, `KaClassType#getSymbol`, `KaSymbol#getPsi`), so smart casts, `it`, `this` and calls
are seen; a platform type of Java (`Level!`, the value of a Java getter) is taken by its lower bound, and a
definitely non-null type (`T & Any`) by the type it is made of. The API has no promise of compatibility: if the call does not link (a `LinkageError`), the failure is logged
once and the rule of the cases answers for the rest of the session (`KotlinWhenCases#subjectClass`, the fallback of
MTR-132): the written type of the subject (the subject variable, or the property, parameter or function that the
subject names), or, without one, the enum of an entry that the entries name, or else the nearest sealed supertype
shared by every class that they name.

### Which `when` are resolved

The tree tells the candidates and only those are resolved: a `when` with a subject and at least one entry with an `is`
condition or a condition that is a name or a qualified name. A `when` over strings or numbers costs one look at its
entries. For a candidate, the subject's type is asked first; the names of the conditions are resolved
(`KotlinTargets`) only when the type is an enum, or a sealed type that no `is` condition goes through.

The compiler builds the body of a function to answer anything about it, and overflows the stack on an expression of
thousands of levels; that is why the tree filters first, as for the other metrics that ask the compiler (cyclomatic
complexity, return points): such an expression in a function without candidates is never resolved. The filter cannot
help when a candidate is in the same function as such an expression: the compiler overflows there, so each file is
isolated (see below), and that file counts nothing. Tests put such an expression in another function of a file with
candidates, and in the same function as a candidate.

### Java

- **A Java type** gets a value: a `when` over a Java enum or a Java sealed interface counts for it, as an extension
  of a Java class counts in `extensions-received`.
- **Java `switch` statements and expressions** over these types are not counted. The metric is part of the Kotlin
  idioms and exists only with the Kotlin plugin; counting `switch` would make it a Java design metric, which would
  belong to the Java profiles with Java's own rules (a pattern `switch` over a sealed type is what MTR-171 excludes
  from manual type dispatch). The help says that only Kotlin `when` expressions count.
- **`is` tests outside a `when`** (`if (shape is Circle)`) are not counted: one test of one subtype does not change
  when a subtype is added. Type dispatch (MTR-171) counts them.

## Where it accumulates

A run input, `KotlinWhenSubjects.INPUT`, built once per run before the traversal, as `KotlinExtensionReceivers` and
the dependency map are (`MetricDefinition#requiring`): for each Kotlin file of `RunContext#getTraversedFiles` that the
Kotlin support measures, one smart-mode read action finds the counted `when` of the file and their types; the counts
of the file are added to the map (by the `KtClassOrObject`, or by the `PsiClass` of a Java type) only once its read
action completes. Then it is only queried, inside the read action of the computations.

Each file is isolated, as in the dependency map (`DependencyMap.FileCollector`): a `RuntimeException` or a
`StackOverflowError` of a file (the compiler on a huge expression) makes that file count nothing; the first failure is
logged as an error with its stack trace, the others at debug level with a count at the end, and the other files keep
their counts. A `ControlFlowException` or a `CancellationException` is thrown on, so that a write retries the file
and a cancellation stops the run. So the input is always built, and the run context keeps it: the class and the
interface metrics of one run share one build. Run inputs have no way to mark a metric as partial (the dependency map
has none either), so the help says that the value is a lower bound, without the files on which the compiler fails.
The text of the progress indicator names the file being read.

The counts are given:

- `KotlinComputations` gives the Kotlin class rows that are sealed or enum their count (`isMeasuredClass` for the
  class level, `isMeasuredInterface` for the interface level);
- the Java computation of the metric (`KotlinMetrics.WhenOverTypeCalculator`) gives the Java sealed or enum classes
  and interfaces theirs.

### Non-blocking passes

This is the model of `docs/plans/2026-12-04-non-blocking-read.md` for run inputs: the input is built outside any read
action, a file at a time in `SmartReadAction`, which yields to writes and runs the file again; the result of an
attempt is returned from the read action and merged after it, so an interrupted attempt adds nothing. The input keeps
no state of the file in progress and needs no staging. A write between two files means that some files were read
before it and some after, as in the dependency map.

## Partial scopes

The input reads the files that the run measures, so the value counts only the `when` expressions of those files, as
`extensions-received` and the dependency metrics count only the classes of the run:

- a run over a module or a directory counts the `when` of that module or directory;
- **Only files changed since** a branch, and `--changed-since` (MTR-162), count only the `when` of the changed files:
  a sealed type that changed has the `when` of the changed files, not those of the whole project. The value is then
  a lower bound: a quality gate on it never fails by mistake, and a baseline of the whole project shows it as better.

Giving no value in a partial run was considered: it would hide the metric exactly where a reviewer of a pull request
that adds a subtype looks, and the other cross-file class metrics have values there. Searching the whole project for
`when` expressions from a partial run would cost what the partial run avoids. The help says that only the `when`
expressions of the analysed scope count, and names the case of the changed files.

## Catalog

Aspect COUPLING (the `when` expressions depend on the cases of the type), direction `HIGHER_IS_WORSE`, a warning above
7 at the class and interface levels, after the threshold of Shotgun Surgery of Lanza and Marinescu (more than 7
changing methods, the short-term memory cap), and no error threshold. References: Lanza and Marinescu, *Object-Oriented
Metrics in Practice*, and the Kotlin documentation of sealed classes. Names: When Expressions Over Type (Expresiones
when sobre el tipo).

## The other two metrics

- **`method.nested-implicit-it`** (Nested Implicit it, NestedIt): the lambdas of the method row that use their implicit
  `it` inside another lambda that also uses its own, so that the inner `it` hides the outer one. The tree filters:
  only the `it` names under at least two lambdas without a parameter list are resolved, with every `it` of the
  outermost such lambda (a lambda that declares its parameters, even one named `it`, hides nothing implicit); an `it` resolves to the lambda that declares it, so
  `x.let { run { it } }` (whose `run` lambda has no parameter) is not nested. Sibling lambdas do not count. COMPLEXITY,
  warning above 0, after the Kotlin coding conventions ("in nested lambdas with parameters, always declare parameters
  explicitly").
- **`class.`, `package.`, `module.`, `project.public-mutable-state`** (Public Mutable State, PubMut): the properties
  that any code can change: public (`internal` is not, since it is visible only in its module, where Kotlin draws the
  line of encapsulation), in public classes all the way up (not in a private, protected or internal class, a local
  class or an object expression), not abstract nor extensions, and either a `var` whose setter is public (`lateinit`
  and delegated ones too; a `private set`, `protected set` or `internal set` is not) or of a mutable collection type:
  `MutableList`, `MutableSet`, `MutableMap`, `MutableCollection`, `ArrayList`, `HashMap`, `HashSet`, `LinkedHashMap`,
  `LinkedHashSet`, `LinkedList`, `TreeMap`, `TreeSet` or `ArrayDeque` of the standard library or `java.util`. That type
  is the declared one, resolved only when its name is one of those (otherwise the tree has answered), or, without one,
  the one given by an initializer that calls `mutableListOf`, `mutableSetOf`, `mutableMapOf`, `arrayListOf`,
  `hashMapOf`, `hashSetOf`, `linkedMapOf`, `linkedSetOf`, the conversions `toMutableList`, `toMutableSet`,
  `toMutableMap` and `toHashSet`, or a constructor of those classes, resolved the same way (any other function that
  returns a mutable collection, such as `toCollection`, is not seen). When
  nothing resolves (no standard library), the name as written decides. A class counts its own properties and those of
  its primary constructor, and those of its companion object if that is public, whose row gives 0; an `object`
  declaration counts its own; the file class row counts the top-level properties; an interface and an annotation class
  have no value, so their companion object counts its own. Package, module and project add up their Kotlin files.
  ENCAPSULATION, a warning above 2 at the class level (one or two public `var` are common, a flag or a listener; three
  or more make the class a bag of state that any caller may break), none for the sums. It is not `mutable-field-ratio` nor
  `mutable-static-fields` (MTR-171): those look at mutability of any visibility, of instance or of static fields; this
  one at what is exposed, of any kind, mutable collections included, and the help of each says so.

## Tests

`KotlinWhenOverTypeTest`, `KotlinNestedItTest` and `KotlinPublicMutableStateTest` in `stau.metro.metrics.kotlin`,
off the EDT, with the standard library where it matters:

- when over type: `is` cases, object and enum entry cases, a `when` with `else` that counts, one with only `else` or
  only values that does not, a subject of type `Any` or a supertype, `when (val x = ...)`, `it` and a smart cast, a Java
  enum and a sealed interface, a class that is neither (no value), files outside the scope that do not count (partial
  scope), the rule of the cases in place of the compiler, a Java getter of a Java enum or sealed interface (a platform
  type), an expression 2000 levels deep in a file with candidates and in the same function as a candidate (the file
  counts nothing, the run goes on), a failure of the compiler on one file, and one build of the input for the class and
  the interface metrics of one run;
- nested `it`: nested and sibling lambdas, explicit parameters, a lambda without `it` between, `run { it }`, an
  expression 2000 levels deep;
- public mutable state: `var`, `lateinit`, `private set` (not counted), `internal` and `private`, collection types
  declared, inferred from a factory, and their mutable read-only twins (`List` does not count), objects, companion
  objects, the file class, nested and private classes, the aggregate levels;
- the three metrics with the method and class levels computed in one run, in both orders;
- the profile.

The golden fixture gains a sealed interface with a `when` and a nested `it` in a file of its own of its idioms
package, so that every new metric has a value other than 0 there and the existing rows of that package keep theirs;
`CrossLevelConsistencyTest` gains a public `var` for the package, module and project levels of public mutable state.
