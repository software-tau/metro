package stau.metro.metrics.psi;

import com.intellij.psi.CommonClassNames;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.util.ClassUtil;
import com.intellij.psi.util.PsiUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.ClassResponse.Called;

import java.util.List;
import java.util.StringJoiner;

/// How the methods that some code calls are named, for those that Java sees: `add(int, Object)` of `java.util.List`.
public final class CalledNames {

    private CalledNames() {
    }

    /// @param declaration a method, or a class whose implicit constructor is called: `Cart()` of `shop.Cart`
    /// @param calls       where it is called
    public static @NotNull Called called(@NotNull PsiMember declaration, @NotNull List<PsiElement> calls) {
        return declaration instanceof PsiMethod method
                ? new Called(ownerOf(method.getContainingClass()), false, nameOf(method), calls)
                : new Called(ownerOf((PsiClass) declaration), false, declaration.getName() + "()", calls);
    }

    private static String nameOf(PsiMethod method) {
        final StringJoiner name = new StringJoiner(", ", method.getName() + '(', ")");
        for (final PsiParameter parameter : method.getParameterList().getParameters()) {
            name.add(parameter.getType().getPresentableText());
        }
        return name.toString();
    }

    private static String ownerOf(@Nullable PsiClass aClass) {
        if (aClass == null) {
            return "";
        }
        if (PsiUtil.isArrayClass(aClass)) {
            // `array.clone()`: the platform makes up a class for the arrays, whose name means nothing to the reader
            return CommonClassNames.JAVA_LANG_OBJECT;
        }
        final String name = aClass.getQualifiedName();
        if (name != null) {
            return name;
        }
        // an anonymous or a local class: `p.A$1Local`, as the keys of its methods have it (MethodSignatures)
        final StringBuilder binary = new StringBuilder();
        ClassUtil.formatClassName(aClass, binary);
        return binary.toString();
    }
}
