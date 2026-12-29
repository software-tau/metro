package stau.metro.breakdown;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import java.util.List;

/// The Show Dependency Cycle item of the menus of the results.
public final class CycleItems {

    private CycleItems() {
    }

    /// @param request the cycles of the row; `null` if it has none to show
    /// @return the item, or none
    public static @NotNull List<AnAction> of(@Nullable CycleRequest request) {
        return request == null ? List.of() : List.of(new Item(request));
    }

    // It opens the popup next to the selected row
    private static final class Item extends DumbAwareAction {

        private final CycleRequest request;

        Item(CycleRequest request) {
            super(MetroBundle.messagePointer("cycle.action"));
            this.request = request;
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.BGT;
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent e) {
            if (e.getProject() != null) {
                CyclePopup.show(e.getProject(), request,
                        JBPopupFactory.getInstance().guessBestPopupLocation(e.getDataContext()));
            }
        }
    }
}
