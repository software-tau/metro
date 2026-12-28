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

    // The type of a property with neither a written type nor an initializer is not read, and the file keeps its values
    public void testAPropertyWithADelegateOrAnAccessorAndNoTypeIsNoState() {
        for (final String property : List.of("val z by lazy { 1 }", "val z get() = 1")) {
            final List<PsiFile> file = List.of(kotlin("class A { " + property + "; var y = 1 }\n" + property));
            assertEquals(property, Map.of("p.A", 1.0, "p.KKt", 0.0),
                    values(KotlinMetrics.CLASS_PUBLIC_MUTABLE_STATE, file));
            assertEquals(property, Map.of("p", 1.0), values(KotlinMetrics.PACKAGE_PUBLIC_MUTABLE_STATE, file));
            assertEquals(property, Map.of(getModule().getName(), 1.0),
                    values(KotlinMetrics.MODULE_PUBLIC_MUTABLE_STATE, file));
            assertEquals(property, Map.of("project", 1.0), values(KotlinMetrics.PROJECT_PUBLIC_MUTABLE_STATE, file));
        }
    }

    public void testThePropertiesThatAnyCodeCanChange() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> file = List.of(kotlin(STATE));
        // A: a and c of the constructor; e, f, l, n (a mutable list behind a private setter), o, p, r, s, t and
        // computed; and counter, of its companion object
        assertEquals(Map.of("p.A", 13.0, "p.A.Companion", 0.0, "p.A.Nested", 1.0, "p.A.Hidden", 0.0,
                        "p.A.Inner", 0.0, "p.B", 1.0, "p.O", 1.0, "p.Internal", 0.0, "p.E", 1.0, "p.KKt", 2.0),
                values(KotlinMetrics.CLASS_PUBLIC_MUTABLE_STATE, file));
        assertEquals(Map.of("p", 19.0), values(KotlinMetrics.PACKAGE_PUBLIC_MUTABLE_STATE, file));
        assertEquals(Map.of(getModule().getName(), 19.0), values(KotlinMetrics.MODULE_PUBLIC_MUTABLE_STATE, file));
        assertEquals(Map.of("project", 19.0), values(KotlinMetrics.PROJECT_PUBLIC_MUTABLE_STATE, file));
    }

    // Once, on the row of the class that declares it, as a public static field of a Java class
    public void testTheStateOfACompanionObjectIsOfTheClassThatDeclaresIt() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> file = List.of(kotlin("""
                class Open { var own = 0; companion object { var shared = 0; val names = mutableListOf<String>() } }
                class Closed { var own = 0; private companion object { var shared = 0 } }
                internal class Inner { companion object { var shared = 0 } }
                interface Plugin { companion object { var loaded = 0 } }
                object Registry { var count = 0 }"""));
        // the companion object of an interface keeps its own: an interface has no row in the class metrics
        assertEquals(Map.of("p.Open", 3.0, "p.Open.Companion", 0.0, "p.Closed", 1.0, "p.Closed.Companion", 0.0,
                        "p.Inner", 0.0, "p.Inner.Companion", 0.0, "p.Plugin.Companion", 1.0, "p.Registry", 1.0),
                values(KotlinMetrics.CLASS_PUBLIC_MUTABLE_STATE, file));
        // each property once in the package, the module and the project
        assertEquals(Map.of("p", 6.0), values(KotlinMetrics.PACKAGE_PUBLIC_MUTABLE_STATE, file));
        assertEquals(Map.of(getModule().getName(), 6.0), values(KotlinMetrics.MODULE_PUBLIC_MUTABLE_STATE, file));
        assertEquals(Map.of("project", 6.0), values(KotlinMetrics.PROJECT_PUBLIC_MUTABLE_STATE, file));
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

    // With the standard library, and without it, where the name that the import tells decides
    public void testAnImportAliasOfATypeOrOfAFunctionIsFollowed() {
        assertAliases();
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertAliases();
    }

    private void assertAliases() {
        final List<PsiFile> file = List.of(kotlin("""
                import kotlin.collections.List as Items
                import kotlin.collections.MutableList as MList
                import kotlin.collections.mutableSetOf as setOfMine
                import java.util.TreeMap as Tree
                class S {
                    val declared: MList<Int>? = null
                    val made = setOfMine<Int>()
                    val constructed = Tree<Int, Int>()
                    val readOnly: Items<Int>? = null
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
