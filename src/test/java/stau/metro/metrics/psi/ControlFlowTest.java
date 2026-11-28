package stau.metro.metrics.psi;

import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLocalVariable;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiStatement;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/// Pins today's answers of [ControlFlow#mayCompleteNormally] and [ConstantExpressions#isEvaluatedAtCompileTime].
public class ControlFlowTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_21;
    }

    private boolean completes(String body) {
        final PsiJavaFile file = (PsiJavaFile) myFixture.configureByText("T.java",
                "class T { int f; void m(int x, Object o, Object lock) { " + body + " } }");
        final PsiMethod method = file.getClasses()[0].getMethods()[0];
        final PsiStatement[] statements = method.getBody().getStatements();
        return ControlFlow.mayCompleteNormally(statements[statements.length - 1]);
    }

    public void testNull() {
        assertTrue(ControlFlow.mayCompleteNormally(null));
    }

    public void testJumps() {
        assertFalse(completes("return;"));
        assertFalse(completes("throw new RuntimeException();"));
    }

    public void testBreakAndContinueInsideLoopBodies() {
        assertTrue(completes("while (x > 0) { x--; break; }"));
        assertTrue(completes("while (x > 0) { x--; continue; }"));
    }

    public void testBareBreakContinueYield() {
        assertFalse(lastOf("while (true) { break; }", "break;"));
        assertFalse(lastOf("while (true) { continue; }", "continue;"));
        assertFalse(lastOf("int y = switch (x) { default -> { yield 1; } };", "yield 1;"));
    }

    public void testSimpleStatements() {
        assertTrue(completes("x++;"));
        assertTrue(completes(";"));
        assertTrue(completes("assert x > 0;"));
        assertTrue(completes("int y = 1;"));
        assertTrue(completes("for (int i = 0, j = 0; i < 1; i++, j++) { }"));
    }

    public void testLoops() {
        assertTrue(completes("for (int i = 0; i < x; i++) { }"));
        assertFalse(completes("for (;;) { }"));
        assertFalse(completes("for (int i = 0; true; i++) { }"));
        assertTrue(completes("for (;;) { break; }"));
        assertTrue(completes("for (Object e : new Object[0]) { }"));
        assertFalse(completes("while (true) { }"));
        assertTrue(completes("while (true) { break; }"));
        assertTrue(completes("while (x > 0) { }"));
        assertTrue(completes("do { x--; } while (x > 0);"));
        assertFalse(completes("do { return; } while (x > 0);"));
        assertFalse(completes("do { x--; } while (true);"));
        assertTrue(completes("do { x--; break; } while (true);"));
    }

    // A do-while whose body cannot complete normally completes only through a continue of that very loop.
    public void testDoWhileIgnoresContinuesOfOtherLoops() {
        final String outer = "do { if (x > 1) continue outer; return; } while (x > 0);";
        assertFalse(lastOf("outer: for (;;) { " + outer + " }", outer));
        final String nested = "do { for (;;) { if (x > 1) continue; break; } return; } while (x > 0);";
        assertFalse(lastOf(nested, nested));
        final String lambda = "do { Runnable r = () -> { for (;;) { continue; } }; return; } while (x > 0);";
        assertFalse(lastOf(lambda, lambda));
        final String anonymous = "do { new Object() { void f() { for (;;) { continue; } } }; return; } while (x > 0);";
        assertFalse(lastOf(anonymous, anonymous));
    }

    public void testSynchronizedAndBlocks() {
        assertTrue(completes("synchronized (lock) { x++; }"));
        assertFalse(completes("synchronized (lock) { return; }"));
        assertTrue(completes("{ x++; }"));
        assertFalse(completes("{ x++; return; }"));
    }

    public void testLabeled() {
        assertTrue(completes("a: { x++; break a; }"));
        assertFalse(completes("a: { x++; return; }"));
        assertTrue(completes("a: x++;"));
    }

    public void testIf() {
        assertTrue(completes("if (x > 0) return;"));
        assertFalse(completes("if (x > 0) return; else throw new RuntimeException();"));
        assertTrue(completes("if (x > 0) return; else x++;"));
        assertTrue(completes("if (x > 0) x++; else return;"));
    }

    public void testTry() {
        assertFalse(completes("try { x++; } finally { return; }"));
        assertTrue(completes("try { x++; } finally { x--; }"));
        assertFalse(completes("try { return; } finally { x--; }"));
        assertTrue(completes("try { return; } catch (RuntimeException e) { x++; }"));
        assertFalse(completes("try { return; } catch (RuntimeException e) { throw e; }"));
    }

    public void testClassicSwitch() {
        assertTrue(completes("switch (x) { case 1: return; }"));
        assertFalse(completes("switch (x) { case 1: return; default: return; }"));
        assertTrue(completes("switch (x) { case 1: return; default: x++; }"));
        assertTrue(completes("switch (x) { case 1: break; default: return; }"));
        assertTrue(completes("switch (x) { }"));
    }

    public void testArrowSwitch() {
        assertFalse(completes("switch (x) { case 1 -> { return; } default -> throw new RuntimeException(); }"));
        assertTrue(completes("switch (x) { case 1 -> { return; } default -> x++; }"));
        assertTrue(completes("switch (x) { case 1 -> { return; } }"));
    }

    public void testSwitchWithPattern() {
        assertFalse(completes("switch (o) { case String s -> { return; } case Object p -> { return; } }"));
        assertTrue(completes("switch (o) { case String s -> { return; } case Object p -> x++; }"));
        assertFalse(completes("switch (o) { case String s: return; case Object p: return; }"));
        assertFalse(completes("switch (o) { case null, default -> { return; } }"));
    }

    public void testCompileTimeConstants() {
        final PsiJavaFile file = (PsiJavaFile) myFixture.configureByText("C.java", """
                class C {
                    static final int K = 4;
                    static int V = 4;
                    int g(int p) {
                        final int local = 3;
                        int plain = 3;
                        int a = K;
                        int b = V;
                        int c = local + 1;
                        int d = plain + 1;
                        int e = (true ? (int) K : 2);
                        int f = (p > 0 ? 1 : 2);
                        int h = -K;
                        int i = this.hashCode();
                        int j = (true ? (int) V : 2);
                        return 1;
                    }
                }
                """);
        final var vars = PsiTreeUtil.findChildrenOfType(file, PsiLocalVariable.class)
                .stream().filter(v -> !Set.of("local", "plain").contains(v.getName())).toList();
        final Map<String, Boolean> actual = new LinkedHashMap<>();
        for (var v : vars) {
            actual.put(v.getName(), ConstantExpressions.isEvaluatedAtCompileTime(v.getInitializer()));
        }
        assertEquals(Map.of("a", true, "b", false, "c", true, "d", false, "e", true, "f", false, "h", true, "i", false,
                "j", false), actual);
    }

    private boolean lastOf(String body, String statementText) {
        final PsiJavaFile file = (PsiJavaFile) myFixture.configureByText("T.java",
                "class T { void m(int x) { " + body + " } }");
        for (PsiStatement s : PsiTreeUtil.findChildrenOfType(file, PsiStatement.class)) {
            if (s.getText().equals(statementText)) {
                return ControlFlow.mayCompleteNormally(s);
            }
        }
        throw new AssertionError("no statement " + statementText);
    }
}
