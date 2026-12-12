package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Copy as Markdown in the menu of the rows of a results table and of the Summary: the selected rows as a Markdown
 * table in the clipboard (see {@link TableMarkdown}). The Summary also has Copy All as Markdown, for every hot spot of
 * the Summary, the methods of collapsed classes included: its menu selects the row it opens on, so it always has a
 * selection. Both only read what the table shows, so they work while the IDE is indexing.
 */
final class CopyAsMarkdownAction {
    private CopyAsMarkdownAction() {
    }

    /** @return Copy as Markdown of the selected rows, disabled without a selection */
    static @NotNull AnAction selection(@NotNull NavigatableTable table) {
        return new Copy(MetroBundle.message("column.copy.markdown"), () -> table.getSelectedRowCount() > 0,
                () -> TableMarkdown.selection(table));
    }

    /** @return Copy All as Markdown of every hot spot of the Summary, disabled when it shows none */
    static @NotNull AnAction all(@NotNull HotSpotTable table) {
        return new Copy(MetroBundle.message("column.copy.all.markdown"), () -> table.getRowCount() > 0,
                table::allAsMarkdown);
    }

    private static final class Copy extends DumbAwareAction {
        private final BooleanSupplier enabled;
        private final Supplier<@NotNull String> markdown;

        Copy(@NotNull String text, @NotNull BooleanSupplier enabled, @NotNull Supplier<@NotNull String> markdown) {
            super(text);
            this.enabled = enabled;
            this.markdown = markdown;
        }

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
            if (enabled.getAsBoolean()) {
                TableMarkdown.copy(markdown.get());
            }
        }
    }
}
