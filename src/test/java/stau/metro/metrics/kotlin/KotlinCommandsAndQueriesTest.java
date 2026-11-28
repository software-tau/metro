package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// `class.commands`, `class.queries`, `interface.commands` and `interface.queries` of the Kotlin rows, by the rules
/// of the design ("Reglas de cada métrica"). The Analysis API refuses the EDT, so each value is computed in a thread
/// of the pool ([KotlinFixtures#inBackground]).
public class KotlinCommandsAndQueriesTest extends MetricTestCase {

    private static final String CODE = """
            package p
            class C(val x: Int) {
                constructor() : this(0)
                fun cmdBlock() { }
                fun cmdUnit(): Unit { }
                fun cmdExpr() = println(x)
                fun qryTyped(): Int = x
                fun qryExpr() = x + 1
                fun never(): Nothing = throw IllegalStateException()
                val twice: Int get() = x * 2
                var w: Int = 0
                    set(v) { field = v }
                var plain = 1
            }
            abstract class Ab { abstract fun cmd(); abstract fun qry(): Int }
            interface I { fun cmd(); fun qry(): Int; fun withBody() = 1 }
            """;

    private PsiFile file;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        file = myFixture.addFileToProject("p/K.kt", CODE);
    }

    private Map<String, Double> values(Metric metric) {
        return KotlinFixtures.inBackground(() -> calculate(metric, List.of(file)));
    }

    private void assertValue(double expected, Metric metric, String key) {
        final Map<String, Double> values = values(metric);
        assertEquals(metric.getId() + " " + values, Double.valueOf(expected), values.get(key));
    }

    public void testTheCommandsAndQueriesOfAClass() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertValue(4, ClassMetrics.NUM_COMMANDS, "p.C");
        assertValue(4, ClassMetrics.NUM_QUERIES, "p.C");
    }

    public void testTheAbstractFunctionsOfAClass() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertValue(1, ClassMetrics.NUM_COMMANDS, "p.Ab");
        assertValue(1, ClassMetrics.NUM_QUERIES, "p.Ab");
    }

    public void testTheCommandsAndQueriesOfAnInterface() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertValue(1, InterfaceMetrics.NUM_COMMANDS, "p.I");
        assertValue(2, InterfaceMetrics.NUM_QUERIES, "p.I");
    }

    public void testAnInterfaceHasNoClassValueAndAClassNoInterfaceValue() {
        assertNull(values(ClassMetrics.NUM_COMMANDS).get("p.I"));
        assertNull(values(InterfaceMetrics.NUM_QUERIES).get("p.C"));
    }

    // without the standard library `println` is not resolved: the type of `cmdExpr` cannot be inferred, so it is a
    // query, and nothing throws
    public void testWithoutTheStandardLibraryAnInferredTypeIsAQuery() {
        assertValue(3, ClassMetrics.NUM_COMMANDS, "p.C");
        assertValue(5, ClassMetrics.NUM_QUERIES, "p.C");
    }

    // a written type Unit makes a command whatever the body, as `void` does for Java
    public void testAWrittenTypeUnitIsACommandWithAnExpressionBody() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        file = myFixture.addFileToProject("p/D.kt", """
                package p
                class D { fun u(): Unit = println(1); fun w(): Unit = Unit; fun b(): Unit { } }
                interface DI { fun u(): Unit = println(1); fun w(): kotlin.Unit = Unit }
                """);
        assertValue(3, ClassMetrics.NUM_COMMANDS, "p.D");
        assertValue(0, ClassMetrics.NUM_QUERIES, "p.D");
        assertValue(2, InterfaceMetrics.NUM_COMMANDS, "p.DI");
        assertValue(0, InterfaceMetrics.NUM_QUERIES, "p.DI");
    }

    // the Analysis API refuses the EDT: there it throws, so that the run drops the metric instead of a wrong value
    public void testOnTheEdtTheQuestionThrows() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final KtNamedFunction cmdExpr = PsiTreeUtil.findChildrenOfType(file, KtNamedFunction.class).stream()
                .filter(function -> "cmdExpr".equals(function.getName())).findFirst().orElseThrow();
        assertTrue(KotlinFixtures.inBackground(() -> KotlinTypes.returnsUnit(cmdExpr)));
        assertThrows(IllegalStateException.class, () -> KotlinTypes.returnsUnit(cmdExpr));
    }
}
