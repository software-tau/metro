package stau.metro.editor;

import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.util.IntentionFamilyName;
import com.intellij.codeInspection.util.IntentionName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;

/// Opens the help of the metric of a problem of [ThresholdInspection], with the element of the problem and its value
/// ([MetricExplanation]). It changes nothing, so it is offered in a read-only file too, and for a value that is
/// accepted. In the results of Inspect Code, where a fix is applied to all the problems selected, it is not offered: it
/// would open a window for each one.
///
/// It holds no PSI: the element is found again from the one that the problem marks.
final class ExplainMetricFix implements LocalQuickFix {

    private final Metric metric;
    private final ProfileLimits limits;

    /// @param limits the thresholds that the problem was found with
    ExplainMetricFix(@NotNull Metric metric, @NotNull ProfileLimits limits) {
        this.metric = metric;
        this.limits = limits;
    }

    /// Names the metric: the IDE shows as one the fixes of an element that have the same name.
    @Override
    public @NotNull @IntentionName String getName() {
        return MetroBundle.message("ui.explanation.open-action.metric", metric.getDisplayName());
    }

    @Override
    public @NotNull @IntentionFamilyName String getFamilyName() {
        return MetroBundle.message("ui.explanation.open-action");
    }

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

    /// What the metric measures, in one sentence; its name if the catalog does not have it.
    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project,
                                                         @NotNull ProblemDescriptor previewDescriptor) {
        final String summary = EditorTexts.summary(metric);
        return new IntentionPreviewInfo.Html(HtmlChunk.text(summary == null ? metric.getDisplayName() : summary));
    }

    @Override
    public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
        final PsiElement marked = descriptor.getPsiElement();
        if (marked != null) {
            MetricExplanation.open(project, marked.getContainingFile(), metric, limits,
                    element -> EditorElements.anchor(element).equals(descriptor.getPsiElement()));
        }
    }
}
