package stau.metro.breakdown;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.EditorActionHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// Esc in an editor also removes the marks of Show in the Code ([BreakdownMarks]), and still does whatever else it did
/// there.
public final class HideMarksHandler extends EditorActionHandler {

    private final EditorActionHandler original;

    public HideMarksHandler(@NotNull EditorActionHandler original) {
        this.original = original;
    }

    @Override
    protected boolean isEnabledForCaret(@NotNull Editor editor, @NotNull Caret caret, DataContext dataContext) {
        return BreakdownMarks.isMarked(editor) || original.isEnabled(editor, caret, dataContext);
    }

    @Override
    protected void doExecute(@NotNull Editor editor, @Nullable Caret caret, DataContext dataContext) {
        BreakdownMarks.hide(editor);
        if (original.isEnabled(editor, caret, dataContext)) {
            original.execute(editor, caret, dataContext);
        }
    }
}
