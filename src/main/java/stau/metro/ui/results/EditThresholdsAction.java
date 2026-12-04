package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.ui.profile.MetricsConfigurationDialog;
import stau.metro.ui.thresholds.ThresholdDialog;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Edit Thresholds: edits, in the profile of the results, the thresholds of the metrics of the tab selected. Not
/// available on the Summary, for a built-in profile (which is read-only) or when the profile was deleted.
class EditThresholdsAction extends DumbAwareAction {

    private final MetricsView view;

    EditThresholdsAction(final MetricsView view) {
        super(MetroBundle.messagePointer("ui.thresholds.edit-action"),
                MetroBundle.messagePointer("ui.thresholds.edit-hint"),
                AllIcons.General.Settings);
        this.view = view;
    }

    @Override
    @NotNull
    public ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull final AnActionEvent event) {
        final Presentation presentation = event.getPresentation();
        final MetricsProfile profile = view.getCurrentProfile();
        if (view.isSummarySelected()) {
            disable(presentation, MetroBundle.message("summary.edit.thresholds.disabled"));
        } else if (profile.isPrebuilt()) {
            disable(presentation, MetroBundle.message("edit.thresholds.prebuilt"));
        } else if (!MetricsProfileRepository.getInstance().isStored(profile)) {
            disable(presentation, MetroBundle.message("edit.thresholds.profile.deleted", profile.getName()));
        } else {
            presentation.setEnabled(true);
            presentation.setDescription(MetroBundle.message("ui.thresholds.edit-hint"));
        }
    }

    private static void disable(final Presentation presentation, final String reason) {
        presentation.setEnabled(false);
        presentation.setDescription(reason);
    }

    @Override
    public void actionPerformed(@NotNull final AnActionEvent event) {
        final Project project = event.getProject();
        final MetricLevel level = view.getSelectedLevel();
        if (project == null || level == null) {
            return;
        }
        final MetricTableModel model =
                (MetricTableModel) view.getMetricsDisplay().getTable(level).getModel();
        final MetricsProfile profile = view.getCurrentProfile();
        // The dialog edits copies: what is cancelled leaves the profile as it was
        final List<MetricInstance> edited = new ArrayList<>();
        for (MetricInstance instance : model.getMetricInstances()) {
            edited.add(new MetricInstance(instance));
        }
        final ThresholdDialog dialog = createDialog(project, profile, edited, model);
        if (dialog.showAndGet()) {
            applyEdits(project, profile, dialog.editedMetrics());
        }
    }

    // The dialog shows the values of the metrics in the whole run of the level, not only in the rows the table shows
    // (the filter of "only warnings" would leave out those under the thresholds, the ones a new threshold is chosen
    // among). It also takes copies of the other metrics of the profile, which it does not list but resets with the
    // rest.
    ThresholdDialog createDialog(@NotNull final Project project, @NotNull final MetricsProfile profile,
                                 @NotNull final List<MetricInstance> edited, @NotNull final MetricTableModel model) {
        final List<MetricInstance> others = new ArrayList<>();
        for (MetricInstance instance : profile.getMetricInstances()) {
            if (!edited.contains(instance)) {
                others.add(new MetricInstance(instance));
            }
        }
        return new ThresholdDialog(project, profile.getName(), edited, model.getScopeResults(), others);
    }

    /// Puts the edited thresholds in the profile and saves it; the view refreshes when the profile is saved. If the
    /// profile cannot be saved it stays as it was, and the reason is shown.
    void applyEdits(@NotNull final Project project, @NotNull final MetricsProfile profile,
                    @NotNull final List<MetricInstance> edited) {
        final List<MetricInstance> live = new ArrayList<>();
        final List<MetricInstance> before = new ArrayList<>();
        for (MetricInstance instance : edited) {
            final MetricInstance inProfile = profile.getMetricInstance(instance.getMetric());
            if (inProfile != null) {
                live.add(inProfile);
                before.add(new MetricInstance(inProfile));
                inProfile.copyFrom(instance);
            }
        }
        try {
            MetricsProfileRepository.persistProfile(profile);
        } catch (IOException e) {
            for (int i = 0; i < live.size(); i++) {
                live.get(i).copyFrom(before.get(i));
            }
            Messages.showErrorDialog(project, MetricsConfigurationDialog.saveFailureMessage(profile.getName(), e),
                    MetroBundle.message("ui.thresholds.edit-action"));
        }
    }
}
