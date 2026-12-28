package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricProvider;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.metrics.DefaultMetricProvider;
import stau.metro.metrics.JavaMetricProvider;
import stau.metro.testutil.MetricTestCase;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/// The Kotlin idiom metrics ([KotlinIdioms]), by the definitions of the plan
/// (`docs/plans/2026-12-04-kotlin-idiom-metrics.md`).
public class KotlinIdiomsTest extends MetricTestCase {

    private int files;

    // the code goes in a file K.kt of package p, in a directory of its own for each call
    private PsiFile kotlin(String code) {
        return myFixture.addFileToProject("d" + (++files) + "/p/K.kt", "package p\n" + code + "\n");
    }

    private Map<String, Double> values(Metric metric, String code) {
        return calculate(metric, List.of(kotlin(code)));
    }

    private double value(Metric metric, String key, String code) {
        final Map<String, Double> values = values(metric, code);
        assertTrue(key + " in " + values, values.containsKey(key));
        return values.get(key);
    }

    // ---- the example of the card ----

    private static final String NULL_SAFETY = """
            class A(val b: B?)
            class B(val c: String?)
            fun f(a: A?, d: String) = a!!.b?.c ?: d""";

    public void testOneOfEachNullSafetyOperator() {
        assertEquals(1.0, value(KotlinMetrics.METHOD_NOT_NULL_ASSERTIONS, "p.KKt.f(A?, String)", NULL_SAFETY));
        assertEquals(1.0, value(KotlinMetrics.METHOD_SAFE_CALLS, "p.KKt.f(A?, String)", NULL_SAFETY));
        assertEquals(1.0, value(KotlinMetrics.METHOD_ELVIS_OPERATORS, "p.KKt.f(A?, String)", NULL_SAFETY));
    }

    public void testThreeNestedScopeFunctions() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertEquals(3.0, value(KotlinMetrics.METHOD_SCOPE_FUNCTION_DEPTH, "p.KKt.g(String)",
                "fun g(x: String) { x.let { it.run { also { } } } }"));
    }

    // ---- null safety ----

    public void testTheOperatorsOfLambdasAndLocalFunctionsAreOfTheMethod() {
        final String code = """
                fun f(l: List<String?>) {
                    l.forEach { it!!.length }
                    fun g(s: String?) = s!!.length
                    val o = object { fun h(s: String?) = s?.length ?: s!! }
                }""";
        assertEquals(Map.of("p.KKt.f(List<String?>)", 3.0), values(KotlinMetrics.METHOD_NOT_NULL_ASSERTIONS, code));
        assertEquals(Map.of("p.KKt.f(List<String?>)", 1.0), values(KotlinMetrics.METHOD_SAFE_CALLS, code));
        assertEquals(Map.of("p.KKt.f(List<String?>)", 1.0), values(KotlinMetrics.METHOD_ELVIS_OPERATORS, code));
    }

    public void testAnAbstractFunctionHasNoValue() {
        assertEquals(Map.of("p.I.b()", 0.0),
                values(KotlinMetrics.METHOD_NOT_NULL_ASSERTIONS, "interface I { fun a(); fun b() {} }"));
    }

    public void testTheCodeOfAClassLeavesOutItsNestedClassesWithARow() {
        final String code = """
                class C(val s: String?) {
                    val p = s!!.length
                    init { s?.length }
                    fun m() = s?.length ?: 0
                    class N { fun n(t: String?) = t!! }
                    companion object { fun c(t: String?) = t!!.length + t!!.length }
                    val o = object { fun x(t: String?) = t!! }
                }""";
        final Map<String, Double> assertions = values(KotlinMetrics.CLASS_NOT_NULL_ASSERTIONS, code);
        assertEquals(Map.of("p.C.N", 1.0, "p.C.Companion", 2.0, "p.C", 2.0), assertions);
        assertEquals(2.0, value(KotlinMetrics.CLASS_SAFE_CALLS, "p.C", code));
        assertEquals(1.0, value(KotlinMetrics.CLASS_ELVIS_OPERATORS, "p.C", code));
    }

    public void testTheInitRowIsTheInitializationCodeOfTheClass() {
        final String code = """
                class C(val s: String?) {
                    val p = s!!.length
                    init { s?.length ?: s!! }
                    fun m() = s!!
                    val o = object { fun x(t: String?) = t!! }
                    val l = listOf(1).map { x -> listOf(x).map { it } }
                }""";
        final Map<String, Double> assertions = values(KotlinMetrics.METHOD_NOT_NULL_ASSERTIONS, code);
        // the member of the object expression has a row of its own, which the <init> row leaves out
        assertEquals(2.0, assertions.get("p.C.<init>(String?)"));
        assertEquals(1.0, assertions.get("p.C.m()"));
        assertEquals(1.0, assertions.get("p.C$1.x(String?)"));
        assertEquals(1.0, value(KotlinMetrics.METHOD_SAFE_CALLS, "p.C.<init>(String?)", code));
        assertEquals(1.0, value(KotlinMetrics.METHOD_ELVIS_OPERATORS, "p.C.<init>(String?)", code));
        assertEquals(2.0, value(KotlinMetrics.METHOD_LAMBDAS, "p.C.<init>(String?)", code));
        assertEquals(2.0, value(KotlinMetrics.METHOD_LAMBDA_DEPTH, "p.C.<init>(String?)", code));
    }

    public void testTheFileClassHasTheValuesOfTheTopLevelCode() {
        final String code = """
                val v: String? = null
                val w = v!!.length
                fun f(s: String?) = s?.length ?: s!!.length
                class C(val s: String?) { fun m() = s!! }""";
        assertEquals(Map.of("p.KKt", 2.0, "p.C", 1.0), values(KotlinMetrics.CLASS_NOT_NULL_ASSERTIONS, code));
        assertEquals(1.0, value(KotlinMetrics.CLASS_SAFE_CALLS, "p.KKt", code));
        assertEquals(1.0, value(KotlinMetrics.CLASS_ELVIS_OPERATORS, "p.KKt", code));
        // three lines of top-level code, two `!!`
        assertEquals(2.0 / 3, value(KotlinMetrics.CLASS_NOT_NULL_ASSERTION_DENSITY, "p.KKt", code), 1e-9);
    }

    public void testAFileWithoutTopLevelCodeHasNoFileClassRow() {
        assertEquals(Map.of("p.C", 1.0),
                values(KotlinMetrics.CLASS_NOT_NULL_ASSERTIONS, "class C(val s: String?) { fun m() = s!! }"));
    }

    public void testTheEntriesOfAnEnumAreItsCode() {
        assertEquals(Map.of("p.E", 1.0), values(KotlinMetrics.CLASS_NOT_NULL_ASSERTIONS,
                "enum class E { A { override fun f(s: String?) = s!! }; open fun f(s: String?) = s }"));
    }

    public void testAnInterfaceHasNoClassValue() {
        assertEquals(Map.of(), values(KotlinMetrics.CLASS_NOT_NULL_ASSERTIONS, "interface I { fun f(s: String?) = s!! }"));
    }

    public void testTheDensityIsOverTheLinesWithoutComments() {
        final String code = """
                fun f(s: String?): Int {
                    // a comment
                    val a = s!!
                    return a.length
                }
                fun e() {}""";
        final Map<String, Double> density = values(KotlinMetrics.METHOD_NOT_NULL_ASSERTION_DENSITY, code);
        assertEquals(0.25, density.get("p.KKt.f(String?)"), 1e-9);
        assertEquals(0.0, density.get("p.KKt.e()"), 1e-9);
    }

    public void testTheDensityOfAClass() {
        final String code = """
                class C(val s: String?) {
                    fun a() = s!!
                    fun b() = s!!.length
                    class N { fun n(t: String?) = t!! }
                }""";
        // the class has 5 lines, 1 of them the nested class
        assertEquals(0.5, value(KotlinMetrics.CLASS_NOT_NULL_ASSERTION_DENSITY, "p.C", code), 1e-9);
    }

    // ---- scope functions ----

    public void testChainedScopeFunctionsAreNotNested() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertEquals(1.0, value(KotlinMetrics.METHOD_SCOPE_FUNCTION_DEPTH, "p.KKt.g(String)",
                "fun g(x: String) = x.let { it.length }.also { println(it) }"));
    }

    public void testWithAndApplyAreScopeFunctions() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertEquals(2.0, value(KotlinMetrics.METHOD_SCOPE_FUNCTION_DEPTH, "p.KKt.g(StringBuilder)",
                "fun g(x: StringBuilder) = with(x) { apply { append(1) } }"));
    }

    public void testAnImportAliasOfAScopeFunctionIsALevel() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        // `also` is the let of the library under the name of another scope function; `map` is no scope function
        assertEquals(3.0, value(KotlinMetrics.METHOD_SCOPE_FUNCTION_DEPTH, "p.KKt.g(String)", """
                import kotlin.collections.map as apply
                import kotlin.let as also
                import kotlin.run as runs
                fun g(x: String) = x.also { it.runs { listOf(this).apply { y -> with(y) { length } } } }"""));
    }

    public void testOtherLambdasDoNotAddALevelNorBreakTheChain() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertEquals(2.0, value(KotlinMetrics.METHOD_SCOPE_FUNCTION_DEPTH, "p.KKt.g(List<String>)",
                "fun g(l: List<String>) = l.let { it.map { s -> s.run { length } } }"));
    }

    public void testAProjectFunctionNamedLetIsNotAScopeFunction() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertEquals(1.0, value(KotlinMetrics.METHOD_SCOPE_FUNCTION_DEPTH, "p.KKt.g(String)", """
                fun <T, R> T.let(block: (T) -> R): R = block(this)
                fun g(x: String) = x.let { it.run { length } }"""));
    }

    public void testScopeFunctionsOfTheInitialization() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertEquals(2.0, value(KotlinMetrics.METHOD_SCOPE_FUNCTION_DEPTH, "p.C.<init>(String)",
                "class C(x: String) { val n = x.let { it.run { length } }; val m = x.also { } }"));
    }

    public void testAScopeFunctionThatDoesNotResolveDoesNotCount() {
        // without the standard library, `let` resolves to nothing
        assertEquals(0.0, value(KotlinMetrics.METHOD_SCOPE_FUNCTION_DEPTH, "p.KKt.g(String)",
                "fun g(x: String) = x.let { it.length }"));
    }

    public void testScopeFunctionsWithALabelledLambda() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertEquals(2.0, value(KotlinMetrics.METHOD_SCOPE_FUNCTION_DEPTH, "p.KKt.g(String)",
                "fun g(x: String) = x.let outer@{ it.also { return@outer it } }"));
    }

    // ---- lambdas ----

    public void testLambdasAndAnonymousFunctionsAndTheirDepth() {
        final String code = """
                fun f(l: List<Int>) = l.map { x -> l.filter { it > x }.size }.let(fun(v: List<Int>) = v.size)
                fun none() = 1""";
        assertEquals(Map.of("p.KKt.f(List<Int>)", 3.0, "p.KKt.none()", 0.0),
                values(KotlinMetrics.METHOD_LAMBDAS, code));
        assertEquals(Map.of("p.KKt.f(List<Int>)", 2.0, "p.KKt.none()", 0.0),
                values(KotlinMetrics.METHOD_LAMBDA_DEPTH, code));
    }

    public void testALocalFunctionDoesNotBreakTheChainOfLambdas() {
        assertEquals(2.0, value(KotlinMetrics.METHOD_LAMBDA_DEPTH, "p.KKt.f()",
                "fun f() { run { fun g() = listOf(1).map { it } } }"));
    }

    // ---- suspend functions ----

    private static final String SUSPEND = """
            suspend fun top() {}
            class S { suspend fun a() {}; fun b() {}; suspend fun c() = 1; class N { suspend fun n() {} } }
            interface R { suspend fun r(); fun s() }
            fun local() { suspend fun l() {} }""";

    public void testTheSuspendFunctionsOfClassesAndInterfaces() {
        // the file class p.KKt has the top-level function `top`
        assertEquals(Map.of("p.S.N", 1.0, "p.S", 2.0, "p.KKt", 1.0),
                values(KotlinMetrics.CLASS_SUSPEND_FUNCTIONS, SUSPEND));
        assertEquals(Map.of("p.R", 1.0), values(KotlinMetrics.INTERFACE_SUSPEND_FUNCTIONS, SUSPEND));
    }

    public void testTheSuspendFunctionsOfAPackageAndAModule() {
        final List<PsiFile> all = List.of(myFixture.addFileToProject("p/S.kt", "package p\n" + SUSPEND),
                myFixture.addFileToProject("p/J.java", "package p; class J { void m() {} }"));
        assertEquals(Map.of("p", 5.0), calculate(KotlinMetrics.PACKAGE_SUSPEND_FUNCTIONS, all));
        assertEquals(Map.of(getModule().getName(), 5.0), calculate(KotlinMetrics.MODULE_SUSPEND_FUNCTIONS, all));
    }

    public void testAJavaPackageHasNoRow() {
        final List<PsiFile> java = List.of(myFixture.addFileToProject("q/J.java", "package q; class J { }"));
        assertEquals(Map.of(), calculate(KotlinMetrics.PACKAGE_SUSPEND_FUNCTIONS, java));
        assertEquals(Map.of(), calculate(KotlinMetrics.PACKAGE_EXTENSION_FUNCTIONS, java));
    }

    // ---- extension functions ----

    public void testTheExtensionFunctionsOfAPackageAndAModule() {
        final String code = """
                fun String.e1() = 1
                class C { fun Int.e2() = 2; fun plain() = 3 }
                val String.property get() = 4
                fun local() { fun String.e3() = 3 }""";
        final List<PsiFile> file = List.of(myFixture.addFileToProject("p/X.kt", "package p\n" + code));
        assertEquals(Map.of("p", 2.0), calculate(KotlinMetrics.PACKAGE_EXTENSION_FUNCTIONS, file));
        assertEquals(Map.of(getModule().getName(), 2.0), calculate(KotlinMetrics.MODULE_EXTENSION_FUNCTIONS, file));
    }

    public void testTheExtensionsThatAClassReceives() {
        final PsiFile types = kotlin("class C\ninterface I\nclass Unused\ntypealias Alias = C");
        final PsiFile java = myFixture.addFileToProject("p/J.java", "package p; public class J { }");
        final PsiFile extensions = myFixture.addFileToProject("q/E.kt", """
                package q
                import p.*
                fun C.a() = 1
                fun C?.b() = 2
                fun I.c() = 3
                fun J.d() = 4
                fun <T> T.e() = 5
                fun Alias.f() = 6
                object O { fun C.g() = 7 }""");
        final List<PsiFile> all = List.of(types, java, extensions);
        final Map<String, Double> classes = calculate(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED, all);
        assertEquals(3.0, classes.get("p.C"));
        assertEquals(0.0, classes.get("p.Unused"));
        assertEquals(1.0, classes.get("p.J"));
        assertEquals(0.0, classes.get("q.O"));
        assertFalse(classes.containsKey("p.I"));
        assertEquals(Map.of("p.I", 1.0), calculate(KotlinMetrics.INTERFACE_EXTENSIONS_RECEIVED, all));
    }

    public void testOnlyTheExtensionsOfTheScopeCount() {
        final PsiFile types = kotlin("class C");
        final PsiFile outside = myFixture.addFileToProject("q/E.kt", "package q\nimport p.C\nfun C.a() = 1");
        assertEquals(Map.of("p.C", 0.0),
                calculate(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED, scopeOf(List.of(types)), List.of(types)));
        assertEquals(Map.of("p.C", 1.0), calculate(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED, List.of(types, outside)));
    }

    // ---- Java and the plugin ----

    public void testJavaCodeHasNoValue() {
        final List<PsiFile> java = List.of(myFixture.addFileToProject("p/J.java",
                "package p; class J { String s; int m() { return s != null ? s.length() : 0; } }"));
        for (final Metric metric : KotlinMetrics.IDIOMS) {
            if (metric.getLevel() == MetricLevel.PROJECT) {
                // the project has its row whatever its files
                assertEquals(metric.getId(), Map.of("project", 0.0), calculate(metric, java));
            } else if (metric != KotlinMetrics.CLASS_EXTENSIONS_RECEIVED) {
                assertEquals(metric.getId(), Map.of(), calculate(metric, java));
            }
        }
        assertEquals(Map.of("p.J", 0.0), calculate(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED, java));
    }

    public void testTheProfileHasEveryIdiomMetric() {
        final Map<String, PrebuiltMetricProfile> profiles = new HashMap<>();
        for (final PrebuiltMetricProfile profile : new KotlinMetricProvider().getPrebuiltProfiles()) {
            profiles.put(profile.getId(), profile);
        }
        final PrebuiltMetricProfile idioms = profiles.get("kotlin-idioms");
        assertNotNull(profiles.keySet().toString(), idioms);
        assertEquals(KotlinMetrics.IDIOMS.stream().map(Metric::getId).collect(Collectors.toSet()),
                idioms.getMetricIds());
        assertTrue(new KotlinMetricProvider().getMetrics().containsAll(KotlinMetrics.IDIOMS));
    }

    public void testOnlyTheKotlinProviderHasTheIdioms() {
        final Set<String> idioms = KotlinMetrics.IDIOMS.stream().map(Metric::getId).collect(Collectors.toSet());
        for (final MetricProvider provider : List.of(new DefaultMetricProvider(), new JavaMetricProvider())) {
            for (final Metric metric : provider.getMetrics()) {
                assertFalse(metric.getId(), idioms.contains(metric.getId()));
            }
            for (final PrebuiltMetricProfile profile : provider.getPrebuiltProfiles()) {
                assertFalse(profile.getId(), profile.getId().equals("kotlin-idioms"));
            }
        }
    }
}
