package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareToggleAction;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// The toolbar toggle of "only the rows beyond a threshold" of one results view.
class ToggleOnlyWarningsAction extends DumbAwareToggleAction implements TooltipDescriptionProvider {

    private final MetricsView view;

    ToggleOnlyWarningsAction(@NotNull final MetricsView view) {
        super();
        getTemplatePresentation().setIcon(AllIcons.General.Filter);
        this.view = view;
    }

    // The texts follow the language of the plugin, which can change while the view stays open
    @Override
    public void update(@NotNull final AnActionEvent event) {
        super.update(event);
        event.getPresentation().setText(MetroBundle.message("ui.only-exceeding.action"));
        event.getPresentation().setDescription(MetroBundle.message("ui.only-exceeding.hint"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public boolean isSelected(@NotNull final AnActionEvent event) {
        return view.isShowOnlyWarnings();
    }

    @Override
    public void setSelected(@NotNull final AnActionEvent event, final boolean b) {
        view.setShowOnlyWarnings(b);
    }
}
