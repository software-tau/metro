package stau.metro.breakdown;

import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.MetricValueFormat;

/// The popup with the dependency cycles that a value counts: one cycle of the element, each of its steps with the code
/// that makes it, and the other elements of the group.
public final class CyclePopup {

    private CyclePopup() {
    }

    /// Shows the popup below the point once the code of the cycle is read, in the background; while the IDE is indexing,
    /// a balloon at the point says it. To be called in the EDT.
    public static void show(@NotNull Project project, @NotNull CycleRequest request, @NotNull RelativePoint where) {
        if (DumbService.isDumb(project)) {
            BreakdownPopup.sayIndexing(where);
            return;
        }
        ReadAction.nonBlocking(() -> CycleView.read(project, request, null))
                // it expires with the project too
                .inSmartMode(project)
                .withDocumentsCommitted(project)
                // a second click before the popup opens does not open another
                .coalesceBy(CyclePopup.class, project)
                .finishOnUiThread(ModalityState.defaultModalityState(), view -> open(project, view, where))
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    private static void open(Project project, CycleView view, RelativePoint where) {
        final CycleRequest request = view.request();
        DetailTreePanel.open(project, MetroBundle.message("breakdown.title", request.metric().getDisplayName(),
                MetricValueFormat.format(request.metric(), request.value())), where,
                window -> new CyclePanel(project, view, window));
    }
}
