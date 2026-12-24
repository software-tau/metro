package stau.metro.metrics.psi;

import com.intellij.psi.CommonClassNames;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.util.ClassUtil;
import com.intellij.psi.util.PsiFormatUtil;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.intellij.psi.util.PsiFormatUtilBase.*;

/// The signature of a method as text: the key of its row in the results, and a short form for method calls.
public final class MethodSignatures {

    /**
     * How a signature writes the parameters, from the form that every method takes if it can to the one that tells the
     * most overloads apart. The keys of the baselines, snapshots and reports written before are matched with these, so
     * the forms do not change, and a method leaves one only when another method of its class reads the same in it.
     */
    private enum ParameterForm {
        /** {@code String, int}: the first seven parameters, then {@code ...}, where the platform cuts by default. */
        SHORT(SHOW_TYPE, 7),
        /** {@code java.lang.String, int}, cut too. */
        QUALIFIED(SHOW_TYPE | SHOW_FQ_CLASS_NAMES, 7),
        /** As {@link #SHORT}, with all the parameters. */
        SHORT_TO_THE_END(SHOW_TYPE, Integer.MAX_VALUE),
        /** As {@link #QUALIFIED}, with all the parameters. */
        QUALIFIED_TO_THE_END(SHOW_TYPE | SHOW_FQ_CLASS_NAMES, Integer.MAX_VALUE),
        /**
         * As {@link #QUALIFIED_TO_THE_END}, with the bound of each type parameter of the method after its name:
         * {@code m(T extends p.A)}, which no other form gives.
         */
        BOUNDS_TO_THE_END(SHOW_TYPE | SHOW_FQ_CLASS_NAMES, Integer.MAX_VALUE);

        private final int options;
        private final int maximum;

        ParameterForm(int options, int maximum) {
            this.options = options;
            this.maximum = maximum;
        }

        private String format(PsiMethod method, int methodOptions) {
            final String signature = PsiFormatUtil.formatMethod(method, PsiSubstitutor.EMPTY,
                    methodOptions | SHOW_PARAMETERS, options, maximum);
            return this == BOUNDS_TO_THE_END ? withBounds(signature, method) : signature;
        }

        private static String withBounds(String signature, PsiMethod method) {
            final Map<String, String> bounds = new HashMap<>();
            for (PsiTypeParameter parameter : method.getTypeParameters()) {
                bounds.put(parameter.getName(), parameter.getName() + " extends " + boundOf(parameter));
            }
            final int parameters = signature.indexOf('(');
            return signature.substring(0, parameters) + SIMPLE_NAME.matcher(signature.substring(parameters))
                    .replaceAll(name -> Matcher.quoteReplacement(bounds.getOrDefault(name.group(), name.group())));
        }

        // The first bound, the one of the erasure, by which the overloads of a class differ: that of T for one that
        // extends T. As it is written and not as the platform erases it, which is Object for a class that does not
        // resolve, as in a project without its JDK. Object if it has none, which tells it from a class of the name and
        // from a type parameter of the class
        private static String boundOf(PsiTypeParameter parameter) {
            final Set<PsiTypeParameter> followed = new HashSet<>();
            PsiTypeParameter last = parameter;
            while (followed.add(last)) {
                final PsiClassType[] bounds = last.getExtendsListTypes();
                if (bounds.length == 0) {
                    break;
                }
                if (!(bounds[0].resolve() instanceof PsiTypeParameter next)) {
                    return bounds[0].rawType().getCanonicalText();
                }
                last = next;
            }
            return CommonClassNames.JAVA_LANG_OBJECT;
        }
    }

    // A name in the text of a type, not one after a dot: that of a type parameter, or the first of a qualified name
    private static final Pattern SIMPLE_NAME = Pattern.compile(
            "(?<![\\p{javaJavaIdentifierPart}.])\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*");

    private MethodSignatures() {
    }

    /**
     * The key of the method. Its parameter types are short and cut after the seventh, unless another method of the
     * class reads the same so ({@code a.X} and {@code b.X}, two that differ from the eighth parameter on, or
     * {@code <T extends A> m(T)} and {@code <T extends B> m(T)}): then each of them takes the first
     * {@link ParameterForm} in which no other method reads the same, whichever is visited first.
     */
    public static String of(PsiMethod method) {
        final PsiClass containingClass = method.getContainingClass();
        return formatSignature(method, containingClass, parameterFormOf(method, containingClass));
    }

    /**
     * The signature of {@link #of} with short parameter types always, cut after the seventh: it does not look at the
     * other methods of the class, so it is cheap enough for every method call (Halstead operators), but two overloads
     * that differ only in the package of a parameter type, only from the eighth parameter on, or only in the bound of a
     * type parameter, share it.
     */
    public static String shortOf(PsiMethod method) {
        return formatSignature(method, method.getContainingClass(), ParameterForm.SHORT);
    }

    private static String formatSignature(PsiMethod method, PsiClass containingClass, ParameterForm parameterForm) {
        if (containingClass == null || containingClass.getQualifiedName() != null) {
            return parameterForm.format(method,
                    SHOW_NAME | SHOW_FQ_NAME | SHOW_CONTAINING_CLASS | SHOW_FQ_CLASS_NAMES);
        }
        // Anonymous and local classes have no qualified name: use the platform's binary name (p.A$1, p.A$1Local) so
        // that their methods do not share a key. It is not javac's name: the platform numbers all the unnamed classes
        // of the outermost class in one sequence, so adding one earlier in the file shifts the keys after it.
        final StringBuilder key = new StringBuilder();
        ClassUtil.formatClassName(containingClass, key);
        return key.append('.').append(parameterForm.format(method, SHOW_NAME | SHOW_FQ_CLASS_NAMES)).toString();
    }

    private static ParameterForm parameterFormOf(PsiMethod method, PsiClass containingClass) {
        for (ParameterForm form : ParameterForm.values()) {
            if (!hasHomonymousOverload(method, containingClass, form)) {
                return form;
            }
        }
        // a method declared twice in broken code, or one with the name of its class and the parameters of a constructor
        return ParameterForm.QUALIFIED_TO_THE_END;
    }

    // Whether another method of the class reads the same in the form. One that nobody wrote (the canonical constructor
    // that a record gets from the language) has no row to share a key with, so it does not make a method leave a form.
    // It does leave the first one, though, as the keys written before have it.
    private static boolean hasHomonymousOverload(PsiMethod method, PsiClass containingClass, ParameterForm form) {
        if (containingClass == null) {
            return false;
        }
        final String signature = form.format(method, SHOW_NAME);
        for (PsiMethod other : containingClass.findMethodsByName(method.getName(), false)) {
            if (!other.equals(method) && (form == ParameterForm.SHORT || other.isPhysical())
                    && signature.equals(form.format(other, SHOW_NAME))) {
                return true;
            }
        }
        return false;
    }
}
