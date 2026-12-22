package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// TCC, LCC and LCOM-HS (`class.tcc`, `class.lcc`, `class.lcom-hs`) of Kotlin classes and of their Java twins,
/// computed in the same test, with the values worked out by hand. A class without a value has no entry.
public class KotlinAttributeCohesionTest extends MetricTestCase {

    private static final double DELTA = 1e-12;

    // Card: the case of the card, a and b; f1 and f2 use a, g uses b.
    // Chain: p-a, q-a,b, r-b, s-c; the chain p-q-r joins (p,r) in LCC only.
    // Getter: useX calls the getter of x, so it uses x.
    // Private: helper is no member of the pairs, but p uses a and b through it.
    // Backing: the setter only writes the backing field of x; it does not call the getter, which also reads y.
    // Hidden: the accessor of a private computed property is not visible; p uses a through it.
    // WithCompanion: K and make of the companion object are an attribute and a method of the class.
    private static final String K = """
            package k
            class Card { var a = 0; var b = 0; fun f1() = a; fun f2() { a = 2 }; fun g() = b }
            class Chain { var a = 0; var b = 0; var c = 0; fun p() = a; fun q() = a + b; fun r() = b; fun s() = c }
            class Getter { val x: Int = 0
                    get() = field
                val y = 0
                fun useX() = x + 1
                fun useY() = y }
            class Private(val a: Int, val b: Int) { private fun helper() = a + b; fun p() = helper(); fun q() = b; fun r() = 0 }
            class Backing { var x = 0
                    get() = field + y
                    set(v) { field = v }
                var y = 0
                var w = 0
                fun useW() = w }
            class Hidden(val a: Int) { private val c: Int get() = a; fun p() = c; fun q() = a }
            abstract class Abs { var a = 0; abstract fun x(); fun p() = a; fun q() = a }
            class Dead { var a = 0; var b = 0; var c = 0; fun p() = a; fun q() = a }
            class WithCompanion { val v = 1; fun a() = v + K; fun b() = K; fun c() = v; companion object { const val K = 2; fun make() = K } }
            class Single { var a = 0; fun read() = a }
            class NoFields { fun p() = 1; fun q() = 2 }
            interface Api { val a: Int; fun p() = a; fun q() = a }
            """;

    private static final String J = """
            package j;
            class Card { int a; int b; int f1() { return a; } void f2() { a = 2; } int g() { return b; } }
            class Chain { int a; int b; int c; int p() { return a; } int q() { return a + b; } int r() { return b; } int s() { return c; } }
            class Getter { final int x = 0; final int y = 0; int getX() { return x; } int useX() { return getX() + 1; } int useY() { return y; } }
            class Private { final int a; final int b; Private(int a, int b) { this.a = a; this.b = b; }
                private int helper() { return a + b; } int p() { return helper(); } int q() { return b; } int r() { return 0; } }
            class Backing { int x; int y; int w; int getX() { return x + y; } void setX(int v) { x = v; } int useW() { return w; } }
            class Hidden { final int a; Hidden(int a) { this.a = a; } private int getC() { return a; } int p() { return getC(); } int q() { return a; } }
            abstract class Abs { int a; abstract void x(); int p() { return a; } int q() { return a; } }
            class Dead { int a; int b; int c; int p() { return a; } int q() { return a; } }
            class WithCompanion { final int v = 1; static final int K = 2; int a() { return v + K; } int b() { return K; } int c() { return v; } static int make() { return K; } }
            class Single { int a; int read() { return a; } }
            class NoFields { int p() { return 1; } int q() { return 2; } }
            interface Api { int getA(); default int p() { return getA(); } default int q() { return getA(); } }
            """;

    private static Map<String, Double> of(Object... keysAndValues) {
        final Map<String, Double> map = new TreeMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], ((Number) keysAndValues[i + 1]).doubleValue());
        }
        return map;
    }

    private static Map<String, Double> withPrefix(Map<String, Double> values, String prefix) {
        final Map<String, Double> own = new TreeMap<>();
        for (final Map.Entry<String, Double> entry : values.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                own.put(entry.getKey().substring(prefix.length()), entry.getValue());
            }
        }
        return own;
    }

    private static void assertValues(Map<String, Double> expected, Map<String, Double> actual) {
        assertEquals(actual.toString(), expected.keySet(), actual.keySet());
        for (final Map.Entry<String, Double> entry : expected.entrySet()) {
            assertEquals(entry.getKey() + " in " + actual, entry.getValue(), actual.get(entry.getKey()), DELTA);
        }
    }

    private void assertTwins(Metric metric, Map<String, Double> java) {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("k/K.kt", K),
                myFixture.addFileToProject("j/Twins.java", J));
        final Map<String, Double> values = calculate(metric, files);
        final Map<String, Double> kotlin = new TreeMap<>(java);
        // the row of the companion object takes the value of its class
        kotlin.put("WithCompanion.Companion", java.get("WithCompanion"));
        assertValues(kotlin, withPrefix(values, "k."));
        assertValues(java, withPrefix(values, "j."));
    }

    public void testTightClassCohesion() {
        assertTwins(ClassMetrics.TIGHT_CLASS_COHESION, of("Card", 1.0 / 3, "Chain", 2.0 / 6, "Getter", 1.0 / 3,
                "Private", 1.0 / 3, "Backing", 1.0 / 3, "Hidden", 1, "Abs", 1, "Dead", 1, "WithCompanion", 4.0 / 6));
    }

    public void testLooseClassCohesion() {
        assertTwins(ClassMetrics.LOOSE_CLASS_COHESION, of("Card", 1.0 / 3, "Chain", 3.0 / 6, "Getter", 1.0 / 3,
                "Private", 1.0 / 3, "Backing", 1.0 / 3, "Hidden", 1, "Abs", 1, "Dead", 1, "WithCompanion", 1));
    }

    // (m - mean of the methods using each attribute) / (m - 1): Card (3 - 3/2) / 2; Chain (4 - 5/3) / 3; Getter
    // (3 - 3/2) / 2; Private (4 - 5/2) / 3; Backing (3 - 4/3) / 2; Hidden and Abs, all methods use all attributes;
    // Dead (2 - 2/3) / 1; WithCompanion (4 - 5/2) / 3
    public void testLackOfCohesionHendersonSellers() {
        assertTwins(ClassMetrics.LACK_OF_COHESION_HENDERSON_SELLERS, of("Card", 0.75, "Chain", 7.0 / 9,
                "Getter", 0.75, "Private", 0.5, "Backing", 5.0 / 6, "Hidden", 0, "Abs", 0, "Dead", 4.0 / 3,
                "WithCompanion", 0.5));
    }

    public void testTheSameValuesWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        testTightClassCohesion();
    }

    // TCC: `twice` uses `x` through the infix function, and `report` through a function named as its parameter
    public void testAnInfixCallAndACallNamedAsAParameterUseTheirFields() {
        final Map<String, Double> values = calculate(ClassMetrics.TIGHT_CLASS_COHESION,
                List.of(myFixture.addFileToProject("u/U.kt", """
                        package u
                        class Infix(val x: Int) { infix fun add(k: Int) = x + k; fun twice() = this add 2 }
                        class Named(val x: Int) { fun total() = x; fun report(total: Int) { if (total < 0) total() } }
                        """)));
        assertEquals(Map.of("u.Infix", 1.0, "u.Named", 1.0), values);
    }

    // The four metrics, and the rows of the class and of its companion object, read the same walk of the class
    public void testAClassIsWalkedOncePerFileInProgress() {
        final PsiFile file = myFixture.addFileToProject("k/K.kt", K);
        final PsiFile other = myFixture.addFileToProject("o/O.kt", "package o\nclass O(val x: Int) { fun f() = x }\n");
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final KtClassOrObject aClass = KotlinRows.classes((KtFile) file).getFirst();
        final KotlinCohesion cohesion = KotlinComputations.FileCohesion.of(file, context).ofClass(aClass);
        assertSame(cohesion, KotlinComputations.FileCohesion.of(file, context).ofClass(aClass));
        KotlinComputations.FileCohesion.of(other, context);
        assertNotSame(cohesion, KotlinComputations.FileCohesion.of(file, context).ofClass(aClass));
    }

    // LCOM links the accessors of a property through `field`; for TCC, using it calls none of them
    public void testTheBackingFieldLinksTheAccessorsForLcomOnly() {
        final List<PsiFile> file = List.of(myFixture.addFileToProject("u/U.kt", """
                package u
                class Computed(val y: Int) {
                    var x: Int
                        get() = y
                        set(v) { field = v }
                    fun useY() = y
                }
                """));
        assertEquals(Map.of("u.Computed", 1.0), calculate(ClassMetrics.LACK_OF_COHESION_OF_METHODS, file));
        assertValues(of("u.Computed", 1.0 / 3), calculate(ClassMetrics.TIGHT_CLASS_COHESION, file));
    }
}
