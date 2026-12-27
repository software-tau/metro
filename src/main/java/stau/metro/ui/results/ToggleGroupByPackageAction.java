package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareToggleAction;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// The toggle of the view options that groups the hot spots of the Summary by package, which the settings remember.
class ToggleGroupByPackageAction extends DumbAwareToggleAction implements TooltipDescriptionProvider {

    private final MetricsView view;

    ToggleGroupByPackageAction(@NotNull final MetricsView view) {
        super();
        this.view = view;
    }

    // The texts follow the language of the plugin, which can change while the view stays open
    @Override
    public void update(@NotNull final AnActionEvent event) {
        super.update(event);
        event.getPresentation().setText(MetroBundle.message("summary.group.by-package.action"));
        ToolbarPopupGroup.describe(event.getPresentation(), MetroBundle.message("summary.group.by-package.hint"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public boolean isSelected(@NotNull final AnActionEvent event) {
        return view.isGroupByPackage();
    }

    @Override
    public void setSelected(@NotNull final AnActionEvent event, final boolean selected) {
        view.setGroupByPackage(selected);
    }
}
