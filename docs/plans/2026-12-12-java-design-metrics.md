# Manual type dispatch, mutable fields and exception handling (MTR-171)

Three small design metrics that complement the existing ones. What exists today (checked in `metrics-catalog.xml`,
the metric constants and the bundles): `method.type-casts` counts casts and `instanceof` together, with no notion of
sealed hierarchies or of `equals`; `method.exceptions-caught` and `method.exceptions-thrown` count types, not what a
`catch` does; no metric looks at the mutability of fields. None of the metrics below exists, so all are added.

## Metrics

| Id | Name | Abbr. | Aggregation | Direction | Catalog threshold |
|----|------|-------|-------------|-----------|-------------------|
| `method.type-dispatch`, `class.type-dispatch` | Manual Type Dispatch | TypeDisp | SUM | higher is worse | method: warning above 2 |
| `class.mutable-field-ratio`, `package.`, `module.`, `project.` | Mutable Field Ratio | MutFields | RATIO | higher is worse | none |
| `class.mutable-static-fields` | Mutable Static Fields | MutStatics | SUM | higher is worse | warning above 0 |
| `method.empty-catches`, `class.empty-catches` | Empty Catch Blocks | EmptyCatch | SUM | higher is worse | method: warning above 0 |
| `method.log-only-catches`, `class.log-only-catches` | Log-Only Catch Blocks | LogCatch | SUM | higher is worse | none |
| `method.rethrows-without-cause`, `class.rethrows-without-cause` | Rethrows Without Cause | LostCause | SUM | higher is worse | method: warning above 0 |

Concepts and aspects: `manual-type-dispatch` (INHERITANCE: polymorphism written by hand), `mutable-field-ratio` and
`mutable-static-fields` (ENCAPSULATION: state that others can change), `empty-catch-blocks`, `log-only-catch-blocks`
and `rethrows-without-cause` (COMPLEXITY, with the other exception counts).

Thresholds: a method with three type tests is the classic `if (x instanceof A) … else if (x instanceof B) …` chain;
an empty `catch`, a lost cause and a mutable static field are each worth a look, which is what the static analysers
report one by one (PMD `EmptyCatchBlock`, `PreserveStackTrace`, `MutableStaticState`; Sonar S1166, S1444). Logging and
going on is sometimes right (at the boundary of a loop of independent tasks), and a mutable class is often a design
choice (an entity, a builder), so those two get no threshold: they compare. The class sums have no threshold either:
they grow with the size of the class, and the method rows already mark each place.

## Code of a method and of a class

As for the other code counts (`method.type-casts`, `class.statements`): the code of a method is the method with its
lambdas, anonymous and local classes; the code of a class is that of its methods, initializers and field initializers,
with its anonymous and local classes, but not its nested classes with a row of their own. An abstract method has no
value. In Kotlin, the code of a method row is that of `KotlinCode` (an `<init>` row is the initialization of its class)
and that of a class row is the class without its nested classes with a row, the file class row having the code of the
top-level functions and properties, as for the idiom metrics.

The four code counts (type dispatch and the three `catch` counts) are worked out in one walk per method and in one walk
per class, kept for the file in progress (`CurrentFileCache#methodValue` and `#classValue`); in Kotlin, one walk per
row, with a map for the method rows and another for the class rows, since the `<init>` row of a Kotlin class is the
class itself (a single map mixed them, found in review and covered by a test that runs both metrics in one run).

## Manual type dispatch

Counts each type test of the code:

- every `instanceof`, with or without a pattern (`x instanceof Circle`, `x instanceof Circle c`,
  `x instanceof Point(int a, int b)`), once;
- every pattern of a `case` label of a `switch`, statement or expression (`case Circle c ->`, `case Circle c when …`,
  `case Point(int a, var b) ->`), once, its nested record patterns included.

Not counted:

- **Sealed hierarchies of the project.** A test whose type is a sealed class or interface written in the project, or
  a subtype of one at any depth (`Circle` of `sealed interface Shape permits Circle, Square`, wherever `Circle` is
  declared; a subclass of a `non-sealed` subclass too). Pattern matching over a closed hierarchy is the idiomatic Java
  21 replacement of the visitor, not polymorphism done by hand. Sealed classes of libraries do not count as the
  project's: they are not part of the design being measured. A Kotlin `sealed class` or `sealed interface` is sealed
  for Java too: its Java view does not show the modifier, so a new `LanguageSupport#isSealed` lets the Kotlin support
  answer from the declaration. A type that does not resolve, an array type and a type parameter (whatever its bounds)
  are tested as written: they count.
- **`equals`.** A test whose closest enclosing method is `equals(Object)` (the name, one parameter of type `Object`,
  not static), of any class: `if (!(o instanceof Point p)) return false;` is how `equals` is written. Only methods
  written in the source: a record's implicit `equals` has no code. A lambda in `equals` is still in `equals`; an
  anonymous class declared in it has methods of its own.
- Casts, `getClass() ==` comparisons and `Class.isInstance` calls (Type casts covers casts).

Kotlin, a direct equivalent: every `is` and `!is` expression and every `is` condition of a `when` entry, with the same
exceptions (the sealed classes and interfaces of the project, Kotlin or Java, and a function `equals` with `override`
and one parameter). The type of the test is not resolved: resolving any reference of a function makes the Kotlin
compiler build its whole body, which overflows the stack on a huge expression (the first version, which resolved the
type as `KotlinWhenCases` does, failed the test of 2000 `is` tests). The classes of the project with the written short
name are taken from the index of short names, and one is the type when its qualified name is the written name, that
name in the package of the file, in a class around the test, after an explicit import of its first part or in a package
imported with `*`, an import alias included (`import a.Result.Ok as Success`); every class that one of these rules
finds is taken, without the priority the compiler gives an explicit import over the package. A type alias is not
followed, and a class without a Java view (a script, another platform) is not found. The hierarchy of each candidate is
then walked as for Java, and both lookups are kept per file in progress. A test in a local function or a local class
declared in `equals` is not in `equals`, and counts.

## Mutable field ratio

For a class: its non-`final` instance fields over its instance fields, as a percentage; no value without instance
fields. Only the fields the class declares (not those of its anonymous or local classes, nor inherited ones). A record
has its components as final instance fields, so it gives 0, or no value without components; an enum constant is a
static field, so it is in neither count. The check is shallow: a `final` field that holds a mutable object is not
mutable. An interface has no row (its fields are constants).

For a package, a module and the project: the same counts added over their classes (those with a row, not anonymous nor
local), test classes included as for the other aggregates of classes; a package or module without instance fields has
no row, the project always has one (0 over 0 shows no value).

Kotlin: the instance attributes of a class (`KotlinMembers#attributes`: `val` and `var` parameters of the primary
constructor and stored properties of the body, without the enum entries) over which the `var` ones are mutable,
`lateinit` and delegated `var` included. An `object` declaration and a companion object have no instance fields (their
properties are static for the JVM): no value. Computed properties have no field and are in neither count.

## Mutable static fields

For a class: the number of its static fields that are not `final`, enum constants excluded. Recommended by the card as
a separate count rather than folded into the ratio: global mutable state is a worse smell than a mutable instance and
there are usually few static fields, so a ratio of them would say little. A `static final` field that holds a mutable
object is not counted (shallow, as above).

Kotlin: the stored `var` properties of an `object` declaration (on its row) and of a companion object (on the row of the
class that contains it, as the static fields of Java; the companion object of an interface or of an annotation class,
which have no row, counts its own), and the top-level stored `var` properties of a file (on its file class row). A
`const val` or a `val` is not mutable.

## Exception handling

All three judge each `catch` (Java `catch` section, Kotlin `catch` clause) of the code.

- **Empty catch block**: the block has no statement; a block with only comments, or with only empty statements (`;`),
  is empty. The name of the parameter does not excuse it (`ignored`, `_`): the card counts every empty block, and a
  comment that explains why is the place for the reason, but it still counts, so that a team sees how much it swallows.
- **Log-only catch block**: the block has exactly one statement (comments aside) and it is
  - a call of a logging method on a logger, read from the tree: a method named `trace`, `debug`, `info`, `warn`,
    `warning`, `error`, `fatal`, `severe`, `fine`, `finer`, `finest`, `config` or `log` called on a name (or a field
    access ending in a name) `LOG`, `LOGGER`, `log` or `logger`, such as `LOG.warn("…", e)`, `this.logger.error(…)`
    or `Holder.LOG.log(Level.WARNING, …)`; or
  - `printStackTrace` called on the caught exception, with or without arguments.

  The list is fixed and documented (SLF4J, Log4j, Commons Logging, `java.util.logging` and the IntelliJ `Logger` use
  these names): a configurable pattern would need a setting and a profile option for a very low priority card, and a
  fixed list gives every project the same values. `System.err.println` is not a logger.
- **Rethrow without cause**: a `throw` inside a `catch` block (inside a lambda of the block too, but not inside an
  anonymous or local class or a local function declared in it, whose code runs later and elsewhere) whose thrown
  expression, without parentheses and casts, is a call (a `new` expression or a method call in Java, any call in
  Kotlin) that does not receive the caught exception. It receives it when a name in the expression, at any depth, is
  the parameter of an enclosing `catch`, a local variable initialized with an expression that has such a name, the
  variable of a pattern (of an `instanceof` or a `case` label) whose operand or `switch` selector has it, or in Kotlin
  `it` or the parameter of a `let` or `also` called on it, and that name does not stand only for the message of the
  exception: it is in the receiver of `getMessage()`,
  `getLocalizedMessage()` or `toString()` (`message`, `localizedMessage` in Kotlin; `wrap(e).getMessage()` too), in an
  operand of `+` (string concatenation), in a string template, or in an argument of a call named `valueOf`, `format` or
  `formatted`
  on any receiver, the thrown call itself excepted (`throw Errors.format(e)` passes it, while
  `String text = String.format("…", e); throw new X(text);` does not), and so is any call of those names whose type is an
  exception (`throw new X(Errors.format(e))` passes it).
  `throw new X("message", e)`, `throw wrap(e)`, `throw (X) new X("m").initCause(e)`,
  `throw new X(e.getTargetException())`, `throw new X(e.getCause() != null ? e.getCause() : e)`, Kotlin
  `e.cause ?: e`, and `Throwable cause = e.getCause(); throw new X(cause);` pass it; `throw new X(e.getMessage())`,
  `throw new X("failed: " + e)`, `throw new X(String.valueOf(e))` (decided: only the text survives) and
  `throw new X("failed")` do not. Only one step is followed, not a chain of locals, and a reassignment is not
  traced. A `throw` of a variable
  (`throw e`, `throw wrapper` after `wrapper.initCause(e)`) is not judged: telling what the variable holds needs data
  flow. A method call counts as a `new` does: a factory that does not receive the exception cannot chain it either,
  and in Kotlin a constructor call cannot be told from a function call without resolving it. The names are resolved
  in Java (cheap and exact for a local) and read from the tree in Kotlin
  (`KotlinExpressions.Constants#localDeclarationOf`), which never resolves; only for a call of those three
  names is the compiler asked there, for its type. In Kotlin, a call of `error(...)` of the
  standard library in a `catch` block counts too: its parameter is a message, so it cannot chain the cause. The call is
  found by the name `error` in the tree (not a call on a receiver), and only then its callee is resolved to
  `kotlin.error`; a function of the project named `error` does not count, and `throw error(…)` counts once, also when
  its argument is the caught exception.

Kotlin has the three of them as for Java.

## Profiles

- **Design smells** (`design-smells`) gains Manual type dispatch (method and class), Mutable field ratio (class) and
  Mutable static fields: they are smells of the object-oriented design, and the profile is where a reviewer looks for
  them. Its help keeps the detection strategies of Lanza and Marinescu and adds a sentence for the new metrics, which
  stand on their own.
- A new prebuilt profile **Exception handling** (`exception-handling`, **Manejo de excepciones**), after Design smells
  in the selector: the three new `catch` counts of methods and classes with Exceptions caught and Exceptions thrown.
  No existing profile is about robustness, and mixing them into Complexity would change what that profile answers.

## Doubtful cases and decisions

- **Switch over a sealed type with a `default`**: each `case` pattern of a project sealed subtype is idiomatic and is
  not counted, `default` is no pattern.
- **`case null`** and constant labels are no type test.
- **Kotlin `when` on enum entries and constants** has no `is` condition: nothing to count.
- **A smart cast** is no test; only the written `is` counts.
- **Nested `catch`**: a `throw` in an inner `catch` that passes the parameter of an outer one passes a cause.
- **Multi-catch** (`catch (A | B e)`) is one block.
- **Finally** blocks are not `catch` blocks.
- **Test code** is measured as any other code, as for the other code counts.
- **Editor**: the new metrics are not in `LocalMetrics` for now, as the metrics of MTR-170.

## Tests

- Java, in `stau.metro.metrics.psi` (`CodeSmellsTest`) and `.classes` (`MutableFieldMetricsTest`): test classes with
  hand-computed values for each rule, positive and negative: sealed hierarchy across files (permits, non-sealed, a
  type of the JDK, Kotlin sealed seen from Java), `equals` (own, of an anonymous class, a lambda inside it), records
  (patterns, components, no components), pattern `switch`, `catch` with comments or `;`, log calls (receivers, methods,
  `printStackTrace`, two statements), chained and lost causes (`getMessage`, `getCause`, factory, nested `catch`,
  lambda), statics (enum constants, static final, interface constants), and the class and aggregate rows.
- Kotlin, in `stau.metro.metrics.kotlin`: the same cases, the companion object and the top-level `var`, the lookup of
  the type by its name (imports, `*` imports, qualified names, nested classes) and an expression of 2000 `is` tests
  that must not overflow the stack.
- The same computation shared by the four code counts of a method in a run.
- The profiles: their metrics and `--profile` resolving the new one by id and name.
- Catalog completeness (the documented thresholds), the metadata reference and the golden values, which gain lines.
  Two small files in a package of their own in the golden fixture, `Smells.java` and `Guard.kt` (a Kotlin class whose
  `<init>` row has other counts than its class row, so that the golden catches rows mixed up), give every new metric a
  value other than zero, as the golden test requires; they change the size counts of the project, of its module, of
  the recursive rows of `com` and `com.acme` and of the file types, which are the only existing lines that change.
