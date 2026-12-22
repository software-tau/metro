package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.hotspots.Crossing;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/// Accept... and Remove Acceptance in the context menus of the results, for the hot spots of the Summary and the cells
/// of the tables: they change the acceptances of the project ([ProjectBaseline]), which every results view of the
/// project follows ([stau.metro.baseline.BaselineListener]).
final class AcceptanceActions {

    private final Project project;

    AcceptanceActions(@NotNull Project project) {
        this.project = project;
    }

    /// @return whether the project can hold acceptances; without it the menus have no such items
    boolean isAvailable() {
        return ProjectBaseline.isAvailable(project);
    }

    @NotNull Acceptances acceptances() {
        return ProjectBaseline.acceptancesOf(project);
    }

    /// The items of a menu for one element: Accept... accepts the crossings at their values, with a reason asked for;
    /// Remove Acceptance removes the acceptances of the metrics given. Each is disabled when it has nothing to do.
    ///
    /// @param name      the element as the user sees it, for the dialog
    /// @param element   the key of the row of the element
    /// @param crossings the values of the element beyond a threshold that Accept... accepts
    /// @param metrics   the metrics whose acceptances of the element Remove Acceptance removes
    @NotNull List<AnAction> items(@NotNull String name, @NotNull String element,
                                  @NotNull List<Crossing> crossings, @NotNull Collection<Metric> metrics) {
        final List<Acceptance.Key> removable = new ArrayList<>();
        final Acceptances current = acceptances();
        for (Metric metric : metrics) {
            if (current.get(metric, element) != null) {
                removable.add(Acceptance.Key.of(metric, element));
            }
        }
        return List.of(new AcceptAction(name, element, crossings), new RemoveAcceptanceAction(removable));
    }

    /// Accepts the crossings of the element at their values.
    ///
    /// @param reason why, or null
    void accept(@NotNull String element, @NotNull List<Crossing> crossings, @Nullable String reason) {
        final List<Acceptance> accepted = crossings.stream()
                .map(crossing -> new Acceptance(crossing.metric(), element, crossing.value(), reason)).toList();
        ProjectBaseline.getInstance(project).accept(accepted);
    }

    void remove(@NotNull Collection<Acceptance.Key> keys) {
        ProjectBaseline.getInstance(project).remove(keys);
    }

    /// The values of an element beyond a threshold, judged by the one warning rule with the thresholds of the metrics
    /// of a table, as its cells are painted.
    ///
    /// @param instances the metrics of the table, with the thresholds of the profile shown
    static @NotNull List<Crossing> crossings(@NotNull MetricsResult results, @NotNull String element,
                                             @NotNull Collection<MetricInstance> instances) {
        final List<Crossing> crossings = new ArrayList<>();
        for (MetricInstance instance : instances) {
            final Metric metric = instance.getMetric();
            final Double value = results.getValueForMetric(metric, element);
            final Assessment assessment = ThresholdResolver.assess(ThresholdResolver.warningLimits(instance), value);
            if (assessment.severity().isProblem()) {
                final double v = Objects.requireNonNull(value);
                final Limit crossed = Objects.requireNonNull(assessment.crossed());
                crossings.add(new Crossing(metric, v, crossed, assessment.severity(), Crossing.excess(v, crossed)));
            }
        }
        return crossings;
    }

    /// The reason the acceptances of the crossings share, to offer it again; null when they have none or differ.
    private @Nullable String currentReason(@NotNull String element, @NotNull List<Crossing> crossings) {
        final Acceptances current = acceptances();
        String reason = null;
        for (Crossing crossing : crossings) {
            final Acceptance acceptance = current.get(crossing.metric(), element);
            final String each = acceptance == null ? null : acceptance.reason();
            if (each == null || reason != null && !reason.equals(each)) {
                return null;
            }
            reason = each;
        }
        return reason;
    }

    // Disabled too when the file of the acceptances is kept as it is, which the description says
    private void updateItem(@NotNull AnActionEvent event, boolean hasSomethingToDo,
                            @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String hint) {
        final boolean writable = ProjectBaseline.isWritable(project);
        event.getPresentation().setEnabled(hasSomethingToDo && writable);
        event.getPresentation().setDescription(writable ? MetroBundle.message(hint) : ProjectBaseline.readOnlyText());
    }

    private final class AcceptAction extends DumbAwareAction {

        private final String name;
        private final String element;
        private final List<Crossing> crossings;

        AcceptAction(@NotNull String name, @NotNull String element, @NotNull List<Crossing> crossings) {
            super(MetroBundle.message("baseline.accept.action"), MetroBundle.message("baseline.accept.hint"), null);
            this.name = name;
            this.element = element;
            this.crossings = List.copyOf(crossings);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void update(@NotNull AnActionEvent event) {
            updateItem(event, !crossings.isEmpty(), "baseline.accept.hint");
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent event) {
            if (crossings.isEmpty()) {
                return;
            }
            final @Nls String prompt = MetroBundle.message("baseline.accept.prompt", name);
            final String reason = Messages.showInputDialog(project, prompt,
                    MetroBundle.message("baseline.accept.title"), null, currentReason(element, crossings), null);
            if (reason != null) {   // null: cancelled
                accept(element, crossings, reason);
            }
        }
    }

    private final class RemoveAcceptanceAction extends DumbAwareAction {

        private final List<Acceptance.Key> keys;

        RemoveAcceptanceAction(@NotNull List<Acceptance.Key> keys) {
            super(MetroBundle.message("baseline.remove.action"), MetroBundle.message("baseline.remove.hint"), null);
            this.keys = List.copyOf(keys);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void update(@NotNull AnActionEvent event) {
            updateItem(event, !keys.isEmpty(), "baseline.remove.hint");
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent event) {
            if (!keys.isEmpty()) {
                remove(keys);
            }
        }
    }
}
