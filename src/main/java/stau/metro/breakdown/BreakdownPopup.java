package stau.metro.breakdown;

import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.Balloon;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.psi.PsiElement;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.LiteralText;

import java.util.Objects;

/// The popup with what a value comes from ([ValueDetail]). For one that is told in parts, a line for each part, that goes to
/// its code, and below them how to order them, to write them in the code and to read about the metric
/// ([BreakdownPanel]); for one that is told in groups, a tree with them ([GroupsPanel]).
public final class BreakdownPopup {

    private static final int BALLOON_FADEOUT_MS = 4000;

    private BreakdownPopup() {
    }

    /// What there is to show.
    ///
    /// @param detail  `null` if there is none, because the element is gone or has no value now
    /// @param problem why there is none; `null` if there is one
    record Found(@Nullable ValueDetail detail, @Nullable @Nls String problem) {
    }

    /// Shows the popup below the point once the parts are read, in the background. If there is nothing to show, because
    /// the element is gone, has no value now or the IDE is indexing, a balloon at the point says why. To be called in
    /// the EDT.
    public static void show(@NotNull Project project, @NotNull BreakdownRequest request, @NotNull RelativePoint where) {
        if (DumbService.isDumb(project)) {
            sayIndexing(where);
            return;
        }
        ReadAction.nonBlocking(() -> find(request))
                // it expires with the project too
                .inSmartMode(project)
                .withDocumentsCommitted(project)
                // a second click before the popup opens does not open another
                .coalesceBy(BreakdownPopup.class, project)
                .finishOnUiThread(ModalityState.defaultModalityState(), found -> open(project, request, found, where))
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    /// The detail that the request asks for. To be called inside a read action, off the EDT.
    static @NotNull Found find(@NotNull BreakdownRequest request) {
        if (!(request.element().get() instanceof PsiElement element) || !element.isValid()) {
            return new Found(null, MetroBundle.message("ui.code.missing"));
        }
        final ValueDetail detail = request.detailOf(element);
        return new Found(detail, detail != null
                ? null : MetroBundle.message("breakdown.no-value", request.metric().getDisplayName()));
    }

    private static void open(Project project, BreakdownRequest request, Found found, RelativePoint where) {
        switch (found.detail()) {
            case null -> say(Objects.requireNonNull(found.problem()), where);
            case MetricGroups groups -> DetailTreePanel.open(project, MetroBundle.message("breakdown.title",
                            request.metric().getDisplayName(),
                            MetricValueFormat.format(request.metric(), (double) groups.value())), where,
                    window -> new GroupsPanel(project, groups, request, window));
            case MetricBreakdown breakdown -> open(project, request, breakdown, where);
        }
    }

    private static void open(Project project, BreakdownRequest request, MetricBreakdown breakdown, RelativePoint where) {
        BreakdownMarks.getInstance(project).hideThoseOfOthers(breakdown);
        final JBPopup[] popup = {null};
        final BreakdownPanel panel = new BreakdownPanel(project, breakdown, request, () -> popup[0].cancel());
        popup[0] = JBPopupFactory.getInstance().createComponentPopupBuilder(panel, panel.parts())
                .setTitle(MetroBundle.message("breakdown.title", request.metric().getDisplayName(),
                        BreakdownPanel.valueOf(breakdown)))
                .setProject(project)
                .setRequestFocus(true)
                .setMovable(true)
                .setResizable(true)
                .createPopup();
        popup[0].show(where);
    }

    /// Says at the point that what adds up to a value can be seen when the IDE ends indexing. To be called in the EDT.
    public static void sayIndexing(@NotNull RelativePoint where) {
        say(MetroBundle.message("ui.rerun.indexing"), where);
    }

    /// A balloon at the point, which goes away by itself.
    static void say(@NotNull @Nls String text, @NotNull RelativePoint where) {
        JBPopupFactory.getInstance().createHtmlTextBalloonBuilder(LiteralText.html(text), MessageType.WARNING, null)
                .setFadeoutTime(BALLOON_FADEOUT_MS)
                .createBalloon()
                .show(where, Balloon.Position.above);
    }
}
