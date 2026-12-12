package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import stau.metro.core.Measurement;
import stau.metro.metrics.psi.ForeignData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

/// `method.cint` and `method.cdisp` of the Kotlin rows, the twins of `CouplingIntensityCalculator` and
/// `CouplingDispersionCalculator` (by the rules of `ForeignOperations`): the distinct foreign operations that the code
/// of a method row calls, and the classes that declare them. Resolves with [KotlinTargets]; the walk uses no
/// recursion.
///
/// - The code is that of the row ([KotlinCode]), measured against the class of `method.atfd`
///   ([KotlinForeignData#measuredClassOf]).
/// - A call is what [KotlinCalls#isCall] takes (as for `class.rfc`); the supertype call of an object expression is
///   not one, and a callable reference (`Foo::bar`) is not one either. What it calls is [KotlinTargets#called].
/// - An operation is a function, of Kotlin or of Java; not a constructor nor a class (a call that creates an object),
///   and not a getter or setter of Java ([ForeignData#attributeOf]), which is an access to data.
/// - It is foreign by the class it belongs to ([KotlinForeignData#placeOf]): a member function is of its class (a
///   companion object stands for the class that contains it), a top-level function of the class of its file, an
///   extension function included; a local function is of the class whose code it is part of, so never foreign.
final class KotlinCoupling {

    private KotlinCoupling() {
    }

    /// `method.cint`: the number of distinct foreign operations that the code of the method row calls.
    static int intensity(@NotNull KtDeclaration method) {
        return operationsOf(method).size();
    }

    /// `method.cdisp`: the distinct classes of the foreign operations that the code of the method row calls, over
    /// their number; nothing when it calls none.
    static void dispersion(@NotNull KtDeclaration method, @NotNull Measurement out) {
        final Map<PsiElement, PsiElement> operations = operationsOf(method);
        if (!operations.isEmpty()) {
            out.ratio(new HashSet<>(operations.values()).size(), operations.size());
        }
    }

    // The distinct foreign operations that the code of the method row calls, each mapped to the key of its class
    private static Map<PsiElement, PsiElement> operationsOf(KtDeclaration method) {
        final KotlinCode code = KotlinCode.of(method);
        final PsiClass measured = KotlinForeignData.measuredClassOf(method);
        final Map<PsiElement, PsiElement> operations = new HashMap<>();
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element)) {
                    return;
                }
                if (KotlinCalls.isCall(element) && !KotlinCalls.isOfObjectExpression(element)) {
                    for (final PsiElement target : KotlinTargets.called(element)) {
                        add(target, measured, operations);
                    }
                }
                super.visitElement(element);
            }
        });
        return operations;
    }

    // Adds the target, if it is an operation foreign to `measured`, with the key of its class
    private static void add(PsiElement target, @Nullable PsiClass measured, Map<PsiElement, PsiElement> operations) {
        final KotlinForeignData.Place place;
        final PsiElement key;
        if (target instanceof KtNamedFunction function) {
            place = KotlinForeignData.placeOf(function, measured);
            key = function;
        } else if (target instanceof PsiMethod method && !method.isConstructor()
                && ForeignData.attributeOf(method) == null && method.getContainingClass() != null) {
            place = KotlinForeignData.placeOf(method.getContainingClass(), measured);
            key = method.isPhysical() || method.getNavigationElement() == null ? method : method.getNavigationElement();
        } else {
            return;
        }
        if (place.isForeign()) {
            operations.put(key, place.classKey());
        }
    }
}
