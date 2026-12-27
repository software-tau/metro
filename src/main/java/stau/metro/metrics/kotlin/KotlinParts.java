package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.core.PartCollector;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;

import java.util.Map;

/// What adds up to a value of a Kotlin element, told by the computations of [KotlinComputations], as
/// `stau.metro.breakdown` does for Java.
final class KotlinParts {

    @FunctionalInterface
    private interface Parts<T> {
        int collect(@NotNull T element, @NotNull PartCollector parts);
    }

    private static final Map<String, Parts<KtDeclaration>> OF_METHODS = Map.of(
            MethodMetrics.CYCLOMATIC_COMPLEXITY.getId(), KotlinCyclomaticComplexity::calculate,
            MethodMetrics.COGNITIVE_COMPLEXITY.getId(), KotlinCognitiveComplexity::calculate,
            MethodMetrics.NESTING_DEPTH.getId(), KotlinControlFlow::nestingDepth);

    private static final Map<String, Parts<KtElement>> OF_CLASSES = Map.of(
            ClassMetrics.WEIGHTED_METHOD_COMPLEXITY.getId(), (row, parts) -> KotlinComputations.totalComplexity(
                    row, KotlinCyclomaticComplexity::calculateBranches, parts),
            ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY.getId(), (row, parts) -> KotlinComputations.totalComplexity(
                    row, KotlinCognitiveComplexity::calculate, parts));

    private KotlinParts() {
    }

    /// Tells the parts of the value of the metric for the declaration of a row: a method row, `<init>` included, a
    /// class, or the file for its file class.
    ///
    /// @return the value; `null` if the element has none or the metric has no parts
    static @Nullable Integer collect(@NotNull Metric metric, @NotNull PsiElement element, @NotNull PartCollector parts) {
        final Parts<KtDeclaration> ofMethod = OF_METHODS.get(metric.getId());
        if (ofMethod != null) {
            return element instanceof KtDeclaration method && !KotlinComputations.isAbstract(method)
                    ? ofMethod.collect(method, parts) : null;
        }
        final Parts<KtElement> ofClass = OF_CLASSES.get(metric.getId());
        if (ofClass != null && (element instanceof KtFile file && KotlinRows.hasFileClassRow(file)
                || element instanceof KtClassOrObject aClass && KotlinComputations.isMeasuredClass(aClass))) {
            return ofClass.collect((KtElement) element, parts);
        }
        return null;
    }
}
