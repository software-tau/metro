package stau.metro.metrics.psi;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.util.ClassUtil;
import com.intellij.psi.util.PsiFormatUtil;

import static com.intellij.psi.util.PsiFormatUtilBase.*;

/// The signature of a method as text: the key of its row in the results, and a short form for method calls.
public final class MethodSignatures {

    private MethodSignatures() {
    }

    public static String of(PsiMethod method) {
        final PsiClass containingClass = method.getContainingClass();
        // Parameter types are short, unless another method of the class has the same short signature (a.X and b.X):
        // then both are qualified, whichever is visited first
        final int parameterOptions = hasHomonymousOverload(method, containingClass)
                ? SHOW_TYPE | SHOW_FQ_CLASS_NAMES : SHOW_TYPE;
        return formatSignature(method, containingClass, parameterOptions);
    }

    /**
     * The signature of {@link #of} with short parameter types always: it does not look at the other
     * methods of the class, so it is cheap enough for every method call (Halstead operators), but two overloads that
     * differ only in the package of a parameter type share it.
     */
    public static String shortOf(PsiMethod method) {
        return formatSignature(method, method.getContainingClass(), SHOW_TYPE);
    }

    private static String formatSignature(PsiMethod method, PsiClass containingClass, int parameterOptions) {
        if (containingClass == null || containingClass.getQualifiedName() != null) {
            return PsiFormatUtil.formatMethod(method, PsiSubstitutor.EMPTY,
                    SHOW_NAME | SHOW_FQ_NAME | SHOW_CONTAINING_CLASS | SHOW_FQ_CLASS_NAMES | SHOW_PARAMETERS,
                    parameterOptions);
        }
        // Anonymous and local classes have no qualified name: use the platform's binary name (p.A$1, p.A$1Local) so
        // that their methods do not share a key. It is not javac's name: the platform numbers all the unnamed classes
        // of the outermost class in one sequence, so adding one earlier in the file shifts the keys after it.
        final StringBuilder key = new StringBuilder();
        ClassUtil.formatClassName(containingClass, key);
        return key.append('.').append(PsiFormatUtil.formatMethod(method, PsiSubstitutor.EMPTY,
                SHOW_NAME | SHOW_FQ_CLASS_NAMES | SHOW_PARAMETERS, parameterOptions)).toString();
    }

    private static boolean hasHomonymousOverload(PsiMethod method, PsiClass containingClass) {
        if (containingClass == null) {
            return false;
        }
        final String shortSignature = shortSignature(method);
        for (PsiMethod other : containingClass.findMethodsByName(method.getName(), false)) {
            if (!other.equals(method) && shortSignature.equals(shortSignature(other))) {
                return true;
            }
        }
        return false;
    }

    private static String shortSignature(PsiMethod method) {
        return PsiFormatUtil.formatMethod(method, PsiSubstitutor.EMPTY, SHOW_NAME | SHOW_PARAMETERS, SHOW_TYPE);
    }
}
