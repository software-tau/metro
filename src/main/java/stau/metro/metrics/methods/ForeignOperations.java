package stau.metro.metrics.methods;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.psi.ForeignData;
import stau.metro.metrics.psi.JavaWalkingVisitor;

import java.util.HashMap;
import java.util.Map;

/// The foreign operations that the code of a method calls, for `method.cint` and `method.cdisp` (Coupling Intensity
/// and Coupling Dispersion, Lanza and Marinescu), by the rules of [ForeignData] for what is foreign.
///
/// - The code is that of `method.atfd`: the method with its lambdas, anonymous and local classes, measured against
///   the class with a row that contains it ([ForeignData#measuredClassOf]).
/// - A call is a method call expression, as for `class.rfc` and `class.mpc`; a method reference is not one. A call
///   that does not resolve counts nothing.
/// - An operation is the method a call resolves to, unless it is a constructor (`this(...)`, `super(...)`) or an
///   accessor of an attribute ([ForeignData#attributeOf]), which is an access to data, not an operation.
/// - It is foreign when the class that declares it is foreign to the class measured ([ForeignData#isForeign]): not
///   that class, a superclass, an anonymous or local class inside it, nor a class of the standard library.
final class ForeignOperations {

    private ForeignOperations() {
    }

    /// The distinct foreign operations that the code of the method calls, each mapped to the key of the class that
    /// declares it ([ForeignData#classKey]).
    static @NotNull Map<PsiElement, PsiElement> of(@NotNull PsiMethod method) {
        final PsiClass measured = ForeignData.measuredClassOf(method);
        final Map<PsiElement, PsiElement> operations = new HashMap<>();
        method.accept(new JavaWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@NotNull PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                final PsiMethod called = expression.resolveMethod();
                if (called == null || called.isConstructor() || ForeignData.attributeOf(called) != null) {
                    return;
                }
                final PsiClass owner = called.getContainingClass();
                if (owner != null && ForeignData.isForeign(owner, measured)) {
                    operations.put(key(called), ForeignData.classKey(owner));
                }
            }
        });
        return operations;
    }

    // The method, or for a method that Java sees of another language (Kotlin) its declaration, which is the same
    // however many times it is resolved
    private static PsiElement key(PsiMethod method) {
        if (method.isPhysical()) {
            return method;
        }
        final PsiElement declaration = method.getNavigationElement();
        return declaration != null ? declaration : method;
    }
}
