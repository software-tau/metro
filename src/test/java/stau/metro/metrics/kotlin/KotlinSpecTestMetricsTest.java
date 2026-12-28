package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The tests of Kotest and Spek specs, which are lambdas, and the assertions of Kotest, with minimal stubs of both
/// frameworks (`docs/plans/2026-12-04-kotest-spek.md`).
public class KotlinSpecTestMetricsTest extends MetricTestCase {

    private static final String MODULE = "light_idea_test_case";

    private void addStubs() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        myFixture.addFileToProject("tests/io/kotest/core/spec/style/Styles.kt", """
                package io.kotest.core.spec.style
                abstract class Spec
                class TestHead { fun config(enabled: Boolean = true, test: () -> Unit) {} }
                abstract class StringSpec(body: StringSpec.() -> Unit = {}) : Spec() {
                    operator fun String.invoke(test: () -> Unit) {}
                    fun String.config(enabled: Boolean = true, test: () -> Unit) {}
                }
                abstract class FunSpec(body: FunSpec.() -> Unit = {}) : Spec() {
                    fun context(name: String, body: FunSpec.() -> Unit) {}
                    fun test(name: String, test: () -> Unit) {}
                    fun xtest(name: String, test: () -> Unit) {}
                    fun test(name: String): TestHead = TestHead()
                }
                abstract class DescribeSpec(body: DescribeSpec.() -> Unit = {}) : Spec() {
                    fun describe(name: String, body: DescribeSpec.() -> Unit) {}
                    fun context(name: String, body: DescribeSpec.() -> Unit) {}
                    fun it(name: String, test: () -> Unit) {}
                    fun xit(name: String, test: () -> Unit) {}
                }
                abstract class BehaviorSpec(body: BehaviorSpec.() -> Unit = {}) : Spec() {
                    fun given(name: String, body: BehaviorSpec.() -> Unit) {}
                    fun `when`(name: String, body: BehaviorSpec.() -> Unit) {}
                    fun When(name: String, body: BehaviorSpec.() -> Unit) {}
                    fun and(name: String, body: BehaviorSpec.() -> Unit) {}
                    fun then(name: String, test: () -> Unit) {}
                    fun Then(name: String, test: () -> Unit) {}
                }
                abstract class ShouldSpec(body: ShouldSpec.() -> Unit = {}) : Spec() {
                    fun context(name: String, body: ShouldSpec.() -> Unit) {}
                    fun should(name: String, test: () -> Unit) {}
                }
                abstract class FreeSpec(body: FreeSpec.() -> Unit = {}) : Spec() {
                    operator fun String.minus(body: FreeSpec.() -> Unit) {}
                    operator fun String.invoke(test: () -> Unit) {}
                }
                abstract class WordSpec(body: WordSpec.() -> Unit = {}) : Spec() {
                    infix fun String.should(body: WordSpec.() -> Unit) {}
                    infix fun String.When(body: WordSpec.() -> Unit) {}
                    operator fun String.invoke(test: () -> Unit) {}
                }
                abstract class FeatureSpec(body: FeatureSpec.() -> Unit = {}) : Spec() {
                    fun feature(name: String, body: FeatureSpec.() -> Unit) {}
                    fun scenario(name: String, test: () -> Unit) {}
                }
                abstract class ExpectSpec(body: ExpectSpec.() -> Unit = {}) : Spec() {
                    fun context(name: String, body: ExpectSpec.() -> Unit) {}
                    fun expect(name: String, test: () -> Unit) {}
                }
                abstract class AnnotationSpec : Spec() {
                    annotation class Test
                }
                """);
        myFixture.addFileToProject("tests/io/kotest/matchers/Should.kt", """
                package io.kotest.matchers
                class Matcher<T>
                infix fun <T> T.shouldBe(expected: T?) {}
                infix fun <T> T.shouldNotBe(expected: T?) {}
                infix fun <T> T.should(matcher: Matcher<T>) {}
                fun <T : Any> T?.shouldNotBeNull(): T = this!!
                """);
        myFixture.addFileToProject("tests/io/kotest/matchers/collections/Collections.kt", """
                package io.kotest.matchers.collections
                import io.kotest.matchers.Matcher
                infix fun <T> Collection<T>.shouldContain(t: T): Collection<T> = this
                fun <T> beEmpty(): Matcher<Collection<T>> = Matcher()
                """);
        myFixture.addFileToProject("tests/io/kotest/assertions/throwables/Throwables.kt", """
                package io.kotest.assertions.throwables
                inline fun <reified T : Throwable> shouldThrow(block: () -> Any?): T = throw IllegalStateException()
                """);
        myFixture.addFileToProject("tests/org/spekframework/spek2/Spek.kt", """
                package org.spekframework.spek2
                class Root {
                    fun describe(name: String, body: Root.() -> Unit) {}
                    fun it(name: String, test: () -> Unit) {}
                    fun Feature(name: String, body: Root.() -> Unit) {}
                    fun Scenario(name: String, body: Root.() -> Unit) {}
                    fun Given(name: String, step: () -> Unit) {}
                    fun When(name: String, step: () -> Unit) {}
                    fun Then(name: String, step: () -> Unit) {}
                    fun And(name: String, step: () -> Unit) {}
                }
                abstract class Spek(val root: Root.() -> Unit)
                """);
        myFixture.addFileToProject("tests/org/junit/Test.java", "package org.junit;\npublic @interface Test { }\n");
    }

    private static final String KOTEST = """
            package ks
            import io.kotest.core.spec.style.*
            import io.kotest.matchers.should
            import io.kotest.matchers.shouldBe
            import io.kotest.matchers.shouldNotBe
            import io.kotest.matchers.shouldNotBeNull
            import io.kotest.matchers.collections.beEmpty
            import io.kotest.matchers.collections.shouldContain
            import io.kotest.assertions.throwables.shouldThrow
            class MathSpec : StringSpec({ "adds" { (1 + 1) shouldBe 2 } })
            class StringConfig : StringSpec({
                "a".config(enabled = false) { 1 shouldNotBe 2; listOf(1) shouldContain 1 }
                listOf(1, 2).forEach { n -> "b $n" { n.shouldNotBeNull() } }
            })
            class Fun : FunSpec({
                test("a") { shouldThrow<IllegalStateException> { error("x") } }
                context("c") {
                    test("b") { emptyList<Int>() should beEmpty() }
                    xtest("d") { }
                    context("e") { test("f").config(enabled = false) { 1.shouldBe(1) } }
                }
            })
            class Describe : DescribeSpec({
                describe("d") { it("a") { 1 shouldBe 1 }; context("c") { xit("b") {} } }
            })
            class Behavior : BehaviorSpec({
                given("g") {
                    `when`("w") { then("t") { 1 shouldBe 1 } }
                    When("W") { Then("T") {}; and("a") { then("t2") {} } }
                }
            })
            class Should : ShouldSpec({ should("a") { 1 shouldBe 1 }; context("c") { should("b") {} } })
            class Free : FreeSpec({ "a" - { "b" { 1 shouldBe 1 }; "c" - { "d" {} } } })
            class Word : WordSpec({ "a" should { "b" { 1 shouldBe 1 } }; "c" When { "d" should { "e" {} } } })
            class Feat : FeatureSpec({ feature("f") { scenario("s") { 1 shouldBe 1 } } })
            class Expect : ExpectSpec({ context("c") { expect("e") { 1 shouldBe 1 } } })
            class InInit : FunSpec() { init { test("a") { 1 shouldBe 1 } } }
            abstract class ProjectSpec(body: FunSpec.() -> Unit) : FunSpec(body)
            class ViaBase : ProjectSpec({ test("a") {} })
            class Empty : StringSpec()
            class Outside : StringSpec({ 1 shouldBe 1; "a" { val o = object : Runnable { override fun run() { 2 shouldBe 2 } } } })
            class Ann : AnnotationSpec() { @Test fun a() { 1 shouldBe 1 }; fun helper() { 2 shouldBe 2 } }
            """;

    public void testTheKotestStylesCountTheirLeavesAndAssertions() {
        underTestRoot(() -> {
            addStubs();
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/ks/Specs.kt", KOTEST));
            assertEquals(Map.ofEntries(Map.entry("ks.MathSpec", 1.0), Map.entry("ks.StringConfig", 2.0),
                    Map.entry("ks.Fun", 4.0), Map.entry("ks.Describe", 2.0), Map.entry("ks.Behavior", 3.0),
                    Map.entry("ks.Should", 2.0), Map.entry("ks.Free", 2.0), Map.entry("ks.Word", 2.0),
                    Map.entry("ks.Feat", 1.0), Map.entry("ks.Expect", 1.0), Map.entry("ks.InInit", 1.0),
                    Map.entry("ks.ProjectSpec", 0.0), Map.entry("ks.ViaBase", 1.0), Map.entry("ks.Empty", 0.0),
                    Map.entry("ks.Outside", 1.0), Map.entry("ks.Ann", 1.0)),
                    calculate(ClassMetrics.NUM_TEST_METHODS, files));
            // an assertion outside a leaf or in a helper is not counted; one in an object expression of a leaf is
            assertEquals(Map.ofEntries(Map.entry("ks.MathSpec", 1.0), Map.entry("ks.StringConfig", 3.0),
                    Map.entry("ks.Fun", 3.0), Map.entry("ks.Describe", 1.0), Map.entry("ks.Behavior", 1.0),
                    Map.entry("ks.Should", 1.0), Map.entry("ks.Free", 1.0), Map.entry("ks.Word", 1.0),
                    Map.entry("ks.Feat", 1.0), Map.entry("ks.Expect", 1.0), Map.entry("ks.InInit", 1.0),
                    Map.entry("ks.ProjectSpec", 0.0), Map.entry("ks.ViaBase", 0.0), Map.entry("ks.Empty", 0.0),
                    Map.entry("ks.Outside", 1.0), Map.entry("ks.Ann", 1.0)),
                    calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
            assertAllLevels(24.0, files, PackageMetrics.NUM_TEST_METHODS, PackageMetrics.NUM_TEST_METHODS_RECURSIVE,
                    ModuleMetrics.NUM_TEST_METHODS, ProjectMetrics.NUM_TEST_METHODS, "ks");
            assertAllLevels(17.0, files, PackageMetrics.NUM_TEST_ASSERTS, PackageMetrics.NUM_TEST_ASSERTS_RECURSIVE,
                    ModuleMetrics.NUM_TEST_ASSERTS, ProjectMetrics.NUM_TEST_ASSERTS, "ks");
            // every class but ProjectSpec and Empty, which have no tests
            assertAllLevels(14.0, files, PackageMetrics.NUM_TEST_CASES, PackageMetrics.NUM_TEST_CASES_RECURSIVE,
                    ModuleMetrics.NUM_TEST_CASES, ProjectMetrics.NUM_TEST_CASES, "ks");
        });
    }

    public void testTheExampleOfTheCard() {
        underTestRoot(() -> {
            addStubs();
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/kc/MathSpec.kt", """
                    package kc
                    import io.kotest.core.spec.style.StringSpec
                    import io.kotest.matchers.shouldBe
                    class MathSpec : StringSpec({ "adds" { (1 + 1) shouldBe 2 } })
                    """));
            assertEquals(Map.of("kc.MathSpec", 1.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
            assertEquals(Map.of("kc.MathSpec", 1.0), calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
            assertEquals(Map.of("kc", 1.0), calculate(PackageMetrics.NUM_TEST_CASES, files));
        });
    }

    public void testTheSpecificationAndGherkinStylesOfSpek() {
        underTestRoot(() -> {
            addStubs();
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/sp/Calc.kt", """
                    package sp
                    import io.kotest.matchers.shouldBe
                    import org.spekframework.spek2.Spek
                    object Calc : Spek({
                        describe("calc") { it("adds") { 1 shouldBe 1 }; it("subtracts") {} }
                        Feature("f") {
                            Scenario("s") { Given("g") {}; When("w") {}; Then("t") { 1 shouldBe 1 }; And("a") {} }
                        }
                    })
                    """));
            assertEquals(Map.of("sp.Calc", 6.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
            assertEquals(Map.of("sp.Calc", 2.0), calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
            assertAllLevels(6.0, files, PackageMetrics.NUM_TEST_METHODS, PackageMetrics.NUM_TEST_METHODS_RECURSIVE,
                    ModuleMetrics.NUM_TEST_METHODS, ProjectMetrics.NUM_TEST_METHODS, "sp");
            assertAllLevels(1.0, files, PackageMetrics.NUM_TEST_CASES, PackageMetrics.NUM_TEST_CASES_RECURSIVE,
                    ModuleMetrics.NUM_TEST_CASES, ProjectMetrics.NUM_TEST_CASES, "sp");
        });
    }

    public void testAStyleIsToldByItsResolvedSupertypeNotByItsName() {
        underTestRoot(() -> {
            addStubs();
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/fk/Fake.kt", """
                    package fk
                    import io.kotest.matchers.shouldBe
                    abstract class StringSpec(body: StringSpec.() -> Unit = {}) {
                        operator fun String.invoke(test: () -> Unit) {}
                    }
                    class Fake : StringSpec({ "a" { 1 shouldBe 1 } })
                    """));
            assertEquals(Map.of("fk.StringSpec", 0.0, "fk.Fake", 0.0), calculate(ClassMetrics.NUM_TEST_METHODS, files));
            assertEquals(Map.of("fk.StringSpec", 0.0, "fk.Fake", 0.0), calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
            assertEquals(Map.of("fk", 0.0), calculate(PackageMetrics.NUM_TEST_CASES, files));
        });
    }

    public void testKotestAssertionsCountInJUnitTestsByTheirPackage() {
        underTestRoot(() -> {
            addStubs();
            final List<PsiFile> files = List.of(
                    myFixture.addFileToProject("tests/kj/K.kt", """
                            package kj
                            import io.kotest.matchers.shouldBe
                            import io.kotest.matchers.collections.shouldContain
                            import org.junit.Test
                            class KotestInJUnit {
                                @Test fun a() { 1 shouldBe 1; listOf(1).shouldContain(1).shouldContain(1) }
                            }
                            """),
                    myFixture.addFileToProject("tests/kj/Own.kt", """
                            package kj
                            import org.junit.Test
                            infix fun Int.shouldBe(other: Int) {}
                            class OwnShouldBe { @Test fun a() { 1 shouldBe 1; 2.shouldBe(2) } }
                            """),
                    myFixture.addFileToProject("tests/kj/J.java", """
                            package kj;
                            import static io.kotest.matchers.ShouldKt.shouldBe;
                            class JavaKotest { @org.junit.Test public void a() { shouldBe(1, 1); } }
                            """));
            assertEquals(Map.of("kj.KotestInJUnit", 3.0, "kj.OwnShouldBe", 0.0, "kj.JavaKotest", 1.0),
                    calculate(ClassMetrics.NUM_TEST_ASSERTS, files));
            assertEquals(Map.of("kj", 4.0), calculate(PackageMetrics.NUM_TEST_ASSERTS, files));
        });
    }

    private void assertAllLevels(double expected, List<PsiFile> files, Metric pkg, Metric recursive, Metric module,
                                 Metric project, String packageName) {
        assertEquals(Map.of(packageName, expected), calculate(pkg, files));
        assertEquals(Map.of(packageName, expected), calculate(recursive, files));
        assertEquals(Map.of(MODULE, expected), calculate(module, files));
        assertEquals(Map.of("project", expected), calculate(project, files));
    }
}
