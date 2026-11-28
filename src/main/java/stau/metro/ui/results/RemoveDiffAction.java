package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// Hide Comparison: shows the results again without the snapshot they are compared with.
class RemoveDiffAction extends DumbAwareAction {

    private final MetricsView view;

    RemoveDiffAction(final MetricsView view) {
        super(MetroBundle.messagePointer("ui.compare.dismiss-action"),
                MetroBundle.messagePointer("ui.compare.dismiss-hint"), AllIcons.Actions.Cancel);
        this.view = view;
    }

    @Override
    public void actionPerformed(@NotNull final AnActionEvent event) {
        view.removeDiffOverlay();
    }

    @Override
    @NotNull
    public ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull final AnActionEvent event) {
        event.getPresentation().setEnabled(view.hasDiffOverlay());
    }
}
