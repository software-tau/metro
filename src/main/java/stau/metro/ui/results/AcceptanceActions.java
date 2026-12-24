package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.util.Ref;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.psi.PsiDocumentManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.AcceptanceReason;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Crossing;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.ProjectRowKeys;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/// Accept... and Remove Acceptance in the context menus of the results, for the hot spots of the Summary and the cells
/// of the tables: they change the acceptances of the project ([ProjectBaseline]), which every results view of the
/// project follows ([stau.metro.baseline.BaselineListener]).
///
/// A run of part of the project may name an element otherwise than one of the whole project, which is what the
/// acceptances are matched with: what is accepted in it is written under the key of the whole project
/// ([#withProjectKeys]), and what is removed is every acceptance that applies to the element
/// ([MetricsRun#possibleKeys]).
final class AcceptanceActions {

    private final Project project;
    private final Supplier<@Nullable MetricsRun> shownRun;

    /// @param shownRun the run that the results show, asked in the EDT when a menu opens
    AcceptanceActions(@NotNull Project project, @NotNull Supplier<@Nullable MetricsRun> shownRun) {
        this.project = project;
        this.shownRun = shownRun;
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
        final MetricsRun run = shownRun.get();
        final List<Acceptance.Key> removable = new ArrayList<>();
        final Acceptances current = acceptances();
        for (Metric metric : metrics) {
            for (Acceptance.Key key : keysOf(run, metric, element)) {
                if (current.get(key) != null) {
                    removable.add(key);
                }
            }
        }
        return List.of(new AcceptAction(name, run, element, crossings), new RemoveAcceptanceAction(removable));
    }

    // What the metric of the element may be accepted under, its own key in the run first
    private static List<Acceptance.Key> keysOf(@Nullable MetricsRun run, Metric metric, String element) {
        final List<String> keys = run == null ? List.of(element) : run.possibleKeys(metric.getLevel(), element);
        return keys.stream().map(key -> Acceptance.Key.of(metric, key)).toList();
    }

    /// Accepts values of a run under the keys that a run of the whole project gives their elements
    /// ([ProjectRowKeys#ofRows]). In the EDT.
    ///
    /// For a run of part of the project it looks for the other elements of each name in the index and the code, under a
    /// modal progress; if the user cancels it, nothing is accepted. While the IDE indexes it says so and does all that
    /// when indexing ends, which it would not under a modal progress. For a run of the whole project, or one whose
    /// elements are not known (a snapshot), there is nothing to look for: the values are accepted at once.
    ///
    /// @param rows   the keys of the rows whose values are accepted, by level
    /// @param accept accepts them, given by level the key of each row that has another one in the project
    static void withProjectKeys(@NotNull Project project, @NotNull MetricsRun run,
                                @NotNull Map<MetricLevel, ? extends Collection<String>> rows,
                                @NotNull Consumer<Map<MetricLevel, Map<String, String>>> accept) {
        if (run.hasKeysOfProject() || rows.entrySet().stream().noneMatch(ofLevel -> hasElements(run, ofLevel))) {
            accept.accept(Map.of());
            return;
        }
        final DumbService dumbService = DumbService.getInstance(project);
        if (dumbService.isDumb()) {
            ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO,
                    MetroBundle.message("baseline.accept.indexing"));
            dumbService.runWhenSmart(() -> withProjectKeys(project, run, rows, accept));
            return;
        }
        PsiDocumentManager.getInstance(project).commitAllDocuments();
        final Ref<Map<MetricLevel, Map<String, String>>> keys = Ref.create(Map.of());
        final boolean completed = ProgressManager.getInstance().runProcessWithProgressSynchronously(
                () -> keys.set(ProjectRowKeys.ofRows(project, run, rows)),
                MetroBundle.message("inspection.threshold.accept.progress"), true, project);
        if (completed) {
            accept.accept(keys.get());
        }
    }

    private static boolean hasElements(MetricsRun run, Map.Entry<MetricLevel, ? extends Collection<String>> rows) {
        final MetricsResult results = run.getResults(rows.getKey());
        return !rows.getKey().isAggregate()
                && rows.getValue().stream().anyMatch(row -> results.getElementPointerForMeasuredObject(row) != null);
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

    // Disabled too when the file of the acceptances is kept as it is, which the description says
    private void updateItem(@NotNull AnActionEvent event, boolean hasSomethingToDo,
                            @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String hint) {
        final boolean writable = ProjectBaseline.isWritable(project);
        event.getPresentation().setEnabled(hasSomethingToDo && writable);
        event.getPresentation().setDescription(writable ? MetroBundle.message(hint) : ProjectBaseline.readOnlyText());
    }

    private final class AcceptAction extends DumbAwareAction {

        private final String name;
        private final @Nullable MetricsRun run;
        private final String element;
        private final List<Crossing> crossings;

        AcceptAction(@NotNull String name, @Nullable MetricsRun run, @NotNull String element,
                     @NotNull List<Crossing> crossings) {
            super(MetroBundle.message("baseline.accept.action"), MetroBundle.message("baseline.accept.hint"), null);
            this.name = name;
            this.run = run;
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
            final String reason = AcceptanceReason.ask(project, name,
                    AcceptanceReason.sharedBy(acceptances(), crossings.stream().map(this::acceptedAs).toList()));
            if (reason == null) {   // cancelled
                return;
            }
            // the crossings of an element are of the metrics of its level
            final MetricLevel level = crossings.getFirst().metric().getLevel();
            if (run == null) {
                accept(element, reason);
            } else {
                withProjectKeys(project, run, Map.of(level, List.of(element)), projectKeys ->
                        accept(projectKeys.getOrDefault(level, Map.of()).getOrDefault(element, element), reason));
            }
        }

        // Accepts the values under the key, in place of what they were accepted as under any key of the element
        private void accept(String key, String reason) {
            ProjectBaseline.getInstance(project).accept(
                    crossings.stream().map(crossing -> new Acceptance(crossing.metric(), key, crossing.value(),
                            reason)).toList(),
                    crossings.stream().flatMap(crossing -> keysOf(run, crossing.metric(), element).stream())
                            .toList());
        }

        // The key of the acceptance that the value has, or its own if it has none
        private Acceptance.Key acceptedAs(Crossing crossing) {
            final List<Acceptance.Key> keys = keysOf(run, crossing.metric(), element);
            final Acceptance acceptance = acceptances().find(crossing.metric(),
                    keys.stream().map(Acceptance.Key::element).toList(), crossing.value(), crossing.limit());
            return acceptance == null ? keys.getFirst() : acceptance.key();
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
