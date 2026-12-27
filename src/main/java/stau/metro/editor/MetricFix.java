package stau.metro.editor;

import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;

import java.util.function.Predicate;

/// A quick fix of a problem of [ThresholdInspection] that opens something to read about its value. It changes nothing,
/// so it is offered in a read-only file too, and for a value that is accepted. In the results of Inspect Code, where a
/// fix is applied to all the problems selected, it is not offered: it would open a window for each one.
///
/// It holds no PSI: the element is found again from the one that the problem marks.
abstract class MetricFix implements LocalQuickFix {

    final Metric metric;
    final ProfileLimits limits;

    /// @param limits the thresholds that the problem was found with
    MetricFix(@NotNull Metric metric, @NotNull ProfileLimits limits) {
        this.metric = metric;
        this.limits = limits;
    }

    /// Opens what the fix shows of the value.
    ///
    /// @param asked tells the element of the problem from among those with a value for the metric
    abstract void open(@NotNull Project project, @NotNull PsiFile file, @NotNull Predicate<PsiElement> asked);

    @Override
    public boolean startInWriteAction() {
        return false;
    }

    @Override
    public @Nullable PsiElement getElementToMakeWritable(@NotNull PsiFile currentFile) {
        return null;
    }

    @Override
    public boolean availableInBatchMode() {
        return false;
    }

    @Override
    public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
        final PsiElement marked = descriptor.getPsiElement();
        if (marked != null) {
            open(project, marked.getContainingFile(),
                    element -> EditorElements.anchor(element).equals(descriptor.getPsiElement()));
        }
    }
}
