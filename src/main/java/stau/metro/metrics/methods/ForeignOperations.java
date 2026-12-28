package stau.metro.metrics.methods;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstantInitializer;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.CurrentFileCache;
import stau.metro.metrics.psi.ForeignData;
import stau.metro.metrics.psi.JavaWalkingVisitor;

import java.util.HashMap;
import java.util.HashSet;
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
///   that class, a superclass or interface of it, an anonymous or local class inside it, nor a class of the standard
///   library. An operation of the companion object of a Kotlin class is of that class ([ForeignData#designClassOf]).
///
/// `byOperation` maps each distinct foreign operation to the key of the class that declares it
/// ([ForeignData#classKey]). The operations of a method are worked out once per run for both metrics ([#of]).
record ForeignOperations(@NotNull Map<Object, PsiElement> byOperation) {

    /// The foreign operations of the method, worked out once per method and run for `method.cint` and
    /// `method.cdisp`, and kept while its file is in progress ([CurrentFileCache]).
    static @NotNull ForeignOperations of(@NotNull PsiMethod method, @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).methodValue(method, ForeignOperations.class,
                m -> new ForeignOperations(walk(m)));
    }

    /// `method.cint`: the number of distinct foreign operations.
    int intensity() {
        return byOperation.size();
    }

    /// `method.cdisp`: the distinct classes of the foreign operations over their number; nothing without any.
    void dispersion(@NotNull Measurement out) {
        if (!byOperation.isEmpty()) {
            out.ratio(new HashSet<>(byOperation.values()).size(), byOperation.size());
        }
    }

    // The distinct foreign operations that the code of the method calls, each mapped to the key of its class
    private static Map<Object, PsiElement> walk(PsiMethod method) {
        final PsiClass measured = ForeignData.measuredClassOf(method);
        final Map<Object, PsiElement> operations = new HashMap<>();
        method.accept(new JavaWalkingVisitor() {
            @Override
            public void visitMethodCallExpression(@NotNull PsiMethodCallExpression expression) {
                super.visitMethodCallExpression(expression);
                final PsiMethod called = declared(expression.resolveMethod());
                if (called == null || called.isConstructor() || ForeignData.attributeOf(called) != null) {
                    return;
                }
                final PsiClass owner = called.getContainingClass() == null
                        ? null : ForeignData.designClassOf(called.getContainingClass());
                if (owner != null && ForeignData.isForeign(owner, measured)) {
                    operations.put(ForeignData.operationKey(called), ForeignData.classKey(owner));
                }
            }
        });
        return operations;
    }

    // `Opt.X.matches(s)` resolves to the method of the body of the constant, but what the code calls is that of the
    // enum, the type of the constant, which the body overrides
    private static @Nullable PsiMethod declared(@Nullable PsiMethod called) {
        if (called == null || !(called.getContainingClass() instanceof PsiEnumConstantInitializer)) {
            return called;
        }
        final PsiMethod[] overridden = called.findSuperMethods();
        return overridden.length == 0 ? called : overridden[0];
    }
}
