package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.action.LastCalculation;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpot;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.profile.MetricsConfigurationDialog;
import stau.metro.ui.profile.ProfileListCellRenderer;
import stau.metro.ui.profile.ProfileNameValidator;
import stau.metro.ui.thresholds.ThresholdDialog;

import javax.swing.JTable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/// Edit Thresholds: edits, in the profile of the results, the thresholds of the metrics of the tab selected; on the
/// Summary, those of the level of the hot spot selected. A built-in profile is read-only: its thresholds are edited in
/// a copy, which is saved when they are accepted and which the results use from then on. Not available when the profile
/// was deleted.
class EditThresholdsAction extends DumbAwareAction implements TooltipDescriptionProvider {

    private final MetricsView view;

    // The table whose metrics the dialog lists, and the metric it opens with, if not the first one
    private record Target(@NotNull MetricTableModel model, @Nullable Metric metric) {
    }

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
        if (profile == null || target() == null) {
            disable(presentation, MetroBundle.message("edit.thresholds.no.metrics"));
        } else if (profile.isPrebuilt()) {
            presentation.setEnabled(true);
            presentation.setDescription(MetroBundle.message("edit.thresholds.prebuilt"));
        } else if (!MetricsProfileRepository.getInstance().isStored(profile)) {
            // the tooltip reads it as HTML
            disable(presentation, MetroBundle.message("edit.thresholds.profile.deleted",
                    StringUtil.escapeXmlEntities(profile.getName())));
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
        final Target target = target();
        if (project == null || target == null) {
            return;
        }
        final MetricTableModel model = target.model();
        final MetricsProfile shown = view.getCurrentProfile();
        final MetricsProfile profile = shown.isPrebuilt() ? askForCopy(project, shown) : shown;
        if (profile == null) {
            return;
        }
        // The dialog edits copies: what is cancelled leaves the profile as it was
        final List<MetricInstance> edited = new ArrayList<>();
        for (MetricInstance instance : model.getMetricInstances()) {
            edited.add(new MetricInstance(instance));
        }
        final ThresholdDialog dialog = createDialog(project, profile, edited, model);
        if (target.metric() != null) {
            dialog.selectMetric(target.metric());
        }
        dialog.show();
        if (dialog.isOK()) {
            if (shown.isPrebuilt()) {
                saveCopy(project, shown, profile, dialog.editedMetrics());
            } else {
                applyEdits(project, profile, dialog.editedMetrics());
            }
        }
    }

    // That of the tab selected. On the Summary, that of its selected hot spot, or of the first one, with the metric
    // that is worst in it; without hot spots, the first one with metrics. Null if there is none
    private @Nullable Target target() {
        final MetricLevel selected = view.getSelectedLevel();
        if (selected != null) {
            return target(selected, null);
        }
        final HotSpot hotSpot = view.hasHotSpots() ? selectedHotSpot() : null;
        final Target ofHotSpot = hotSpot == null ? null : target(hotSpot.level(), hotSpot.mostExceeded().metric());
        return ofHotSpot != null ? ofHotSpot : Arrays.stream(MetricLevel.values()).map(level -> target(level, null))
                .filter(target -> target != null && target.model().getMetricInstances().length > 0)
                .findFirst().orElse(null);
    }

    private @Nullable Target target(final MetricLevel level, final @Nullable Metric metric) {
        return view.getMetricsDisplay().getTable(level).getModel() instanceof MetricTableModel model
                ? new Target(model, metric) : null;
    }

    // A class that is listed only for its methods stands for the worst of them
    private @Nullable HotSpot selectedHotSpot() {
        final JTable table = view.getMetricsDisplay().getSummaryPanel().hotSpotTable();
        final int row = Math.max(0, table.getSelectedRow());
        if (!(table.getModel() instanceof HotSpotTableModel model) || row >= model.getRowCount()) {
            return null;
        }
        final HotSpot hotSpot = model.hotSpotAt(row);
        return hotSpot != null ? hotSpot : model.shownAt(row);
    }

    // Says that a copy is needed and asks for its name. The copy is not saved until its thresholds are accepted; null
    // if the user cancels
    private static @Nullable MetricsProfile askForCopy(final Project project, final MetricsProfile prebuilt) {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final String name = Messages.showInputDialog(project,
                MetroBundle.message("edit.thresholds.copy.message", prebuilt.getName()),
                MetroBundle.message("edit.thresholds.copy.title"), Messages.getQuestionIcon(),
                repository.generateCopyName(prebuilt.getName(), null), new ProfileNameValidator(repository));
        if (name == null) {
            return null;
        }
        final MetricsProfile copy = new MetricsProfile(prebuilt);
        copy.setPrebuiltId(null);
        copy.setName(name);
        return copy;
    }

    /// Saves the copy of a built-in profile with the edited thresholds, and selects it, so the editor uses it. The
    /// results shown pass to it, with the layout of their tables, and so does Repeat Last Calculation if it was to
    /// use the built-in profile. In the history the run shown passes to the copy too, so that the next run of the copy
    /// has a previous one; the earlier runs stay with the built-in profile. If the copy cannot be saved, everything
    /// stays as it was and the reason is shown.
    void saveCopy(@NotNull final Project project, @NotNull final MetricsProfile prebuilt,
                  @NotNull final MetricsProfile copy, @NotNull final List<MetricInstance> edited) {
        for (MetricInstance instance : edited) {
            final MetricInstance inCopy = copy.getMetricInstance(instance.getMetric());
            if (inCopy != null) {
                inCopy.copyFrom(instance);
            }
        }
        final MetricsProfile saved;
        try {
            saved = MetricsProfileRepository.getInstance().duplicateProfile(copy, copy.getName());
        } catch (IOException | IllegalArgumentException e) {
            Messages.showErrorDialog(project, Objects.toString(e.getMessage(), e.toString()),
                    MetroBundle.message("ui.profile.create-failed-title"));
            return;
        }
        StauMetroConfig.getInstance().copyDisplaySpecification(prebuilt, saved);
        final LastCalculation calculations = LastCalculation.getInstance(project);
        final LastCalculation.Request last = calculations.get();
        if (last != null && last.profile().equals(prebuilt)) {
            calculations.remember(last.scope(), saved);
        }
        final MetricsRun shown = view.getCurrentRun();
        view.useProfile(saved);
        RunHistory.getInstance(project).changeProfileInBackground(shown, view.getCurrentRun());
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
        return new ThresholdDialog(project, ProfileListCellRenderer.nameAndKind(profile), edited,
                model.getScopeResults(), others);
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
