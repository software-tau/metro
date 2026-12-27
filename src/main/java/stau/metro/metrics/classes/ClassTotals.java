package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.PartCollector;
import stau.metro.core.PartKind;
import stau.metro.core.RunContext;
import stau.metro.metrics.complexity.CognitiveComplexity;
import stau.metro.metrics.complexity.CyclomaticComplexity;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.MethodTraits;

import java.util.function.ToIntBiFunction;

/// The metrics of a class that add up a value of its methods that are not abstract, the constructors included. Each
/// tells the collector, if there is one, the value of each method.
public final class ClassTotals {

    private ClassTotals() {
    }

    /// The weighted method complexity: 1 plus the branches of each method ([CyclomaticComplexity#branchesOfMethod]).
    public static int branches(@NotNull PsiClass aClass, @NotNull RunContext context, @Nullable PartCollector parts) {
        return total(aClass, context, CyclomaticComplexity::branchesOfMethod, parts);
    }

    /// The total cognitive complexity: that of each method ([CognitiveComplexity#ofMethod]).
    public static int cognitiveComplexity(@NotNull PsiClass aClass, @NotNull RunContext context,
                                          @Nullable PartCollector parts) {
        return total(aClass, context, CognitiveComplexity::ofMethod, parts);
    }

    private static int total(PsiClass aClass, RunContext context, ToIntBiFunction<PsiMethod, RunContext> valueOf,
                             @Nullable PartCollector parts) {
        int total = 0;
        for (final PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            if (!MethodTraits.isAbstract(method)) {
                final int value = valueOf.applyAsInt(method, context);
                total += value;
                if (parts != null) {
                    parts.add(method, PartKind.METHOD, value, 0);
                }
            }
        }
        return total;
    }
}
