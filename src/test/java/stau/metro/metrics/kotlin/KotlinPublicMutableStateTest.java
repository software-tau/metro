package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The public mutable state of the Kotlin classes ([KotlinDesignIdioms#publicStateOf]), with values computed by hand,
/// and what the three design idioms share: one run, Java code and the profile.
public class KotlinPublicMutableStateTest extends MetricTestCase {

    private static final String STATE = """
            class A(var a: Int, val b: Int, val c: MutableList<Int>, private var d: Int) {
                var e = 1
                lateinit var f: String
                var g = 1
                    private set
                internal var h = 1
                private var i = 1
                protected var j = 1
                val k: List<Int> = listOf()
                val l: MutableMap<String, Int>? = null
                var m: List<Int> = listOf()
                    private set
                var n: MutableList<Int> = mutableListOf()
                    private set
                val o = mutableListOf<Int>()
                val p = ArrayList<Int>()
                val q = listOf(1)
                val r: java.util.HashMap<String, Int> = java.util.HashMap()
                val s = listOf(1).toMutableList()
                val t = "ab".toMutableList()
                val u = listOf(1).toList()
                var Int.ext: Int
                    get() = 0
                    set(value) {}
                var computed: Int
                    get() = 0
                    set(value) {}
                companion object { var counter = 0 }
                class Nested { var x = 0 }
                private class Hidden { var y = 0 }
                internal class Inner { var z = 0 }
            }
            abstract class B { abstract var x: Int; open var y = 0 }
            interface I { var x: Int }
            object O { var state = 0; const val K = 1 }
            internal class Internal { var x = 0 }
            enum class E(var weight: Int) { ONE(1) }
            var top = 0
            val topList: MutableList<Int> = mutableListOf()
            private var hiddenTop = 0
            fun f() { val local = object { var x = 0 }; local.x++ }""";

    private int dirs;

    private PsiFile kotlin(String code) {
        return myFixture.addFileToProject("d" + (++dirs) + "/p/K.kt", "package p\n" + code + "\n");
    }

    private Map<String, Double> values(Metric metric, List<PsiFile> files) {
        return KotlinFixtures.calculateInBackground(getProject(), new AnalysisScope(getProject()), List.of(metric),
                files).get(metric);
    }

    public void testThePropertiesThatAnyCodeCanChange() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> file = List.of(kotlin(STATE));
        // A: a and c of the constructor; e, f, l, n (a mutable list behind a private setter), o, p, r, s, t and
        // computed
        assertEquals(Map.of("p.A", 12.0, "p.A.Companion", 1.0, "p.A.Nested", 1.0, "p.A.Hidden", 0.0,
                        "p.A.Inner", 0.0, "p.B", 1.0, "p.O", 1.0, "p.Internal", 0.0, "p.E", 1.0, "p.KKt", 2.0),
                values(KotlinMetrics.CLASS_PUBLIC_MUTABLE_STATE, file));
        assertEquals(Map.of("p", 19.0), values(KotlinMetrics.PACKAGE_PUBLIC_MUTABLE_STATE, file));
        assertEquals(Map.of(getModule().getName(), 19.0), values(KotlinMetrics.MODULE_PUBLIC_MUTABLE_STATE, file));
        assertEquals(Map.of("project", 19.0), values(KotlinMetrics.PROJECT_PUBLIC_MUTABLE_STATE, file));
    }

    public void testWithoutTheStandardLibraryTheWrittenNamesDecide() {
        final List<PsiFile> file = List.of(kotlin("""
                typealias Bag = MutableList<Int>
                class S {
                    val list: MutableList<Int>? = null
                    val qualified: kotlin.collections.MutableSet<Int>? = null
                    val bag: Bag? = null
                    val made = mutableMapOf<String, Int>()
                    val readOnly: List<Int>? = null
                }"""));
        assertEquals(Map.of("p.S", 3.0), values(KotlinMetrics.CLASS_PUBLIC_MUTABLE_STATE, file));
    }

    public void testAClassOrFunctionOfTheProjectWithTheNameOfACollectionDoesNotCount() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> file = List.of(kotlin("""
                class MutableList
                fun mutableListOf() = 1
                class S {
                    val own: MutableList = MutableList()
                    val made = mutableListOf()
                }"""));
        assertEquals(Map.of("p.MutableList", 0.0, "p.S", 0.0, "p.KKt", 0.0), values(KotlinMetrics.CLASS_PUBLIC_MUTABLE_STATE, file));
    }

    // ---- the three design idioms

    // the <init> row of a class is the class itself: the values of the method rows and those of the class rows of one
    // run must not be mixed, whichever metric comes first
    public void testTheMethodAndTheClassMetricsOfOneRunKeepTheirValues() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> files = List.of(kotlin("""
                sealed class Shape {
                    var hits = 0
                    val parts = listOf(listOf(1)).map { it.map { it + 1 } }
                    fun area(): Int = when (this) { is Circle -> 1; is Square -> 2 }
                }
                class Circle : Shape()
                class Square : Shape()
                fun name(s: Shape) = when (s) { is Circle -> "c"; else -> "s" }"""));
        final List<Metric> methodsFirst = List.of(KotlinMetrics.METHOD_NESTED_IMPLICIT_IT,
                KotlinMetrics.CLASS_PUBLIC_MUTABLE_STATE, KotlinMetrics.CLASS_WHEN_OVER_TYPE);
        for (final List<Metric> order : List.of(methodsFirst, methodsFirst.reversed())) {
            final Map<Metric, Map<String, Double>> values = KotlinFixtures.calculateInBackground(getProject(),
                    new AnalysisScope(getProject()), order, files);
            assertEquals(order + ": " + values, 1.0,
                    values.get(KotlinMetrics.METHOD_NESTED_IMPLICIT_IT).get("p.Shape.<init>()"));
            assertEquals(order + ": " + values, 0.0,
                    values.get(KotlinMetrics.METHOD_NESTED_IMPLICIT_IT).get("p.Shape.area()"));
            assertEquals(order + ": " + values, Map.of("p.Shape", 1.0, "p.Circle", 0.0, "p.Square", 0.0, "p.KKt", 0.0),
                    values.get(KotlinMetrics.CLASS_PUBLIC_MUTABLE_STATE));
            assertEquals(order + ": " + values, Map.of("p.Shape", 2.0),
                    values.get(KotlinMetrics.CLASS_WHEN_OVER_TYPE));
        }
    }

    public void testJavaCodeHasNoValueButItsSealedAndEnumTypes() {
        final List<PsiFile> java = List.of(
                myFixture.addFileToProject("p/J.java", "package p; public class J { public int x; void m() {} }"),
                myFixture.addFileToProject("p/Kind.java", "package p; public enum Kind { A }"));
        for (final Metric metric : KotlinMetrics.DESIGN_IDIOMS) {
            final Map<String, Double> expected = metric == KotlinMetrics.CLASS_WHEN_OVER_TYPE ? Map.of("p.Kind", 0.0)
                    : metric.getLevel() == MetricLevel.PROJECT ? Map.of("project", 0.0) : Map.of();
            assertEquals(metric.getId(), expected, values(metric, java));
        }
    }

    public void testTheDesignIdiomsAreInTheKotlinIdiomsProfile() {
        final PrebuiltMetricProfile idioms = new KotlinMetricProvider().getPrebuiltProfiles().stream()
                .filter(profile -> profile.getId().equals("kotlin-idioms"))
                .findFirst()
                .orElseThrow();
        for (final Metric metric : KotlinMetrics.DESIGN_IDIOMS) {
            assertTrue(metric.getId(), idioms.getMetricIds().contains(metric.getId()));
        }
    }
}
