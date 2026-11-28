package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareToggleAction;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// The toolbar toggle of "only the rows that exceed a threshold" of one results view.
class ToggleOnlyWarningsAction extends DumbAwareToggleAction {

    private final MetricsView view;

    ToggleOnlyWarningsAction(@NotNull final MetricsView view) {
        super(MetroBundle.message("ui.only-exceeding.action"),
                MetroBundle.message("ui.only-exceeding.hint"),
                AllIcons.General.Filter);
        this.view = view;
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
