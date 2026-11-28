package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareToggleAction;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.StauMetroConfig;

/// The toolbar toggle of autoscroll to source, which the settings remember.
class ToggleAutoscrollAction extends DumbAwareToggleAction {

    ToggleAutoscrollAction() {
        super(MetroBundle.message("ui.autoscroll.action"),
                MetroBundle.message("ui.autoscroll.hint"),
                AllIcons.General.AutoscrollToSource);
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
