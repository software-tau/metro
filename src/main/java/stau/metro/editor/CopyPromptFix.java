package stau.metro.editor;

import com.intellij.codeInsight.intention.PriorityAction;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.util.IntentionFamilyName;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.ui.awt.RelativePoint;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;

/// Copies the prompt that asks an AI assistant to improve the element of a problem of [ThresholdInspection], with all
/// of its values beyond a threshold ([EditorPrompt]). It changes nothing, and is the last of the fixes. In the results
/// of Inspect Code, where a fix is applied to all the problems selected, it is not offered: the clipboard has room for
/// one.
///
/// The name has no metric, so the IDE shows as one those of all the problems of the element. It holds no PSI: the
/// element is found again from the one that the problem marks.
final class CopyPromptFix implements LocalQuickFix, PriorityAction {

    private final MetricLevel level;

    /// @param level that of the metric of the problem, which tells a class from its initialization
    CopyPromptFix(@NotNull MetricLevel level) {
        this.level = level;
    }

    @Override
    public @NotNull @IntentionFamilyName String getFamilyName() {
        return MetroBundle.message("ai.copy.action");
    }

    @Override
    public @NotNull Priority getPriority() {
        return Priority.BOTTOM;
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

    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project,
                                                         @NotNull ProblemDescriptor previewDescriptor) {
        return new IntentionPreviewInfo.Html(HtmlChunk.text(MetroBundle.message("ai.copy.preview")));
    }

    @Override
    public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
        EditorPrompt.copy(project, () -> {
            final PsiElement marked = descriptor.getPsiElement();
            return marked == null ? null : marked.getContainingFile();
        }, element -> isMarked(element, descriptor.getPsiElement()), () -> caretOf(project));
    }

    private boolean isMarked(MeasuredElement element, @Nullable PsiElement marked) {
        return marked != null && element.level() == level
                && element.offset() == marked.getTextRange().getStartOffset();
    }

    private static @Nullable RelativePoint caretOf(Project project) {
        final Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
        return editor == null || !editor.getContentComponent().isShowing() ? null
                : JBPopupFactory.getInstance().guessBestPopupLocation(editor);
    }
}
