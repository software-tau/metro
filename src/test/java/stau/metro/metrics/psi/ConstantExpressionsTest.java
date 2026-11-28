package stau.metro.metrics.psi;

import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLocalVariable;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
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
}
