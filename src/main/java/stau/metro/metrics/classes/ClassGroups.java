package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.ClassResponse;
import stau.metro.core.MethodGroup;
import stau.metro.metrics.psi.ClassTraits;

import java.util.List;

/// What the values of LCOM4 and of the response of a class of Java count, found by the walks that count them. For the
/// other languages, [stau.metro.core.LanguageSupport#methodGroups] and [stau.metro.core.LanguageSupport#response].
public final class ClassGroups {

    private ClassGroups() {
    }

    /// The groups of linked methods that `class.lcom` counts; `null` if the class has no value for it.
    public static @Nullable List<MethodGroup> linkedMethods(@NotNull PsiClass aClass) {
        return ClassTraits.isMeasuredClass(aClass) ? AttributeCohesionClassCalculator.groups(aClass) : null;
    }

    /// The methods that `class.rfc` counts; `null` if the class has no value for it.
    public static @Nullable ClassResponse response(@NotNull PsiClass aClass) {
        return ClassTraits.isMeasuredClass(aClass) ? ResponseForClassCalculator.of(aClass) : null;
    }
}
