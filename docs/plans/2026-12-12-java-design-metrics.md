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
row.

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
  for Java too. A type that does not resolve, an array type and a type parameter are tested as written: they count.
- **`equals`.** A test whose closest enclosing method is `equals(Object)` (the name, one parameter of type `Object`,
  not static), of any class: `if (!(o instanceof Point p)) return false;` is how `equals` is written. Only methods
  written in the source: a record's implicit `equals` has no code. A lambda in `equals` is still in `equals`; an
  anonymous class declared in it has methods of its own.
- Casts, `getClass() ==` comparisons and `Class.isInstance` calls (Type casts covers casts).

Kotlin, a direct equivalent: every `is` and `!is` expression and every `is` condition of a `when` entry, with the same
exceptions (the sealed classes and interfaces of the project, Kotlin or Java, and a function `equals` with `override`
and one parameter). The type of the test is resolved through its name (`KotlinTargets`), as `KotlinWhenCases` does for
exhaustiveness; a type alias stands for its type. A huge expression must not overflow the stack (tested).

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

Kotlin: the stored `var` properties of an `object` declaration and of a companion object (on the row of that object),
and the top-level stored `var` properties of a file (on its file class row). A `const val` or a `val` is not mutable.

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
  - `printStackTrace()` called on the caught exception.

  The list is fixed and documented (SLF4J, Log4j, Commons Logging, `java.util.logging` and the IntelliJ `Logger` use
  these names): a configurable pattern would need a setting and a profile option for a very low priority card, and a
  fixed list gives every project the same values. `System.err.println` is not a logger.
- **Rethrow without cause**: a `throw` inside a `catch` block (not inside a lambda, anonymous or local class or local
  function declared in the block) whose thrown expression, without parentheses and casts, is a call (a `new`
  expression or a method call in Java, any call in Kotlin) that does not receive the caught exception: no argument of
  any call in that expression is the parameter of an enclosing `catch` (or its `getCause()`, `cause` in Kotlin), and the
  call chain is not rooted at it (`throw (RuntimeException) e.getCause()` unwraps it, it does not lose it).
  `throw new X("message", e)`, `throw new X(e)`, `throw wrap(e)` and `throw (X) new X("m").initCause(e)` pass it;
  `throw new X(e.getMessage())` and `throw new X("failed")` do not. A `throw` of a variable (`throw e`,
  `throw wrapper` after `wrapper.initCause(e)`) is not judged: telling what the variable holds needs data flow. A
  method call counts as a `new` does: a factory that does not receive the exception cannot chain it either, and in
  Kotlin a constructor call cannot be told from a function call without resolving it. The parameter of an enclosing
  `catch` is resolved in Java (cheap and exact for a local) and read from the tree in Kotlin
  (`KotlinExpressions.Constants#localDeclarationOf`), which never resolves.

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

- Java, in `stau.metro.metrics.methods` and `.classes`: one test class with hand-computed values for each rule,
  positive and negative: sealed hierarchy across files (permits, non-sealed, a library type, Kotlin sealed seen from
  Java), `equals` (own, of an anonymous class, a lambda inside it), records (patterns, components, no components),
  pattern `switch`, `catch` with comments or `;`, log calls (receivers, methods, `printStackTrace`, two statements),
  chained and lost causes (`getMessage`, `getCause`, factory, nested `catch`, lambda), statics (enum constants, static
  final, interface constants), and the class and aggregate rows.
- Kotlin, in `stau.metro.metrics.kotlin`: the same cases, the companion object and the top-level `var`, and an
  expression of 2000 `is` tests that must not overflow the stack.
- The same computation shared by the four code counts of a method in a run.
- The profiles: their metrics and `--profile` resolving the new one by id and name.
- Catalog completeness (the documented thresholds), the metadata reference and the golden values, which gain lines.
  A small file of its own in the golden fixture gives every new metric a value other than zero, as the golden test
  requires; that file changes the size counts of the project and of its module, which are the only existing lines that
  change.
