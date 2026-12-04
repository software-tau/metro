package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.analysis.BaseAnalysisAction;
import com.intellij.analysis.BaseAnalysisActionDialog;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.profile.ProfileSelectionPanel;
import stau.metro.ui.results.MetricsView;

import javax.swing.*;

/// Calculate Metrics: asks for the scope, the profile and whether to show only the results beyond a threshold,
/// calculates the metrics of the selected profile and opens the results in the tool window. When there is nothing to
/// show, it says why instead.
public class ProjectMetricsAction extends BaseAnalysisAction {

    public ProjectMetricsAction() {
        super(MetroBundle.messagePointer("ui.action.calculate-metrics"), MetroBundle.messagePointer("ui.element.project"));
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        super.update(event);
        final Presentation presentation = event.getPresentation();
        presentation.setText(MetroBundle.message("action.StauMetro.CalculateMetrics.text"));
        presentation.setDescription(MetroBundle.message("action.StauMetro.CalculateMetrics.description"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    protected void analyze(@NotNull Project project, @NotNull AnalysisScope analysisScope) {
        final MetricsProfile profile = MetricsProfileRepository.getInstance().getSelectedProfile();
        if (profile == null) {
            return;
        }
        final boolean onlyWarnings = StauMetroConfig.getInstance().isShowOnlyWarnings();
        final MetricsRun run = new MetricsRun();
        new MetricsRunner(project, analysisScope) {

            @Override
            public void onFinish() {
                run.setOrigin(profile.getName(), analysisScope);
                if (!run.hasResults()) {
                    tell(project, noResultsMessage(run, profile));
                } else if (onlyWarnings && !run.hasWarnings(profile)) {
                    tell(project, MetroBundle.message("ui.run.nothing-exceeds"));
                } else {
                    new MetricsView(project).show(run, profile, analysisScope, onlyWarnings);
                }
            }
        }.execute(profile, run);
    }

    /// Why a run has no values to show: the profile blames itself only when no metric was calculated at all.
    @NotNull
    static String noResultsMessage(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        final var calculated = run.getCalculatedMetrics();
        return calculated != null && calculated.isEmpty()
                ? MetroBundle.message("profile.has.no.enabled.metrics", profile.getName())
                : MetroBundle.message("profile.metrics.got.no.values", profile.getName());
    }

    private static void tell(Project project, @Nls String message) {
        if (!project.isDisposed()) {
            ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO, message);
        }
    }

    // The profile, with its description and the button of the profiles dialog, and the filter of the results go in the
    // dialog of the scope
    @Override
    @Nullable
    protected JComponent getAdditionalActionSettings(@NotNull Project project, BaseAnalysisActionDialog dialog) {
        final JBCheckBox onlyWarnings = new JBCheckBox(
                UIUtil.removeMnemonic(MetroBundle.message("ui.scope.only-exceeding")),
                StauMetroConfig.getInstance().isShowOnlyWarnings());
        onlyWarnings.addActionListener(event ->
                StauMetroConfig.getInstance().setShowOnlyWarnings(onlyWarnings.isSelected()));
        return FormBuilder.createFormBuilder()
                .addComponent(new ProfileSelectionPanel(project))
                .addComponent(onlyWarnings)
                .getPanel();
    }
}
