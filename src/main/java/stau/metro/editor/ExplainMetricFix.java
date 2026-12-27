package stau.metro.editor;

import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.util.IntentionFamilyName;
import com.intellij.codeInspection.util.IntentionName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;

import java.util.function.Predicate;

/// Opens the help of the metric of a problem, with the element of the problem and its value ([MetricExplanation]).
final class ExplainMetricFix extends MetricFix {

    /// @param limits the thresholds that the problem was found with
    ExplainMetricFix(@NotNull Metric metric, @NotNull ProfileLimits limits) {
        super(metric, limits);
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

    /// What the metric measures, in one sentence; its name if the catalog does not have it.
    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project,
                                                         @NotNull ProblemDescriptor previewDescriptor) {
        final String summary = EditorTexts.summary(metric);
        return new IntentionPreviewInfo.Html(HtmlChunk.text(summary == null ? metric.getDisplayName() : summary));
    }

    @Override
    void open(@NotNull Project project, @NotNull PsiFile file, @NotNull Predicate<PsiElement> asked) {
        MetricExplanation.open(project, file, metric, limits, asked);
    }
}
