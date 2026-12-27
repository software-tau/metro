package stau.metro.breakdown;

import com.intellij.codeInsight.hint.HintManager;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.InlayProperties;
import com.intellij.openapi.editor.RangeMarker;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.event.EditorFactoryEvent;
import com.intellij.openapi.editor.event.EditorFactoryListener;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPointerManager;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import java.util.ArrayList;
import java.util.List;

/// Show in the Code: what each part adds, written at the end of its line in the editor (`+3 (2 for nesting)`), for one
/// value of an element at a time in each editor. The marks go away with Esc ([HideMarksHandler]), with an edit of the
/// element, by asking for them again, when what adds up to a value of another element is asked for, with the editor and
/// with the plugin: each set is a [Disposable] under this service.
@Service(Service.Level.PROJECT)
final class BreakdownMarks implements Disposable {

    private static final Key<Marks> KEY = Key.create("stau.metro.breakdown.marks");

    private final Project project;

    BreakdownMarks(Project project) {
        this.project = project;
    }

    static @NotNull BreakdownMarks getInstance(@NotNull Project project) {
        return project.getService(BreakdownMarks.class);
    }

    // What is written at the end of the line of an offset
    private record Mark(int offset, String text) {
    }

    private record Found(VirtualFile file, TextRange range, List<Mark> marks) {
    }

    /// Whether some editor has the marks of the value: of the same metric and the same element.
    boolean areShown(@NotNull MetricBreakdown breakdown) {
        return editorWith(breakdown) != null;
    }

    /// Writes the parts in the code of the element, opening its file, or removes them if they are there already. To be
    /// called in the EDT; the places are read in the background.
    void toggle(@NotNull MetricBreakdown breakdown) {
        final Editor shown = editorWith(breakdown);
        if (shown != null) {
            hide(shown);
            return;
        }
        ReadAction.nonBlocking(() -> find(breakdown))
                .expireWith(this)
                .withDocumentsCommitted(project)
                .coalesceBy(this)
                .finishOnUiThread(ModalityState.defaultModalityState(), found -> {
                    if (found != null) {
                        show(breakdown, found);
                    }
                })
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    /// Removes the marks of the elements that are not that of the value: who asks for the parts of another one has
    /// finished with them, and beside its own they would seem wrong.
    void hideThoseOfOthers(@NotNull MetricBreakdown breakdown) {
        for (final Editor editor : EditorFactory.getInstance().getAllEditors()) {
            final Marks marks = marksOf(editor);
            if (marks != null && !isOfTheSameElement(marks, breakdown)) {
                hide(editor);
            }
        }
    }

    /// Removes the marks of the editor.
    ///
    /// @return whether it had any
    static boolean hide(@NotNull Editor editor) {
        final Marks marks = editor.getUserData(KEY);
        if (marks != null) {
            Disposer.dispose(marks);
        }
        return marks != null;
    }

    /// Whether the editor has marks.
    static boolean isMarked(@NotNull Editor editor) {
        return editor.getUserData(KEY) != null;
    }

    private @Nullable Editor editorWith(MetricBreakdown breakdown) {
        for (final Editor editor : EditorFactory.getInstance().getAllEditors()) {
            final Marks marks = marksOf(editor);
            if (marks != null && marks.breakdown.metric().getId().equals(breakdown.metric().getId())
                    && isOfTheSameElement(marks, breakdown)) {
                return editor;
            }
        }
        return null;
    }

    private @Nullable Marks marksOf(Editor editor) {
        return editor.getProject() == project ? editor.getUserData(KEY) : null;
    }

    private boolean isOfTheSameElement(Marks marks, MetricBreakdown breakdown) {
        return SmartPointerManager.getInstance(project)
                .pointToTheSameElement(marks.breakdown.element(), breakdown.element());
    }

    // Null if the element is gone; a part that is gone has no mark
    private static @Nullable Found find(MetricBreakdown breakdown) {
        final PsiElement element = breakdown.element().getElement();
        final VirtualFile file = breakdown.element().getVirtualFile();
        if (element == null || file == null) {
            return null;
        }
        final List<Mark> marks = new ArrayList<>();
        for (final MetricBreakdown.Part part : breakdown.parts()) {
            final PsiElement place = part.place().getElement();
            if (place != null) {
                marks.add(new Mark(place.getTextOffset(), part.nesting() == 0
                        ? BreakdownPanel.amountOf(part.amount())
                        : MetroBundle.message("breakdown.mark.nested", part.amount(), part.nesting())));
            }
        }
        return new Found(file, element.getTextRange(), marks);
    }

    private void show(MetricBreakdown breakdown, Found found) {
        final Editor editor = openText(found.file());
        if (editor == null) {
            return;
        }
        hide(editor);
        final Marks marks = new Marks(editor, breakdown, found);
        Disposer.register(this, marks);
        editor.putUserData(KEY, marks);
        final int first = found.marks().isEmpty()
                ? found.range().getStartOffset() : found.marks().getFirst().offset();
        editor.getScrollingModel().scrollTo(editor.offsetToLogicalPosition(first), ScrollType.MAKE_VISIBLE);
        HintManager.getInstance().showInformationHint(editor, MetroBundle.message("breakdown.mark.hint",
                breakdown.metric().getDisplayName(), BreakdownPanel.valueOf(breakdown)));
    }

    // Without an offset, the caret stays where it is. What opens a file and gives its editor is deprecated in 2026.3, and
    // what replaces it is not in 2026.2
    private @Nullable Editor openText(VirtualFile file) {
        new OpenFileDescriptor(project, file).navigate(true);
        return FileEditorManager.getInstance(project).getSelectedEditor(file) instanceof TextEditor text
                ? text.getEditor() : null;
    }

    @Override
    public void dispose() {
    }

    // The marks of one value in an editor, and what takes them away
    private static final class Marks implements Disposable, DocumentListener, EditorFactoryListener {

        private final Editor editor;
        private final MetricBreakdown breakdown;
        private final RangeMarker element;

        Marks(Editor editor, MetricBreakdown breakdown, Found found) {
            this.editor = editor;
            this.breakdown = breakdown;
            element = editor.getDocument().createRangeMarker(found.range());
            element.setGreedyToRight(true);
            for (final Mark mark : found.marks()) {
                final Inlay<?> inlay = editor.getInlayModel().addAfterLineEndElement(mark.offset(),
                        new InlayProperties().relatesToPrecedingText(true).disableSoftWrapping(true),
                        new MarkRenderer(mark.text()));
                if (inlay != null) {
                    Disposer.register(this, inlay);
                }
            }
            editor.getDocument().addDocumentListener(this, this);
            EditorFactory.getInstance().addEditorFactoryListener(this, this);
        }

        // The values are of the code that was there. The marks are not removed inside the change, which the editor is
        // still following
        @Override
        public void documentChanged(@NotNull DocumentEvent event) {
            if (!element.isValid() || event.getOffset() <= element.getEndOffset()
                    && event.getOffset() + event.getNewLength() >= element.getStartOffset()) {
                ApplicationManager.getApplication().invokeLater(() -> Disposer.dispose(this), ModalityState.any());
            }
        }

        @Override
        public void editorReleased(@NotNull EditorFactoryEvent event) {
            if (event.getEditor() == editor) {
                Disposer.dispose(this);
            }
        }

        @Override
        public void dispose() {
            element.dispose();
            if (editor.getUserData(KEY) == this) {
                editor.putUserData(KEY, null);
            }
        }
    }
}
