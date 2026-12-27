package stau.metro.ui.file;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.ui.components.JBList;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import java.awt.datatransfer.StringSelection;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/// Something that a row of a list does, in its menu or with its shortcut.
final class RowAction extends DumbAwareAction {

    private final BooleanSupplier enabled;
    private final Runnable work;

    RowAction(@NotNull @Nls String text, @NotNull BooleanSupplier enabled, @NotNull Runnable work) {
        super(text);
        this.enabled = enabled;
        this.work = work;
    }

    /// Copies a text of the selected row, with the shortcut to copy.
    static @NotNull AnAction copy(@NotNull JBList<?> list, @NotNull Supplier<@Nullable String> text) {
        final AnAction copy = new RowAction(MetroBundle.message("column.copy"), () -> list.getSelectedValue() != null,
                () -> {
                    final String copied = text.get();
                    if (copied != null) {
                        CopyPasteManager.getInstance().setContents(new StringSelection(copied));
                    }
                });
        copy.registerCustomShortcutSet(CommonShortcuts.getCopy(), list);
        return copy;
    }

    // the selection of a list is read
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setEnabled(enabled.getAsBoolean());
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        work.run();
    }
}
