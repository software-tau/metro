package stau.metro.ui.results;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowId;
import com.intellij.openapi.wm.ToolWindowManager;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.projectview.HotSpotMarks;
import stau.metro.run.MetricsRun;
import stau.metro.settings.StauMetroConfig;

import java.util.List;

/// The banner above the hot spots of the first runs of a project: many hot spots are usual then, and it says how to
/// start with them. It is for the runs of a project or a part of it, not of the changed files, without a comparison,
/// while the project accepts fewer hot spots than it still reports. A baseline ends it, and closing it ends it for good.
/// The other links only look at the hot spots, so it stays for the baseline that may come after them.
final class FirstSteps {

    /// From how many hot spots on. Three times the worst ones that its first link leaves: fewer are a list to read
    /// from the top, for which nobody needs a way to start.
    static final int MANY_HOT_SPOTS = 3 * HotSpotFilter.WORST_COUNT;

    private static final String DONE_PROPERTY = "stau.metro.first.steps.done";

    private final MetricsView view;
    private final Project project;
    private final CreateBaselineAction createBaseline;

    FirstSteps(@NotNull MetricsView view, @NotNull Project project) {
        this.view = view;
        this.project = project;
        createBaseline = new CreateBaselineAction(view, project);
    }

    /// @param banner    says how to start with the hot spots of the report, or nothing when it is not for them
    /// @param showWorst leaves only the worst hot spots in the Summary
    /// @param changed   asks for the banner again, when it has another link to offer
    /// @param closed    follows the banner when it is closed
    void show(@NotNull NoticeStrip banner, @NotNull HotSpotReport report, @NotNull Runnable showWorst,
              @NotNull Runnable changed, @NotNull Runnable closed) {
        if (!isFor(report)) {
            banner.beSilent();
            return;
        }
        banner.removeLinks();
        banner.addLink(showWorst).setText(MetroBundle.message("summary.first.steps.worst",
                NumberTexts.formatCount(HotSpotFilter.WORST_COUNT)));
        if (ProjectBaseline.isWritable(project)) {
            banner.addLink(() -> ActionManager.getInstance().tryToExecute(createBaseline, null,
                    view.getMetricsDisplay().getComponent(), ActionPlaces.TOOLWINDOW_CONTENT, true))
                    .setText(MetroBundle.message("summary.first.steps.baseline"));
        }
        if (!StauMetroConfig.getInstance().isMarkHotSpotsInProjectView()) {
            banner.addLink(() -> {
                markInProjectView();
                changed.run();
            }).setText(MetroBundle.message("summary.first.steps.mark"));
        }
        // Not with Esc, which goes back to the editor here as in every tool window: it closed the banner for good
        banner.setClose(() -> {
            PropertiesComponent.getInstance(project).setValue(DONE_PROPERTY, true);
            closed.run();
        });
        banner.say(false, List.of(MetroBundle.message("summary.first.steps")));
    }

    private boolean isFor(HotSpotReport report) {
        final MetricsRun run = view.getCurrentRun();
        return !report.hasSnapshot()
                && run != null && !run.isPartial()
                && !PropertiesComponent.getInstance(project).getBoolean(DONE_PROPERTY)
                && notAccepted(report) > Math.max(MANY_HOT_SPOTS - 1, report.acceptedCount());
    }

    // One value accepted is not a baseline: the steps are still the first ones while the project accepts less than it
    // reports
    private static int notAccepted(HotSpotReport report) {
        return report.hotSpots().size() - (report.acceptedShown() ? report.acceptedCount() : 0);
    }

    // The marks are those of the run shown, and the Project view comes to the sight, without the focus
    private void markInProjectView() {
        StauMetroConfig.getInstance().setMarkHotSpotsInProjectView(true);
        HotSpotMarks.optionChangedInOpenProjects(MetricsView::newestRunIn);
        final ToolWindow projectView = ToolWindowManager.getInstance(project).getToolWindow(ToolWindowId.PROJECT_VIEW);
        if (projectView != null) {
            projectView.show(null);
        }
    }
}
