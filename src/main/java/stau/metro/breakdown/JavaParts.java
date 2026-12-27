package stau.metro.breakdown;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.PartCollector;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.classes.ClassTotals;
import stau.metro.metrics.complexity.CognitiveComplexity;
import stau.metro.metrics.complexity.CyclomaticComplexity;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.methods.NestingDepthCalculator;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.MethodTraits;

import java.util.Map;

/// What adds up to a value of an element of Java, told by the computation of each metric; for the other languages,
/// [stau.metro.core.LanguageSupport#collectParts].
final class JavaParts {

    @FunctionalInterface
    private interface OfMethod {
        int collect(@NotNull PsiMethod method, @NotNull PartCollector parts);
    }

    @FunctionalInterface
    private interface OfClass {
        int collect(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull PartCollector parts);
    }

    private static final Map<String, OfMethod> OF_METHODS = Map.of(
            MethodMetrics.CYCLOMATIC_COMPLEXITY.getId(), CyclomaticComplexity::calculate,
            MethodMetrics.COGNITIVE_COMPLEXITY.getId(),
            (method, parts) -> CognitiveComplexity.calculate(method.getBody(), parts),
            MethodMetrics.NESTING_DEPTH.getId(), NestingDepthCalculator::depthOf);

    private static final Map<String, OfClass> OF_CLASSES = Map.of(
            ClassMetrics.WEIGHTED_METHOD_COMPLEXITY.getId(), ClassTotals::branches,
            ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY.getId(), ClassTotals::cognitiveComplexity);

    private JavaParts() {
    }

    /// Tells the parts of the value of the metric for a method or a class.
    ///
    /// @return the value; `null` if the element has none or the metric has no parts
    static @Nullable Integer collect(@NotNull Metric metric, @NotNull PsiElement element, @NotNull PartCollector parts) {
        final OfMethod ofMethod = OF_METHODS.get(metric.getId());
        if (ofMethod != null) {
            return element instanceof PsiMethod method && !MethodTraits.isAbstract(method)
                    ? ofMethod.collect(method, parts) : null;
        }
        final OfClass ofClass = OF_CLASSES.get(metric.getId());
        return ofClass != null && element instanceof PsiClass aClass && ClassTraits.isMeasuredClass(aClass)
                ? ofClass.collect(aClass, contextOf(aClass), parts) : null;
    }

    private static RunContext contextOf(PsiClass aClass) {
        return new SimpleRunContext(aClass.getProject(), new AnalysisScope(aClass.getContainingFile()));
    }
}
