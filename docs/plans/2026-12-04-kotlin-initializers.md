# Kotlin initialization code in the method metrics

## Problem

Only named functions, secondary constructors and accessors with a body have a method row in Kotlin, and the walk of
`KotlinRows` never enters an initializer. The code that Java would put in a constructor (`init` blocks, property
initializers, delegates such as `by lazy { }`, the primary constructor) is in no method row, so it adds nothing to
the method metrics, to `class.wmc` or to the package, module and project totals. The members of an object expression
assigned to a property have no row either, although the package counts them as methods. The metrics also disagree
on the primary constructor: `class.constructors` counts it, the package method count does not.

## Rule

1. **`<init>` row.** A class or object with a class row (not an interface, not an annotation class) has one synthetic
   method row for its initialization when its primary constructor is written or it has initialization code. The
   initialization code, in document order, is:
   - the primary constructor (the default values of its parameters);
   - the supertype calls with arguments and the delegations (`I by d`) of the header;
   - the `init` blocks;
   - the initializers and delegates of the properties of the body that are not `const`.

   The row is the class declaration itself (it navigates to the class header, where the primary constructor is). Its
   key is `<class>.<init>(types)`, with the written types of the primary constructor parameters, as the key of a
   secondary constructor: `p.Screen.<init>(List<Item>)`, `p.Registry.<init>()`.
2. **Members of object expressions and local classes outside functions.** As in Java (every method that is not inside
   another method has a row), a member function, secondary constructor or accessor with a body of an object
   expression or local class has a row unless it lies in the code of another method row: in the initialization
   code of a class, in the initializer or delegate of a top-level property, or in the arguments or the body of an
   enum entry. Its key starts with the key of the class (or enum entry, or file class) whose code holds it, then `$`
   and the position of the object expression or local class among those of that code, in document order, nested ones
   included, then the name of a local class: `p.Screen$1.changed(String?)`, `p.A$2L.f()`.
3. The code of the `<init>` row leaves out the members of rule 2, which have their rows; everything else in it is
   measured, lambdas, local functions and the initializers of those object expressions included, as the code of a
   function is.

Enum entries and the file class get no `<init>` row: their arguments and top-level initializers stay out, as the
arguments of a Java enum constant and Java field initializers do. Rule 2 still gives rows to the members of the
object expressions written there.

## Effect on each metric

- **Method metrics.** `<init>` gets a value for each one, measured on its code as a secondary constructor's is:
  cyclomatic, essential and design complexity, cognitive complexity, nesting depths, control density, the
  statement, loop, call, expression, cast, null-check and assert counts, Halstead and the QCP profiles. The lines
  (LOC, SLOC, CLOC, comment ratios, KDoc lines, TODOs) are those of the pieces of its code, a line shared by two
  pieces counted once and the lines of the members of rule 2 left out; RLOC divides them by the lines of the class.
  The parameters are those of the primary constructor, the exceptions thrown those of its `@Throws`; return points
  are 1, or 0 if an `init` block cannot complete. Times called and overrides use the constructor Java sees (the
  primary one, or the default one of the class). The new rows of rule 2 are measured as any function.
- **Class metrics.** `class.wmc`, `ocavg`, `ocmax`, `osavg` and `osmax` add up `<init>` and the rows of rule 2 that
  lie in the class's initialization code, so that the class covers all its code. `class.opavg` adds `<init>` with
  the parameters of the primary constructor. The response for class counts `<init>` among the methods (the primary
  constructor if written, else the class). `class.constructors` is unchanged (the written constructors); commands
  and queries do not count `<init>`, as they do not count constructors; LCOM leaves it out, as it leaves out
  constructors.
- **Package, module and project.** The total and average cyclomatic complexity add the new rows; the method count
  adds the `<init>` rows (it already counted the members of object expressions).

## Implementation

- `KotlinRows`: the `<init>` row of a class, its pieces, the walk that adds the rows of rule 2 and numbers the object
  expressions and local classes for the keys; `methodsOf` (what the class adds up) and `declaredMethodsOf` (its own
  rows and `<init>`).
- `KotlinCode`: the code of a method row (roots, the members it skips, where the walks up the tree stop) and its
  lines; every walker of a method row goes through it.
- `KotlinKeys`: the keys of `<init>` and of the members of rule 2.
- `KotlinGraph.methodOf`: the constructor that Java sees for `<init>`.
- `KotlinContributions`: the method count adds `<init>`.
- `KotlinComputations`, `KotlinCounts`, `KotlinCalls`, `KotlinCohesion`: each class metric takes `methodsOf` (wmc,
  ocavg, ocmax, osavg, osmax) or `declaredMethodsOf` (opavg, rfc, commands, queries, LCOM, test methods), as above;
  the line metrics of a method row go through `KotlinCode`.
