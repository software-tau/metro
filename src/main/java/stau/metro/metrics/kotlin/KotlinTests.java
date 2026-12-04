package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;
import stau.metro.metrics.psi.JUnitElements;

/// The JUnit elements of Kotlin code, told by what Java sees of it: the definition is that of [JUnitElements], applied
/// to the method and the class that Java sees ([KotlinGraph]). Only the tree is read, and the annotations are those of
/// the light classes; the call of an assertion is told by its name, as in Java.
final class KotlinTests {

    private KotlinTests() {
    }

    /// Whether the method row is a test method: `JUnitElements.isTestMethod` of the method that Java sees
    /// ([KotlinGraph#methodOf]); `false` for a row without one and for an `<init>` row, a constructor.
    static boolean isTestMethod(@NotNull KtDeclaration method) {
        if (KotlinRows.isInitRow(method)) {
            return false;
        }
        final PsiMethod java = KotlinGraph.methodOf(method);
        return java != null && JUnitElements.isTestMethod(java);
    }

    /// Whether the class is a test case: `JUnitElements.isTestCase` of its node ([KotlinGraph#nodes]); `false` for a
    /// class without one (a local class, an object expression).
    static boolean isTestCase(@NotNull KtClassOrObject aClass) {
        final PsiClass node = KotlinGraph.nodes(aClass.getContainingKtFile()).get(aClass);
        return node != null && JUnitElements.isTestCase(node);
    }

    /// The assertion calls of the code of a method row ([KotlinCode]): the `KtCallExpression`s whose callee is a
    /// simple name that starts with `assert` or is `fail`, those of its lambdas and local functions included, not
    /// those inside an object expression or a local class.
    static int assertions(@NotNull KtDeclaration method) {
        final int[] count = {0};
        KotlinCode.of(method).accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtClassOrObject) {
                    // a local class or an object expression: its code is not that of the method
                    return;
                }
                if (element instanceof KtCallExpression call
                        && call.getCalleeExpression() instanceof KtSimpleNameExpression callee
                        && isAssertion(callee.getReferencedName())) {
                    count[0]++;
                }
                super.visitElement(element);
            }
        });
        return count[0];
    }

    private static boolean isAssertion(String name) {
        return name.startsWith("assert") || name.equals("fail");
    }
}
