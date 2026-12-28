package stau.metro.metrics.psi;

import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLocalVariable;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ConstantExpressionsTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_21;
    }

    public void testOnlyAFinalVariableOfPrimitiveTypeOrStringIsAConstant() {
        final PsiJavaFile file = (PsiJavaFile) myFixture.configureByText("C.java", """
                class C {
                    void m() {
                        final Object o = "x";
                        final String s = "x";
                        final int n = 1;
                        Object refO = o;
                        Object refS = s;
                        int refN = n;
                    }
                }
                """);
        final Map<String, Boolean> actual = new LinkedHashMap<>();
        for (PsiLocalVariable variable : PsiTreeUtil.findChildrenOfType(file, PsiLocalVariable.class)) {
            if (variable.getName().startsWith("ref")) {
                actual.put(variable.getName(), ConstantExpressions.isEvaluatedAtCompileTime(variable.getInitializer()));
            }
        }
        // JLS 15.29: a constant variable is a final variable of primitive type or String
        assertEquals(Map.of("refO", false, "refS", true, "refN", true), actual);
    }

    public void testACastIsAConstantOnlyToAPrimitiveTypeOrString() {
        // JLS 15.29
        assertEquals(Map.of("refByte", true, "refString", true, "refObject", false, "refBox", false),
                answersOf("""
                        class C {
                            byte refByte = (byte) 1;
                            String refString = (String) "a";
                            Object refObject = (Object) "a";
                            Integer refBox = (Integer) 1;
                        }
                        """, new ConstantExpressions()));
    }

    public void testNullIsNotAConstant() {
        // JLS 15.29
        assertEquals(Map.of("refNull", false, "refCast", false, "refSum", false, "refFinal", false),
                answersOf("""
                        class C {
                            static final String NONE = null;
                            String refNull = null;
                            String refCast = (String) null;
                            String refSum = "a" + null;
                            String refFinal = NONE;
                        }
                        """, new ConstantExpressions()));
    }

    // Each constant is followed once, without recursion: the chain is long enough to overflow the stack of a thread
    // that recursed
    public void testAChainOfThousandsOfConstantsIsAConstant() {
        final int links = 5_000;
        final StringBuilder source = new StringBuilder("class C {\n    static final int K0 = 1;\n");
        for (int i = 1; i <= links; i++) {
            source.append("    static final int K").append(i).append(" = K").append(i - 1).append(" + 1;\n");
        }
        source.append("    int refLast = K").append(links).append(";\n}\n");
        assertEquals(Map.of("refLast", true), answersOf(source.toString(), new ConstantExpressions()));
    }

    // Following each use again would take 2 to the power of 60 steps
    public void testConstantsThatUseTheOneBeforeTwiceAreFollowedOnce() {
        final StringBuilder source = new StringBuilder("""
                class C {
                    static int variable = 1;
                    static final int A0 = 1;
                    static final int B0 = variable;
                """);
        for (int i = 1; i <= 60; i++) {
            source.append("    static final int A%d = A%d + A%d;\n".formatted(i, i - 1, i - 1));
            source.append("    static final int B%d = A%d + B%d;\n".formatted(i, i, i - 1));
        }
        source.append("    int refA = A60;\n    int refB = B60;\n}\n");
        assertEquals(Map.of("refA", true, "refB", false), answersOf(source.toString(), new ConstantExpressions()));
    }

    // Whichever is asked first, and with the answers of the others remembered
    public void testConstantsInACycleOrDefinedFromOneAreNotConstants() {
        final String cycle = """
                class C {
                    static final int ONE = 1;
                    static final int A = ONE + B;
                    static final int B = ONE + A;
                    static final int FROM = A + 1;
                    static final int SELF = C.SELF + 1;
                %s
                }
                """;
        final Map<String, Boolean> expected =
                Map.of("refOne", true, "refA", false, "refB", false, "refFrom", false, "refSelf", false);
        final String refs = "    int refOne = ONE;\n    int refA = A;\n    int refB = B;\n    int refFrom = FROM;\n"
                + "    int refSelf = SELF;";
        assertEquals(expected, answersOf(cycle.formatted(refs), new ConstantExpressions()));
        final List<String> reversed = new ArrayList<>(refs.lines().toList());
        Collections.reverse(reversed);
        assertEquals(expected, answersOf(cycle.formatted(String.join("\n", reversed)), new ConstantExpressions()));
    }

    public void testChecksForCancellation() {
        final PsiJavaFile file = (PsiJavaFile) myFixture.configureByText("C.java", "class C { int x = 1; }");
        final PsiExpression one = file.getClasses()[0].getFields()[0].getInitializer();
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        indicator.cancel();
        try {
            ProgressManager.getInstance().executeProcessUnderProgress(
                    () -> ConstantExpressions.isEvaluatedAtCompileTime(one), indicator);
            fail("not cancelled");
        } catch (ProcessCanceledException expected) {
            // the search stops
        }
    }

    // the answers about the initializers of the fields named ref..., in order, given by the same instance
    private Map<String, Boolean> answersOf(String source, ConstantExpressions constants) {
        final PsiJavaFile file = (PsiJavaFile) myFixture.configureByText("C.java", source);
        final Map<String, Boolean> answers = new LinkedHashMap<>();
        for (PsiField field : file.getClasses()[0].getFields()) {
            if (field.getName().startsWith("ref")) {
                answers.put(field.getName(), constants.isConstant(field.getInitializer()));
            }
        }
        return answers;
    }
}
