package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// The functions that Java does not see ([KotlinHiddenFunctions]): the light classes leave out an inline function
/// with a `reified` type parameter, one with a value class in its signature (its JVM name is mangled), a member of a
/// value class and a `@JvmSynthetic` one. Their operations, calls, overrides and tests come from the Kotlin PSI and
/// the Analysis API, which refuses the EDT: the values are computed in a thread of the pool
/// ([KotlinFixtures#inBackground]).
public class KotlinHiddenFunctionsTest extends MetricTestCase {

    // The example of the card: two functions that Java does not see
    private static final String TIMER = """
            package u
            class Timer {
                fun waitFor(d: kotlin.time.Duration) { }
                inline fun <reified T> find(): T? = null
            }
            fun caller(t: Timer) { t.waitFor(kotlin.time.Duration.ZERO); t.find<String>(); t.find<Int>() }
            """;

    private static final String HIERARCHY = """
            package h
            import kotlin.time.Duration
            @JvmInline value class Meters(val v: Int) { fun twice() = Meters(v * 2) }
            open class Base {
                open fun go(m: Meters) { }
                @JvmSynthetic open fun quiet() { }
                inline fun <reified T> make(): T? = null
                fun seen() { }
                private fun secret(m: Meters) { }
            }
            open class Mid : Base() { override fun go(m: Meters) { } }
            class Leaf : Mid() { override fun go(m: Meters) { }; @JvmSynthetic override fun quiet() { } }
            interface Clock { fun tick(d: Duration); fun seen() }
            class Wall : Clock { override fun tick(d: Duration) { }; override fun seen() { } }
            fun use(b: Base, c: Clock, w: Wall) {
                b.go(Meters(1)); b.quiet(); b.make<String>()
                c.tick(Duration.ZERO); w.tick(Duration.ZERO)
                Meters(1).twice()
            }
            """;

    private List<PsiFile> files(String text) {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        return List.of(myFixture.addFileToProject(text.lines().findFirst().orElseThrow().substring(8) + "/K.kt", text));
    }

    private Map<String, Double> values(Metric metric, List<PsiFile> files) {
        return new TreeMap<>(KotlinFixtures.inBackground(() -> calculate(metric, files)));
    }

    private static Map<String, Double> of(Object... keysAndValues) {
        final Map<String, Double> map = new TreeMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], ((Number) keysAndValues[i + 1]).doubleValue());
        }
        return map;
    }

    private static Map<String, Double> only(Map<String, Double> values, String... keys) {
        final Map<String, Double> chosen = new LinkedHashMap<>();
        for (final String key : keys) {
            chosen.put(key, values.get(key));
        }
        return chosen;
    }

    // What the light classes leave out, checked before the change (MTR-24): each case of the card (a value class in
    // the signature, @JvmSynthetic, reified) and a member of a value class; a plain function is seen
    public void testJavaDoesNotSeeTheseFunctions() {
        final KtFile file = (KtFile) files(HIERARCHY).getFirst();
        final Map<String, Boolean> hidden = new TreeMap<>();
        for (final Map.Entry<KtDeclaration, String> row : KotlinKeys.ofMethods(file).entrySet()) {
            if (KotlinRows.isInitRow(row.getKey())) {
                continue; // the <init> row of a class is not a function
            }
            hidden.put(row.getValue(), KotlinGraph.methodOf(row.getKey()) == null);
            assertEquals(row.getValue(), KotlinGraph.methodOf(row.getKey()) == null,
                    KotlinHiddenFunctions.isHidden(row.getKey()));
        }
        assertEquals(Boolean.TRUE, hidden.get("h.Base.go(Meters)"));        // a value class in the signature
        assertEquals(Boolean.TRUE, hidden.get("h.Base.quiet()"));           // @JvmSynthetic
        assertEquals(Boolean.TRUE, hidden.get("h.Base.make()"));            // reified
        assertEquals(Boolean.TRUE, hidden.get("h.Meters.twice()"));         // a member of a value class
        assertEquals(Boolean.TRUE, hidden.get("h.Clock.tick(Duration)"));
        assertEquals(Boolean.FALSE, hidden.get("h.Base.seen()"));
        assertEquals(Boolean.FALSE, hidden.get("h.KKt.use(Base, Clock, Wall)"));
    }

    // The method and the class metrics agree on the methods of Timer: two rows, two operations, two with calls
    public void testTheMethodsOfTimerAgreeAtBothLevels() {
        final List<PsiFile> files = files(TIMER);
        final KtFile file = (KtFile) files.getFirst();
        final KtClassOrObject timer = KotlinRows.classes(file).getFirst();
        assertEquals(2, KotlinRows.methodsOf(timer).size());
        // and the file class, whose only operation is caller
        assertEquals(Map.of("u.Timer", 2.0, "u.KKt", 1.0), values(ClassMetrics.CLASS_SIZE_OPERATIONS, files));
        assertEquals(Map.of("u.Timer", 2.0, "u.KKt", 1.0), values(ClassMetrics.NUM_OPERATIONS_ADDED, files));
        assertEquals(of("u.Timer.waitFor(kotlin.time.Duration)", 1, "u.Timer.find()", 2, "u.KKt.caller(Timer)", 0),
                values(MethodMetrics.NUM_TIMES_CALLED, files));
        assertEquals(of("u.Timer.waitFor(kotlin.time.Duration)", 1, "u.Timer.find()", 2, "u.KKt.caller(Timer)", 0),
                values(MethodMetrics.NUM_TIMES_CALLED_PRODUCT, files));
    }

    public void testTheOperationsCountTheFunctionsThatJavaDoesNotSee() {
        final List<PsiFile> files = files(HIERARCHY);
        // Base: seen, go, quiet, make, secret; Mid: go, and quiet, make and seen inherited; Leaf: go, quiet, and
        // make and seen inherited; Wall: tick and seen; Meters: twice and its constructor, which Java does not see
        // either and nobody added; the file class: use
        assertEquals(of("h.Base", 5, "h.Mid", 4, "h.Leaf", 4, "h.Wall", 2, "h.Meters", 2, "h.KKt", 1),
                values(ClassMetrics.CLASS_SIZE_OPERATIONS, files));
        assertEquals(of("h.Base", 5, "h.Mid", 0, "h.Leaf", 0, "h.Wall", 2, "h.Meters", 1, "h.KKt", 1),
                values(ClassMetrics.NUM_OPERATIONS_ADDED, files));
        assertEquals(of("h.Base", 0, "h.Mid", 3, "h.Leaf", 2, "h.Wall", 0, "h.Meters", 0),
                values(ClassMetrics.NUM_OPERATIONS_INHERITED, files));
        assertEquals(of("h.Base", 0, "h.Mid", 1, "h.Leaf", 2, "h.Wall", 0, "h.Meters", 0),
                values(ClassMetrics.NUM_OPERATIONS_OVERRIDDEN, files));
        assertEquals(of("h.Clock", 2), values(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS, files));
        // the sums of the operations and the attributes take the operations that Java does not see too
        assertEquals(of("h.Clock", 2), values(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS_ATTRIBUTES, files));
        assertEquals(5.0, values(ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES, files).get("h.Base"));
    }

    public void testTheCallsOfTheFunctionsThatJavaDoesNotSee() {
        final Map<String, Double> values = values(MethodMetrics.NUM_TIMES_CALLED, files(HIERARCHY));
        // a call through the function that a function overrides counts for it, as in Java
        assertEquals(of("h.Base.go(Meters)", 1, "h.Mid.go(Meters)", 1, "h.Leaf.go(Meters)", 1, "h.Base.quiet()", 1,
                        "h.Leaf.quiet()", 1, "h.Base.make()", 1, "h.Base.secret(Meters)", 0,
                        "h.Clock.tick(Duration)", 1, "h.Wall.tick(Duration)", 2, "h.Meters.twice()", 1,
                        "h.Base.seen()", 0),
                new TreeMap<>(only(values, "h.Base.go(Meters)", "h.Mid.go(Meters)", "h.Leaf.go(Meters)",
                        "h.Base.quiet()", "h.Leaf.quiet()", "h.Base.make()", "h.Base.secret(Meters)",
                        "h.Clock.tick(Duration)", "h.Wall.tick(Duration)", "h.Meters.twice()", "h.Base.seen()")));
    }

    public void testTheOverridesOfTheFunctionsThatJavaDoesNotSee() {
        final List<PsiFile> files = files(HIERARCHY);
        // only open functions of open classes: not make or seen (final), not secret (private), not those of Leaf,
        // Wall or Meters (final classes)
        assertEquals(of("h.Base.go(Meters)", 2, "h.Base.quiet()", 1, "h.Mid.go(Meters)", 1),
                values(MethodMetrics.NUM_OVERRIDES, files));
        assertEquals(of("h.Clock.tick(Duration)", 1, "h.Clock.seen()", 1),
                values(MethodMetrics.NUM_IMPLEMENTATIONS, files));
    }

    // A test function that Java does not see is a test method; one of a value class is not, as JUnit cannot create
    // a value class
    public void testATestFunctionThatJavaDoesNotSee() {
        underTestRoot(() -> {
            KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
            myFixture.addFileToProject("tests/org/junit/Test.java", "package org.junit;\npublic @interface Test { }\n");
            myFixture.addFileToProject("tests/junit/framework/TestCase.java",
                    "package junit.framework;\npublic class TestCase { }\n");
            final List<PsiFile> files = List.of(myFixture.addFileToProject("tests/v/K.kt", """
                    package v
                    import org.junit.Test
                    import kotlin.time.Duration
                    fun assertTrue(b: Boolean) {}
                    class Hidden {
                        @Test @JvmSynthetic fun quiet() { assertTrue(true) }
                        @Test fun timed(d: Duration) { assertTrue(true); assertTrue(false) }
                        fun helper(d: Duration) { assertTrue(true) }
                    }
                    class Old : junit.framework.TestCase() { @JvmSynthetic fun testQuiet() { assertTrue(true) } }
                    @JvmInline value class V(val x: Int) { @Test fun t() {} }
                    """));
            assertEquals(of("v.Hidden", 2, "v.Old", 1, "v.V", 0), values(ClassMetrics.NUM_TEST_METHODS, files));
            assertEquals(of("v.Hidden", 3, "v.Old", 1, "v.V", 0), values(ClassMetrics.NUM_TEST_ASSERTS, files));
            assertEquals(Map.of("v", 3.0), values(PackageMetrics.NUM_TEST_METHODS, files));
            // Hidden is a test case only by the functions that Java does not see
            assertEquals(Map.of("v", 2.0), values(PackageMetrics.NUM_TEST_CASES, files));
        });
    }
}
