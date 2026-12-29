package stau.metro.editor;

import com.intellij.codeInsight.intention.HighPriorityAction;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.util.IntentionFamilyName;
import com.intellij.codeInspection.util.IntentionName;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;

import java.util.function.Predicate;

/// Opens, at the caret, what adds up to the value of a problem ([stau.metro.breakdown.BreakdownPopup]). Only for a
/// metric whose values have a detail ([stau.metro.breakdown.ValueDetail#supports]).
///
/// It goes before the other fixes of the problem, so that it is also the one that the tooltip of the problem offers.
final class ShowBreakdownFix extends MetricFix implements HighPriorityAction {

    /// @param limits the thresholds that the problem was found with
    ShowBreakdownFix(@NotNull Metric metric, @NotNull ProfileLimits limits) {
        super(metric, limits);
    }

    /// Names the metric: the IDE shows as one the fixes of an element that have the same name.
    @Override
    public @NotNull @IntentionName String getName() {
        return MetroBundle.message("breakdown.action.metric", metric.getDisplayName());
    }

    @Override
    public @NotNull @IntentionFamilyName String getFamilyName() {
        return MetroBundle.message("breakdown.action");
    }

    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project,
                                                         @NotNull ProblemDescriptor previewDescriptor) {
        return new IntentionPreviewInfo.Html(HtmlChunk.text(
                MetroBundle.message("breakdown.action.preview", metric.getDisplayName())));
    }

    // Without an editor there is no problem on the fly to apply it to
    @Override
    void open(@NotNull Project project, @NotNull PsiFile file, @NotNull Predicate<PsiElement> asked) {
        final Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
        if (editor != null) {
            MetricExplanation.openValue(project, file, metric, limits, asked, null,
                    JBPopupFactory.getInstance().guessBestPopupLocation(editor));
        }
    }
}
