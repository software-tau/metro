# Lanza and Marinescu method metrics and the Design smells profile (MTR-170)

The plugin already has the class metrics of the God Class rule of _Object-Oriented Metrics in Practice_ (Lanza and
Marinescu, Springer 2006): `class.atfd`, `class.wmc` and `class.tcc`, plus `method.atfd`, `method.loc`, `method.cc`
and `method.nbd`. This plan adds the five method metrics that the other detection strategies of the book need and a
prebuilt profile that gathers them.

What exists today (checked in `metrics-catalog.xml`, `MethodMetrics` and the bundles): none of CINT, CDISP, NOAV, LAA
or FDP. All five are added.

## Shared rules

The new metrics reuse the rules that `method.atfd` documents (`ForeignData`, `Accessors`, `KotlinForeignData`), so that
the five of them and ATFD always agree on what an attribute is and which class is foreign:

- **The code of a method** is that of `method.atfd`: the method with its lambdas, anonymous and local classes; in
  Kotlin, the code of the row (`KotlinCode`), lambdas, local functions and object expressions included, and for an
  `<init>` row the initialization of its class.
- **The measured class** is the class with a row that contains the method: for a method of an anonymous or local
  class, the class whose code that class is part of. In Kotlin, a companion object stands for its class and a
  top-level function for the class of its file, as for ATFD.
- **An attribute** is a field that is not a constant, read or written directly or through one of its accessors; a
  field and its accessors are one attribute. In Kotlin, a property with state that is not a `const val`, or a `val`
  or `var` parameter of a primary constructor; the property of a Java getter (`person.name`) is its field. The field
  through which Java names an object of Kotlin (`Companion`, `INSTANCE`), of the project or of a library, is not an
  attribute; the properties of that object are, through their accessors too.
- **Own** data or operations are those of the measured class, of one of its superclasses or interfaces, or of an
  anonymous or local class inside it. **Foreign** ones are those of any other class, nested and enclosing classes
  included, except the standard library (`java.*`, `javax.*`, `kotlin.*`), which is neither own nor foreign: its data
  and services are not those of the design. A class of the standard library that the measured class extends is a
  superclass, so its inherited fields are own. The members of a Java array, `length` and `clone()`, are of the
  standard library too, as `size` and `clone()` of `kotlin.Array` are.
- **An abstract method has no value** for any of the five.

## Definitions

| Id | Abbr. | Aggregation | Definition |
|----|-------|-------------|------------|
| `method.cint` | CINT | NONE | Coupling Intensity: the number of distinct foreign operations that the code of the method calls. |
| `method.cdisp` | CDISP | RATIO | Coupling Dispersion: the number of distinct classes that declare the operations counted by CINT, divided by CINT. No value when CINT is 0. |
| `method.noav` | NOAV | NONE | Number of Accessed Variables: the distinct variables that the code of the method uses: its parameters, its local variables (lambda, `catch`, loop and pattern variables included) and the attributes it accesses, own or foreign (not those of the standard library that are not own). |
| `method.laa` | LAA | RATIO | Locality of Attribute Accesses: the distinct own attributes the method accesses, divided by the distinct own and foreign attributes it accesses. No value when it accesses none. |
| `method.fdp` | FDP | NONE | Foreign Data Providers: the number of distinct classes that declare the foreign attributes counted by ATFD. |

Aggregation follows `method.atfd`, which is `NONE` and has no class, package or project aggregate: the distinct
operations or variables of several methods do not add up, and a maximum or a mean of them is not a figure of the
book. CDISP and LAA are fractions and are `RATIO`, so that they show as percentages and a profile can set their
thresholds in percent, as for `method.control-density`.

### What is an operation call (CINT, CDISP)

- A call is what `class.rfc` and `class.mpc` take as one: a method call expression in Java; in Kotlin, what
  `KotlinCalls#isCall` takes (a call expression, a named infix call, `this(...)` and `super(...)`), resolved with
  `KotlinTargets#called`. A method or callable reference (`Foo::bar`) is not a call, as for RFC.
- Not an operation: a constructor (`new`, a Kotlin call of a constructor or a class, `this(...)` and `super(...)`),
  and a call of an accessor of an attribute (a getter or setter by the rules of `Accessors`, or the
  getter or setter that Java sees of a Kotlin property), which is an access to data that ATFD and FDP count.
- An operation is foreign by its declaring class: the class that declares the method resolved (`Base.foo` for
  `sub.foo()` when `Sub` inherits it). A call that does not resolve counts nothing.
- Overloads are distinct operations. The same operation called twice is one.
- In Kotlin, the class of a function is that of `KotlinForeignData`: the node of its class (a companion object stands
  for the class that contains it), the class of its file for a top-level function (an extension function included),
  and for a compiled declaration its class, or its file for a top-level one. For Java code too, an operation or an
  attribute of a companion object is of the class that contains it (`ForeignData#designClassOf`), the attribute also when
  it is read or written through the static accessor of `@JvmStatic` (`Conf.getCount()`).
- In Kotlin, the name of a property is an operation when what it resolves to runs code instead of holding data, as
  the Java twin is a call of a getter that computes: a property without state (computed, abstract or an extension,
  `KotlinMembers#isStored`), or a Java method that is no accessor read with the syntax of a property
  (`person.fullName` for a computing `getFullName()`). Java sees those properties as methods that are no accessors,
  so Java code calling them counts them too. Reading and writing a Kotlin property without state are two operations
  (`t.fahrenheit += 1` is 2), as its getter and its setter are for Java; a Kotlin declaration that Java sees as
  several methods is that many operations for Java code (`ForeignData#operationKey`).
- An operator (`a + b` to an `operator fun plus`, `list[i]`, a `for` loop over an iterator, `a in b`) is not a call,
  as for `class.rfc` and `class.mpc`, whose notion of a call (`KotlinCalls`) is what is written as one; counting it
  for CINT alone would make CINT disagree with RFC on the same code. Its Java twin (`a.plus(b)`) counts.

### What is a variable (NOAV)

- A variable is used when the code names it: a reference that resolves to it, read or write. A declaration alone (a
  parameter that is never used, a local variable that is never read nor written after its declaration) is no use.
- An attribute accessed through an accessor is the attribute, as for ATFD (`p.getName()` uses the attribute `name`
  and the parameter `p`).
- Constants (enum constants, `static final` fields with a constant value, `const val`) are not variables.
- In Kotlin, a variable is a parameter (of a function, lambda, `catch` or `for` loop, or of the primary constructor
  without `val` or `var`), a local `val` or `var`, an entry of a destructuring declaration, or an attribute by the
  rule above; the implicit `it` of a lambda is its parameter. Calling a parameter of a function type (`block()`) uses
  it. A computed or abstract property is not a variable, as for ATFD.
- The receiver of an extension is the parameter that Java sees (`static d(Customer c)`), so it is a variable when the
  code uses it: through `this` (which resolves to the receiver type), or through a member of its type, of one of its
  supertypes or of `Any`, or an extension of one of them, written without a qualifier. Types are compared by
  qualified name and the supertypes written in Kotlin headers, so the built-in types (`kotlin.String`, which Java does
  not see under that name) work. A receiver that is never used is not, as a parameter never named. The tree does not
  tell which implicit receiver a name takes, so for such a name inside a lambda, a class or a local extension
  (`with(other) { name }`, `with(dog) { age }` in an extension of `Animal`, a member of `Any`) the compiler is asked
  (`KotlinTypes#takesTheReceiverOf`), and it uses the receiver of the extension only when that is the one it takes. No
  other name is asked about, nor any once the receiver is known to be used; a name that the compiler cannot tell (code
  that does not compile) counts.
- The `<init>` row (and so LAA) accesses each attribute that the initialization gives a value, as a Java constructor
  assigns its fields: a property with an initializer or a delegate (an assignment in an `init` block is already a
  reference), and a `val` or `var` parameter of the primary constructor. That one is a single variable, where Java
  names a parameter and a field. ATFD does not change: those attributes are own.

## Kotlin

All five are computed for Kotlin, with `KotlinRows`, `KotlinCode` and `KotlinTargets` as `method.atfd`
(`KotlinComputations#usesMeasure`). CINT, CDISP, LAA and FDP decide what is foreign with the nodes of the dependency
graph (`KotlinGraph#nodeOf`), so, as `method.atfd`, they go in `KotlinJavaView#MEASURES`: a script or a file of
another platform has no value for them, and their help says so. NOAV asks the nodes only to leave out the standard
library; without them (a script) no attribute is own, but the rest count all the same, so it has a value for every
Kotlin row with a body and is not in that list.

`KotlinForeignData` is extended to sort each attribute access into foreign (with its class), own or of the standard
library, so that ATFD, FDP and LAA agree; ATFD keeps its value.

The computation is shared, not only the code. In Java, the attributes and local variables of a method
(`ForeignData#accessesOfMethod`, for ATFD, FDP, LAA and NOAV) and its foreign operations (`ForeignOperations`, for
CINT and CDISP) are each walked once per method and run (`CurrentFileCache#methodValue`). In Kotlin, one walk of the
row (`KotlinMethodUses`) finds the attributes, the variables and the operations, resolving each name once, and is
kept per row while its file is in progress (`KotlinComputations.FileUses`, as `FileHalstead`). A name that the tree
shows to be a parameter or a local in scope (`KotlinExpressions.Constants#localDeclarationOf`, the lookup of
`isLocal` extended to destructuring entries and the variables of `for`, `catch` and a `when` subject) is that variable
and is never resolved, as for `class.atfd` before and for the cohesion: resolving inside an expression of thousands of
operands makes the compiler recurse as deep as the expression. Beyond what `method.atfd` resolves, the shared walk
only resolves the `invoke` of a call whose name is not a function, the receiver type of an extension and the implicit
receiver of the names that may take another, so a run that asks for ATFD alone pays little for the other metrics;
splitting the walk would resolve every name twice in the usual run, which asks for all of them.

## Thresholds and directions

From the book; the generally-accepted meanings are FEW = 5 (the value the catalog already uses for `class.atfd`),
SHORT MEMORY CAP = MANY = 7, SEVERAL = 3, SHALLOW = 1, ONE THIRD = 0.33 and HALF = 0.5.

| Metric | Direction | Catalog threshold | Why |
|--------|-----------|-------------------|-----|
| CINT | higher is worse | warning above 7 | CINT > SHORT MEMORY CAP in Intensive and Dispersed Coupling. |
| CDISP | neutral | none | Low is Intensive Coupling and high is Dispersed Coupling, both only with a high CINT. |
| NOAV | higher is worse | warning above 7 | NOAV > MANY in Brain Method. |
| LAA | higher is better | warning below 0.33 | LAA < ONE THIRD in Feature Envy. |
| FDP | neutral | none | Feature Envy asks FDP ≤ FEW: a few providers is the smell, many is coupling; the book gives no limit for FDP alone. |

The card asks "higher is worse" for all of them; it does not fit LAA (a locality, higher is better), CDISP (both ends
mean a different smell) nor FDP (the low values are those of Feature Envy), so those three get the direction that
matches their meaning.

The thresholds of the metrics that exist are not changed (`method.loc` and `method.atfd` have none, `method.cc` has 10
and 20, `method.nbd` 3 and 5): other profiles use them, and changing them would change the hot spots of every run. A
prebuilt profile is only a list of metrics (`PrebuiltMetricProfile`) and takes the thresholds of the catalog, so the
rules that combine the thresholds are written in the help of the profile, which says how to set them in a copy.

## The Design smells profile

`design-smells`, **Design smells** (**Defectos de diseño**), in `JavaMetricProvider` (all its metrics are of that
provider and have Kotlin computations), after `chidamber-kemerer` in `PrebuiltMetricProfile#DISPLAY_ORDER`. Metrics:
`class.atfd`, `class.wmc`, `class.tcc`, `method.atfd`, `method.laa`, `method.fdp`, `method.loc`, `method.cc`,
`method.nbd`, `method.noav`, `method.cint` and `method.cdisp`. The CI command resolves it by id with no change
(`ProfileArgument` asks the repository for any prebuilt id).

The detection strategies, as its help states them (MAXNESTING is `method.nbd`, LOC is `method.loc`, CYCLO is
`method.cc`):

- **God Class**: ATFD > 5 and WMC ≥ 47 and TCC < 33 %.
- **Feature Envy**: ATFD > 5 and LAA < 33 % and FDP ≤ 5.
- **Brain Method**: LOC > 65 and CYCLO ≥ 4 and MAXNESTING ≥ 3 and NOAV > 7. LOC > 65 is HIGH for a class (130)
  halved; CYCLO ≥ 4 is the HIGH of the cyclomatic complexity per method (3.1, the warning of `class.ocavg`) rounded up.
- **Intensive Coupling**: (CINT > 7 and CDISP < 50 %, or CINT > 5 and CDISP < 25 %) and MAXNESTING > 1.
- **Dispersed Coupling**: CINT > 7 and CDISP ≥ 50 % and MAXNESTING > 1.

A composite metric (1 or 0 per element for God Class, Feature Envy or Brain Method) is left out. A metric computes
one value from the code of one element; a composite one would compute WMC, TCC and ATFD again (LOC, CYCLO,
nesting and NOAV for Brain Method) in both languages, or read the results of other metrics, which the run does not offer to a calculator. The
rules above and the hot spots of the separate metrics give the same answer without a second implementation of each.

## Doubtful cases and decisions

- **FEW for Feature Envy**: the book gives FEW as 2 to 5. 5 keeps one meaning in the plugin (`class.atfd` warns above
  5); a team that wants a stricter rule sets ATFD > 2 in a copy of the profile.
- **LAA denominator**: the book says "the total number of variables accessed (including attributes used via accessor
  methods, see ATFD)". Its rationale for Feature Envy compares the method's own attributes with those of other classes,
  so the denominator is own plus foreign attributes, not NOAV; parameters and locals, and the standard library, are
  left out.
- **NOAV and the standard library**: the book counts "global variables" too, which would make `System.out` a
  variable. But the Kotlin standard library is read from compiled stubs, where `String.length` or `Array.size` look
  like properties with state while their Java twins (`length()`) are no accessors, so counting the standard library
  would give the same code different values in each language. NOAV leaves it out, as ATFD and LAA do, unless the
  class inherits the attribute; the own and foreign attributes it counts are those of the denominator of LAA.
  Constants are not variables.
- **Accessors in CINT**: a call of a getter or setter is an access to data (ATFD), not an operation, so a method that
  only reads a foreign object through its getters has CINT 0 and FDP 1.
- **Enclosing and nested classes**: foreign, as for ATFD; an inner class calling a method of its outer class is
  coupled to it.
- **Lambdas, anonymous and local classes**: their code is that of the method; their own members are own data and
  operations.
- **Third-party libraries**: foreign, as for ATFD; only the standard library is left out.
- **LOC of the book** counts blank lines too; `method.loc` counts non-blank lines, which is close enough for a rule
  with a threshold of 65.
- **MAXNESTING of the book** is the nesting of control structures, a body without any being 0, as `method.nbd`.
- **LAA alone**: its warning below 33 % also flags a method that reads one foreign attribute and no own one; the book
  only applies it with ATFD > FEW, which the help says.

## Tests

- Java, in `stau.metro.metrics.methods`: one test class for the five metrics, with sample classes and values worked
  out by hand (the computation in a comment where it is not obvious): own, inherited, nested and anonymous classes,
  accessors, constants, the standard library, lambdas, overloads, method references, abstract methods and the cases
  without a value.
- Kotlin, in `stau.metro.metrics.kotlin`: the same cases in Kotlin, the `<init>` row and its Java twin, a companion
  object, top-level and extension functions and the receiver of an extension, `it`, destructuring, computed
  properties, operators, and calls between Kotlin and Java (Java calling Kotlin functions, getters, computed
  properties and default functions; Kotlin calling a Java default method and a record), properties with and
  without state read and written, receivers of built-in types and subtypes, a lambda, an object expression and a local
  extension with another receiver, and an expression of 2000 operands that must not overflow the stack.
- The shared computation: the same object for every metric of a method in a run, in both languages.
- The profile, in `stau.metro.cli`: its metrics, and `--profile` resolving it by id and by name.
- The documented thresholds of the catalog test, the metadata reference and the golden values are extended with the
  new metrics; the golden values gain lines and none of the existing ones changes.
