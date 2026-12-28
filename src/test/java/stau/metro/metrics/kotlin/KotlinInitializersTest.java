package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// The code of a Kotlin class outside its functions: the `<init>` row of its initialization (primary constructor,
/// `init` blocks, property initializers and delegates) and the rows of the members of the object expressions and
/// local classes written there, as Java gives a row to the methods of an anonymous class in a field initializer.
public class KotlinInitializersTest extends MetricTestCase {

    // The example of the card: before, no method row and class.wmc 0, while the package counted one method
    static final String SCREEN = """
            package p
            import q.Item
            import q.Watcher
            class Screen(val items: List<Item>) {
                private val watcher = object : Watcher {
                    override fun changed(s: String?) {
                        if (s.isNullOrEmpty()) hide() else if (s.length > 3) search(s) else show()
                    }
                }
                val visible by lazy { items.filter { it.ok && !it.hidden } }
                init { for (i in items) if (i.stale) refresh(i) }
            }
            """;

    private int files;

    private PsiFile screen() {
        myFixture.addFileToProject("q/Types.kt", """
                package q
                class Item(val ok: Boolean, val hidden: Boolean, val stale: Boolean)
                interface Watcher { fun changed(s: String?) }
                """);
        return myFixture.addFileToProject("p/Screen.kt", SCREEN);
    }

    // the code goes in a file K.kt of package p, in a directory of its own for each call
    private Map<String, Double> calculate(Metric metric, String code) {
        final PsiFile file = myFixture.addFileToProject("d" + (++files) + "/p/K.kt", "package p\n" + code + "\n");
        return calculate(metric, List.of(file));
    }

    private Map<String, Double> complexity(String code) {
        return calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, code);
    }

    public void testTheInitializationAndTheObjectOfTheExampleHaveRows() {
        assertEquals(Map.of("p.Screen.<init>(List<Item>)", 4.0, "p.Screen$1.changed(String?)", 3.0),
                calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, List.of(screen())));
    }

    public void testTheClassAndTheAggregatesOfTheExampleAgree() {
        final List<PsiFile> file = List.of(screen());
        // the branches: 3 of `<init>` (for, if) and 3 of changed (if, else if)
        assertEquals(Map.of("p.Screen", 6.0), calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, file));
        assertEquals(Map.of("p.Screen", 3.0), calculate(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY, file));
        assertEquals(3.0, calculate(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY, file).get("p.Screen"), 1e-9);
        assertEquals(Map.of("p.Screen", 1.0), calculate(ClassMetrics.NUM_CONSTRUCTORS, file));
        final double rows = calculate(MethodMetrics.CYCLOMATIC_COMPLEXITY, file).values().stream()
                .mapToDouble(Double::doubleValue).sum();
        assertEquals(7.0, rows);
        assertEquals(Map.of("p", rows), calculate(PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, file));
        assertEquals(rows, calculate(ModuleMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, file).get(getModule().getName()));
        assertEquals(rows, calculate(ProjectMetrics.TOTAL_CYCLOMATIC_COMPLEXITY, file).get("project"));
        assertEquals(3.5, calculate(PackageMetrics.AVERAGE_CYCLOMATIC_COMPLEXITY, file).get("p"), 1e-9);
        assertEquals(Map.of("p", 2.0), calculate(PackageMetrics.NUM_METHODS, file));
        assertEquals(2.0, calculate(ModuleMetrics.NUM_METHODS, file).get(getModule().getName()));
        assertEquals(2.0, calculate(ProjectMetrics.NUM_METHODS, file).get("project"));
    }

    public void testComplexityInAnInitBlock() {
        assertEquals(Map.of("p.A.<init>()", 2.0), complexity("class A { init { if (x) a() else b() } }"));
    }

    public void testComplexityInAPropertyInitializer() {
        assertEquals(Map.of("p.A.<init>()", 2.0), complexity("class A { val y = if (c) 1 else 2 }"));
    }

    public void testComplexityInALazyDelegate() {
        assertEquals(Map.of("p.A.<init>()", 3.0), complexity("class A { val z by lazy { if (c) 1 else d ?: 2 } }"));
    }

    public void testComplexityInAnObjectOfAnInitializer() {
        final String code = "class A { val r = object : Runnable { override fun run() { if (c) go() } } }";
        assertEquals(Map.of("p.A.<init>()", 1.0, "p.A$1.run()", 2.0), complexity(code));
        assertEquals(Map.of("p.A", 3.0), calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, code));
    }

    public void testComplexityInTheHeader() {
        assertEquals(Map.of("p.A.<init>(Int)", 1.0, "p.B.<init>(Int)", 3.0), complexity("""
                open class A(v: Int)
                class B(val x: Int = if (c) 1 else 2) : A(if (d) 3 else 4)
                """));
    }

    public void testEveryPieceOfTheInitializationAddsUp() {
        assertEquals(Map.of("p.A.<init>(Boolean)", 5.0, "p.A.f()", 1.0), complexity("""
                class A(b: Boolean = x ?: y) {
                    val one = if (b) 1 else 2
                    init { while (more()) next() }
                    fun f() {}
                    val two by lazy { if (b) 3 else 4 }
                    const val NOT = 1
                }
                """));
    }

    public void testAWrittenPrimaryConstructorIsAMethod() {
        assertEquals(Map.of("p.P.<init>(Int, String)", 1.0), complexity("class P(val x: Int, s: String)"));
        assertEquals(Map.of("p.P.<init>(Int)", 1.0), complexity("class P private constructor(val x: Int)"));
        assertEquals(Map.of("p", 1.0), calculate(PackageMetrics.NUM_METHODS, "class P(val x: Int)"));
        assertEquals(Map.of("p.P", 1.0), calculate(ClassMetrics.NUM_CONSTRUCTORS, "class P(val x: Int)"));
        assertEquals(Map.of("p.P.<init>(Int)", 1.0), calculate(MethodMetrics.NUM_PARAMETERS, "class P(val x: Int)"));
    }

    public void testWithoutInitializationThereIsNoRow() {
        assertEquals(Map.of("p.E.f()", 1.0, "p.E.g.get()", 1.0, "p.Sub.a.get()", 1.0), complexity("""
                class E { fun f() {}; lateinit var s: String; val g: Int get() = 1 }
                interface I { val x: Int; fun i() }
                abstract class Abs { abstract val a: Int }
                object K { const val X = 1 }
                class Sub : Abs() { override val a: Int get() = 2 }
                annotation class Ann(val v: Int)
                enum class En { A, B }
                """));
    }

    public void testObjectsAndCompanionsHaveTheirInitialization() {
        assertEquals(Map.of("p.O.<init>()", 2.0, "p.C.Companion.<init>()", 2.0), complexity("""
                object O { init { if (ready()) start() } }
                class C { companion object { val log = if (debug()) 1 else 2 } }
                """));
    }

    public void testTheMembersOfObjectsOutsideFunctionsHaveRowsAndTheOnesInFunctionsDoNot() {
        assertEquals(Map.of("p.KKt$1.run()", 1.0, "p.En.<init>(Runnable)", 1.0, "p.En.A$1.run()", 1.0,
                "p.C.<init>()", 1.0, "p.C$1L.f()", 2.0, "p.C$2.g()", 1.0, "p.C.m()", 1.0), complexity("""
                val handler = object : Runnable { override fun run() {} }
                enum class En(val r: Runnable) { A(object : Runnable { override fun run() {} }) }
                class C {
                    init { class L { fun f() { if (x) y() } } }
                    val o = object { fun g() {} }
                    fun m() { val inside = object { fun h() {} } }
                }
                """));
    }

    public void testNestedObjectsOfAnInitializerAreNumberedInOneSequence() {
        assertEquals(Map.of("p.C.<init>()", 1.0, "p.C$1.x.get()", 1.0, "p.C$2.f()", 1.0, "p.C$3.g()", 1.0),
                complexity("""
                class C {
                    val a = object {
                        val x: Int get() = 1
                        val b = object { fun f() {} }
                    }
                    val c = object { fun g() {} }
                }
                """));
    }

    // `field = ...` gives the property its value, as the initializer of a private property for it does
    public void testAnExplicitBackingFieldIsInitializationCode() {
        final String code = """
                open class State
                class Mutable(val v: Int) : State()
                fun load() = 1
                class A {
                    val city: State
                        field = Mutable(if (ready()) load() else 2)
                }
                class B {
                    private val _city = Mutable(if (ready()) load() else 2)
                    val city: State get() = _city
                }
                """;
        assertEquals(2.0, complexity(code).get("p.A.<init>()"));
        for (final Metric metric : List.of(MethodMetrics.LINES_OF_CODE, MethodMetrics.CYCLOMATIC_COMPLEXITY,
                MethodMetrics.COGNITIVE_COMPLEXITY, MethodMetrics.NUM_METHOD_CALLS, MethodMetrics.HALSTEAD_LENGTH,
                MethodMetrics.NUM_EXPRESSIONS, MethodMetrics.NUM_ACCESSED_VARIABLES)) {
            final Map<String, Double> values = calculate(metric, code);
            assertNotNull(metric.getId(), values.get("p.B.<init>()"));
            assertEquals(metric.getId(), values.get("p.B.<init>()"), values.get("p.A.<init>()"));
        }
        // B has its getter too
        final Map<String, Double> weights = calculate(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, code);
        assertEquals(2.0, weights.get("p.A"));
        assertEquals(3.0, weights.get("p.B"));
    }

    public void testTheMembersOfAnObjectOfAnExplicitBackingFieldHaveRows() {
        final String object = "field = object : Runnable { override fun run() { if (c) go() } }";
        assertEquals(Map.of("p.A.<init>()", 1.0, "p.A$1.run()", 2.0),
                complexity("class A {\n    val r: Any\n        " + object + "\n}"));
        assertEquals(Map.of("p.KKt$1.run()", 2.0), complexity("val r: Any\n    " + object));
    }

    public void testTheLinesOfTheInitializationAreThoseOfItsPieces() {
        final String code = """
                class S(val a: Int) {
                    fun f() = 1
                    // between declarations
                    val b = a + 1

                    init {
                        // inside
                        println(b)
                    }
                }
                """;
        // the header, the initializer of b and the four lines of the init block
        assertEquals(6.0, calculate(MethodMetrics.LINES_OF_CODE, code).get("p.S.<init>(Int)"));
        assertEquals(5.0, calculate(MethodMetrics.SOURCE_LINES_OF_CODE, code).get("p.S.<init>(Int)"));
        assertEquals(1.0, calculate(MethodMetrics.COMMENT_LINES_OF_CODE, code).get("p.S.<init>(Int)"));
        // the header, `object : Watcher {` and its brace, the delegate and the init block, without changed
        assertEquals(5.0, calculate(MethodMetrics.LINES_OF_CODE, List.of(screen()))
                .get("p.Screen.<init>(List<Item>)"));
    }

    public void testTheStatementsOfTheInitializationAreThoseOfItsBlocks() {
        final String code = "class S(val a: Int) { val b = a + 1; init { println(b); println(a) }; val c by lazy { 1 } }";
        assertEquals(Map.of("p.S.<init>(Int)", 3.0), calculate(MethodMetrics.NUM_STATEMENTS, code));
        assertEquals(Map.of("p.S", 3.0), calculate(ClassMetrics.NUM_STATEMENTS, code));
    }

    public void testTheCognitiveComplexityAndTheNestingOfTheInitialization() {
        final String code = "class S { init { if (a) { for (i in l) { } } }; val b by lazy { if (c) 1 else 2 } }";
        // init: if +1, for +2; lazy: if +2 (in a lambda), else +1
        assertEquals(Map.of("p.S.<init>()", 6.0), calculate(MethodMetrics.COGNITIVE_COMPLEXITY, code));
        assertEquals(Map.of("p.S.<init>()", 2.0), calculate(MethodMetrics.NESTING_DEPTH, code));
    }

    public void testTheConstructorThatJavaSeesIsCalled() {
        final PsiFile file = myFixture.addFileToProject("p/T.kt", """
                package p
                class P(val x: Int)
                class Q { init { println() } }
                fun make() = P(1).x + Q().hashCode()
                """);
        final Map<String, Double> values =
                KotlinFixtures.inBackground(() -> calculate(MethodMetrics.NUM_TIMES_CALLED, List.of(file)));
        assertEquals(values.toString(), 1.0, values.get("p.P.<init>(Int)"));
        assertEquals(values.toString(), 1.0, values.get("p.Q.<init>()"));
    }

    public void testTheResponseCountsTheInitializationOnce() {
        // <init> and g, which the init block calls
        assertEquals(Map.of("p.R", 2.0), calculate(ClassMetrics.RESPONSE_FOR_CLASS,
                "class R { init { g() }; fun g() {} }"));
        // <init>, which is the primary constructor that f calls, and f
        assertEquals(Map.of("p.R", 2.0), calculate(ClassMetrics.RESPONSE_FOR_CLASS,
                "class R(val x: Int) { fun f() = R(1) }"));
    }

    // The Analysis API, which infers the type of f, refuses the EDT
    public void testTheInitializationIsNeitherACommandNorAQuery() {
        final List<PsiFile> file = List.of(myFixture.addFileToProject("p/R.kt",
                "package p\nclass R(val x: Int) { val y = x; fun f() = 1 }\n"));
        assertEquals(Map.of("p.R", 0.0),
                KotlinFixtures.inBackground(() -> calculate(ClassMetrics.NUM_COMMANDS, file)));
        assertEquals(Map.of("p.R", 1.0),
                KotlinFixtures.inBackground(() -> calculate(ClassMetrics.NUM_QUERIES, file)));
    }
}
