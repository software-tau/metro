package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareToggleAction;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// The toolbar toggle of one results view that shows the values the acceptances of the project cover, which the
/// Summary and "only the rows beyond a threshold" hide otherwise. Off in each new view.
class ToggleShowAcceptedAction extends DumbAwareToggleAction implements TooltipDescriptionProvider {

    private final MetricsView view;

    ToggleShowAcceptedAction(@NotNull final MetricsView view) {
        super();
        getTemplatePresentation().setIcon(AllIcons.Actions.Show);
        this.view = view;
    }

    // The texts follow the language of the plugin, which can change while the view stays open
    @Override
    public void update(@NotNull final AnActionEvent event) {
        super.update(event);
        event.getPresentation().setText(MetroBundle.message("baseline.show-accepted.action"));
        event.getPresentation().setDescription(MetroBundle.message("baseline.show-accepted.hint"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public boolean isSelected(@NotNull final AnActionEvent event) {
        return view.isShowAccepted();
    }

    @Override
    public void setSelected(@NotNull final AnActionEvent event, final boolean selected) {
        view.setShowAccepted(selected);
    }
}
