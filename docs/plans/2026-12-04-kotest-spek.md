# Kotest and Spek tests in the test metrics

## Problem

Kotest and Spek declare tests as lambdas passed to a DSL (`"adds" { }`, `test("adds") { }`, `describe { it { } }`),
not as annotated methods, and Kotest asserts with infix functions (`x shouldBe 2`). The test metrics only know JUnit
and TestNG annotations and calls named `assert...`, so a Kotest or Spek suite has no test methods, no test cases and no
assertions.

## Rule

1. **Spec classes, by resolved supertype.** A Kotlin class or object is a spec when one of its superclasses, resolved
   through what Java sees of it (`InheritanceUtil` on its light class), is one of:
   - Kotest: `io.kotest.core.spec.style.StringSpec`, `FunSpec`, `DescribeSpec`, `BehaviorSpec`, `ShouldSpec`,
     `FreeSpec`, `WordSpec`, `FeatureSpec` and `ExpectSpec`;
   - Spek 2: `org.spekframework.spek2.Spek` (specification and gherkin styles).

   The style is that of the nearest of these superclasses, so a base class of the project between the spec and the
   Kotest class does not hide it. A class with a test simple name but another supertype is not a spec.
2. **Tests, by the DSL of the style.** Inside the initialization code of a spec (the arguments of its supertype call,
   its `init` blocks and its property initializers, as `KotlinRows.initializationOf` gives them), a leaf of the
   style is one test: a call of a leaf name whose last argument is a lambda, a string followed by a lambda
   (`"name" { }`) in the styles where that is a test, or a `.config(...) { }` call on one of these heads
   (`test("name").config(enabled = false) { }`, `"name".config(...) { }`). Containers are walked as any other code,
   so a leaf counts wherever it is written; the table lists them to show what does not count:

   | Style | Containers | Leaves |
   |---|---|---|
   | StringSpec | | `"name" { }` |
   | FunSpec | `context` | `test` |
   | DescribeSpec | `describe`, `context` | `it` |
   | BehaviorSpec | `given`, `when`, `and`, `context` (also capitalised) | `then`, `Then` |
   | ShouldSpec | `context` | `should` |
   | FreeSpec | `"name" - { }` | `"name" { }` |
   | WordSpec | `"name" should { }`, `"name" when { }` | `"name" { }` |
   | FeatureSpec | `feature` | `scenario` |
   | ExpectSpec | `context` | `expect` |
   | Spek | `describe`, `context`, `group`, `Feature`, `Scenario` | `it`, `test`, `Given`, `When`, `Then`, `And` |

   The disabled variants with an `x` prefix (`xtest`, `xit`, `xdescribe`...) count as their plain form, as a JUnit
   test annotated `@Disabled` counts. In Spek's gherkin style, each step of a scenario is a test, as Spek reports it.
   A leaf written in a loop or in another lambda counts once, as a `dynamicTest(...)` call does, and a leaf is not
   walked for more leaves. Object expressions and local classes are not walked. The calls of the DSL are recognised
   by name inside a spec; only the spec is resolved, so the counts do not depend on the version of Kotest, whose
   scope classes change between releases.
3. **Assertions, by package.** A call whose name starts with `should` (`shouldBe`, `shouldNotBe`, `shouldThrow`,
   `shouldContain`, the infix `should` and `shouldNot`...) is an assertion when it resolves to a function of a package
   under `io.kotest.matchers` or `io.kotest.assertions`, whether it is written as a call (`x.shouldBe(2)`,
   `shouldThrow<E> { }`) or as an infix call (`x shouldBe 2`). Each such call counts, chained ones included. This goes
   into `TestCalls`, so it also holds in the JUnit test methods of Kotlin (Kotest assertions with JUnit 5 are common)
   and of Java. Within a spec, the assertions counted are those inside the lambdas of its leaves.
4. **Rows.** A Kotest or Spek test is a lambda, not a method, so it creates no method row, and the `<init>` row of a
   spec is not a test method. The tests and assertions of a spec count in the test metrics of its class
   (`class.test-methods`, `class.test-asserts`) and, through the class, in those of its package, module and project.
   A spec with at least one test is a test case. Kotest's `AnnotationSpec` uses its own `@Test` annotation, which is
   added to the test annotations, so its methods are test methods as JUnit ones are.

## Out of scope

- Test factories of Kotest (`stringSpec { }`, `funSpec { }` assigned to a value and `include`d), whose tests are
  written outside the spec class.
- Spek 1 (`org.jetbrains.spek.api.Spek`).
- Data-driven tests (`withData`, `forAll`): each counts as written, once.

## Implementation

- `psi/TestCalls`: the Kotest assertion packages; `mayBeAssertion` accepts names starting with `should`, and
  `isAssertionMethod` accepts the qualified names under those packages.
- `kotlin/KotlinSpecs` (new): the styles (their leaves), the spec of a class and the walk that counts its tests and
  the assertions of its leaves.
- `kotlin/KotlinTests`: the assertion walk also looks at infix calls; `isTestCase` adds the specs with tests, while
  JUnit 3 naming keeps the JUnit definition.
- `kotlin/KotlinComputations` (class metrics) and `kotlin/KotlinContributions` (package, module and project) add the
  counts of the specs.
- `psi/JUnitElements`: `io.kotest.core.spec.style.AnnotationSpec.Test` among the test annotations.
- Help (English and Spanish) of the test methods, test cases and test assertions; `CHANGELOG.md`.

## Tests

`KotlinSpecTestMetricsTest`, with minimal Kotlin stubs of the Kotest styles, matchers and Spek: each style, nesting,
`config`, disabled tests, assertions inside and outside leaves, a class named like a style that does not extend it,
a base spec class of the project, a user function called `shouldBe` that is not counted, Kotest assertions in a JUnit
test method, and the package, module and project totals.
