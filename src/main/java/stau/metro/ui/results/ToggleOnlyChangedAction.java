package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareToggleAction;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// The toolbar toggle of "only the rows that changed" of one results view, shown only while it compares its results.
class ToggleOnlyChangedAction extends DumbAwareToggleAction implements TooltipDescriptionProvider {

    private final MetricsView view;

    ToggleOnlyChangedAction(@NotNull final MetricsView view) {
        super();
        getTemplatePresentation().setIcon(AllIcons.Actions.ListChanges);
        this.view = view;
    }

    // The texts follow the language of the plugin, which can change while the view stays open
    @Override
    public void update(@NotNull final AnActionEvent event) {
        super.update(event);
        event.getPresentation().setText(MetroBundle.message("ui.only-changed.action"));
        event.getPresentation().setDescription(MetroBundle.message("ui.only-changed.hint"));
        event.getPresentation().setEnabledAndVisible(view.hasDiffOverlay());
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public boolean isSelected(@NotNull final AnActionEvent event) {
        return view.isShowOnlyChanged();
    }

    @Override
    public void setSelected(@NotNull final AnActionEvent event, final boolean b) {
        view.setShowOnlyChanged(b);
    }
}
