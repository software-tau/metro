package stau.metro.breakdown;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import java.util.List;

/// The Show What Adds Up items of the menus of the results: none for a value without a detail.
public final class BreakdownItems {

    private BreakdownItems() {
    }

    /// The item of a cell of the table of a level.
    ///
    /// @param request the value of the cell; `null` if there is nothing to show of it
    public static @NotNull List<AnAction> ofCell(@Nullable BreakdownRequest request) {
        return request == null ? List.of() : List.of(new Item(MetroBundle.message("breakdown.action"), request));
    }

    /// The item of a hot spot: of the metric that it is for, or a submenu if several of its values have a detail.
    ///
    /// @param requests those of its values that have one
    public static @NotNull List<AnAction> ofHotSpot(@NotNull List<BreakdownRequest> requests) {
        if (requests.size() == 1) {
            return List.of(new Item(MetroBundle.message("breakdown.action.metric",
                    requests.getFirst().metric().getDisplayName()), requests.getFirst()));
        }
        if (requests.isEmpty()) {
            return List.of();
        }
        final DefaultActionGroup metrics = new DefaultActionGroup();
        metrics.setPopup(true);
        metrics.getTemplatePresentation().setText(MetroBundle.message("breakdown.action"));
        for (final BreakdownRequest request : requests) {
            metrics.add(new Item(request.metric().getDisplayName(), request));
        }
        return List.of(metrics);
    }

    // It opens the popup next to the selected row
    private static final class Item extends DumbAwareAction {

        private final BreakdownRequest request;

        Item(@Nls String text, BreakdownRequest request) {
            super();
            this.request = request;
            // The names of metrics are not mnemonics
            getTemplatePresentation().setText(text, false);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.BGT;
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            if (e.getProject() != null) {
                BreakdownPopup.show(e.getProject(), request,
                        JBPopupFactory.getInstance().guessBestPopupLocation(e.getDataContext()));
            }
        }
    }
}
