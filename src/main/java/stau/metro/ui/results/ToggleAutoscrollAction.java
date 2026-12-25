package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareToggleAction;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.StauMetroConfig;

/// The toolbar toggle of autoscroll to source, which the settings remember.
class ToggleAutoscrollAction extends DumbAwareToggleAction implements TooltipDescriptionProvider {

    ToggleAutoscrollAction() {
        super();
        getTemplatePresentation().setIcon(AllIcons.General.AutoscrollToSource);
    }

    // The texts follow the language of the plugin, which can change while the view stays open
    @Override
    public void update(@NotNull final AnActionEvent event) {
        super.update(event);
        event.getPresentation().setText(MetroBundle.message("ui.autoscroll.action"));
        event.getPresentation().setDescription(MetroBundle.message("ui.autoscroll.hint"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public boolean isSelected(@NotNull final AnActionEvent event) {
        return StauMetroConfig.getInstance().isAutoscroll();
    }

    @Override
    public void setSelected(@NotNull final AnActionEvent event, final boolean b) {
        StauMetroConfig.getInstance().setAutoscroll(b);
    }
}
