package stau.metro.metrics.kotlin;

import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// `method.expressions` of the Kotlin rows, by the table "Expresiones" of the design. The row measured is `m`.
public class KotlinExpressionsTest extends MetricTestCase {

    private int files;

    // the code goes in a file K.kt of package p, in a directory of its own for each call
    private Map<String, Double> expressions(String code) {
        final PsiFile file = myFixture.addFileToProject("d" + (++files) + "/p/K.kt", "package p\n" + code + "\n");
        return calculate(MethodMetrics.NUM_EXPRESSIONS, List.of(file));
    }

    // the value of the row of `m`
    private Double of(String code) {
        final Map<String, Double> values = expressions(code);
        final List<Double> rows = values.entrySet().stream().filter(e -> e.getKey().matches(".*\\.m\\(.*"))
                .map(Map.Entry::getValue).toList();
        assertEquals(values.toString(), 1, rows.size());
        return rows.getFirst();
    }

    private void assertExpressions(double expected, String code) {
        assertEquals(code, Double.valueOf(expected), of(code));
    }

    // The declaration that the name of each `use(x)` of the function is, by its text, or `none`
    private static List<String> declarationsOfUses(PsiFile file) {
        return PsiTreeUtil.findChildrenOfType(file, KtCallExpression.class).stream()
                .filter(call -> call.getText().startsWith("use("))
                .map(call -> KotlinExpressions.Constants.localDeclarationOf(
                        (KtNameReferenceExpression) call.getValueArguments().getFirst().getArgumentExpression()))
                .map(declaration -> declaration == null ? "none" : declaration.getText()).toList();
    }

    public void testALocalIsTheOneDeclaredBeforeTheNameInItsBlock() {
        assertEquals(List.of("none", "a", "val a = 1", "val a = 1", "val a = 1", "val b = 5", "b: Int"),
                declarationsOfUses(myFixture.addFileToProject("p/L.kt", """
                        package p
                        fun m(b: Int) {
                            use(a)
                            val (a, c) = duo()
                            use(a)
                            val a = 1
                            use(a)
                            val a = 2
                            use(a)
                            run { use(a); val b = 5; val a = 3; use(b) }
                            use(b)
                        }
                        """)));
    }

    // The locals of a block are not those that it had before a change
    public void testTheLocalsOfABlockFollowItsChanges() {
        final PsiFile file = myFixture.addFileToProject("p/L.kt", "package p\nfun m() {\n    use(a)\n    use(c)\n}\n");
        assertEquals(List.of("none", "none"), declarationsOfUses(file));
        final PsiDocumentManager documents = PsiDocumentManager.getInstance(getProject());
        final Document document = documents.getDocument(file);
        WriteCommandAction.runWriteCommandAction(getProject(), () -> {
            document.insertString(document.getText().indexOf("    use(a)"), "    val a = 1\n");
            documents.commitDocument(document);
        });
        assertEquals(List.of("val a = 1", "none"), declarationsOfUses(file));
        WriteCommandAction.runWriteCommandAction(getProject(), () -> {
            final int start = document.getText().indexOf("val a");
            document.replaceString(start, start + "val a".length(), "val c");
            documents.commitDocument(document);
        });
        assertEquals(List.of("none", "val c = 1"), declarationsOfUses(file));
    }

    public void testAFunctionWithoutExpressions() {
        assertExpressions(0, "fun m(x: Int) { }");
    }

    public void testACallWithAReceiverIsOneExpression() {
        assertExpressions(3, "class A0 { fun b(x: Int) = x }\nfun m(a: A0, c: Int) = a.b(c)");
    }

    public void testAChainOfTheSameOperatorIsOne() {
        assertExpressions(4, "fun m(a: Int, b: Int, c: Int) = a + b + c");
    }

    public void testAChainOfTwoOperatorsIsTwo() {
        assertExpressions(5, "fun m(a: Int, b: Int, c: Int) = a + b - c");
    }

    public void testAConstantIsOneExpression() {
        assertExpressions(1, "fun m() = 1 + 2");
        assertExpressions(1, "fun m() = \"a\" + \"b\"");
    }

    public void testATemplateIsOneAndItsInterpolationsCount() {
        assertExpressions(2, "fun m(b: Int) = \"a $b\"");
    }

    public void testAnIfUsedAsAValueCounts() {
        assertExpressions(4, "fun m(a: Boolean) = if (a) 1 else 2");
    }

    public void testAnIfUsedAsAStatementDoesNotCount() {
        assertExpressions(2, "fun n() {}\nfun m(a: Boolean) { if (a) n() }");
    }

    public void testAnAssignmentIsABinaryExpression() {
        assertExpressions(4, "fun m(x: Int) { var y = x; y = 1 }");
    }

    public void testCastsAndChecksAreExpressions() {
        assertExpressions(2, "fun m(o: Any) = o as String");
        assertExpressions(2, "fun m(o: Any) = o is String");
    }

    public void testAnIndexedAccessIsOneExpression() {
        assertExpressions(3, "fun m(a: IntArray, i: Int) = a[i]");
    }

    public void testAPostfixIsOneExpression() {
        assertExpressions(4, "fun m(i: Int): Int { var j = i; j++; return j }");
    }

    public void testALambdaIsOneAndItsBodyCounts() {
        assertExpressions(4, "fun m() = { x: Int -> x + 1 }");
    }

    public void testElvisAndNotNullAssertion() {
        assertExpressions(3, "fun m(a: Int?) = a ?: 0");
        assertExpressions(3, "fun m(a: String?) = a!!.length");
    }

    public void testAnEnumEntryIsOneExpression() {
        assertExpressions(1, "enum class Color { RED }\nfun m() = Color.RED");
    }

    public void testAClassAsAQualifierDoesNotCount() {
        assertExpressions(3, "fun m(a: Int, b: Int) = Math.max(a, b)");
    }

    public void testAQualifiedNameOfAClassDoesNotCount() {
        assertExpressions(1, "fun m(): Any = java.util.Collections.emptyList<Int>()");
    }

    public void testTheCaseOfTheJavaTest() {
        assertExpressions(6, "object A { var x = 0; fun twice(v: Int) = v }\n"
                + "fun m(a: Int) = A.twice(a) + A.x + A.twice(a)");
    }

    public void testAConstValIsAConstant() {
        assertExpressions(1, "const val MAX = 3\nfun m() = MAX + 1");
    }

    public void testAConstValThroughATypeAliasIsAConstant() {
        // as A.MAX + 1: the alias names the class, not a value
        assertExpressions(1, "class A { companion object { const val MAX = 3 } }\n"
                + "typealias T = A\nfun m() = T.MAX + 1");
    }

    public void testTheDefaultValueOfAParameterCounts() {
        assertExpressions(1, "fun m(k: Int = 1 + 2) {}");
    }

    public void testAWhenUsedAsAValue() {
        assertExpressions(5, "fun m(x: Int) = when (x) { 1 -> \"a\"; else -> \"b\" }");
    }

    public void testTheArgumentsOfAnAnnotationDoNotCount() {
        assertExpressions(0, "@Suppress(\"x\") fun m() {}");
    }

    public void testAnAbstractFunctionHasNoValue() {
        assertTrue(expressions("interface I { fun m() }").isEmpty());
    }

    public void testAHugeExpressionDoesNotOverflowTheStack() {
        assertExpressions(2001, "fun m(a: Int) = a" + " + a".repeat(1999));
    }
}
