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
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.run.ProjectRowKeys;
import stau.metro.sharing.SharedFilesCheck;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/// Accept... and Remove Acceptance in the context menus of the results, for the hot spots of the Summary and the cells
/// of the tables, and Accept with Its Methods... for the classes of the Summary: they change the acceptances of the
/// project ([ProjectBaseline]), which every results view of the project follows
/// ([stau.metro.baseline.BaselineListener]).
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
        final List<ElementValues> values = crossings.isEmpty() ? List.of()
                : List.of(new ElementValues(element, List.copyOf(crossings)));
        return List.of(new AcceptAction("baseline.accept.action", "baseline.accept.hint", run, values,
                reason -> AcceptanceReason.ask(project, name, namesOf(crossings), reason)),
                new RemoveAcceptanceAction(removable));
    }

    /// The item of the menu for a class and its methods: Accept with Its Methods... accepts in one change, with one
    /// reason asked for, their values beyond a threshold. Those that an acceptance covers already stay as they are,
    /// with their own reason; the item is disabled when there are no others.
    ///
    /// @param name    the class as the user sees it, for the dialog
    /// @param own     the class when it is a hot spot itself, or `null`
    /// @param methods its methods that are hot spots
    @NotNull AnAction withMethods(@NotNull String name, @Nullable HotSpot own, @NotNull List<HotSpot> methods) {
        final List<Crossing> ofClass = own == null ? List.of() : notAccepted(own);
        final List<ElementValues> values = new ArrayList<>();
        if (own != null && !ofClass.isEmpty()) {
            values.add(new ElementValues(own.element(), ofClass));
        }
        final Map<String, List<String>> namesOfMethods = new LinkedHashMap<>();
        for (HotSpot method : methods) {
            final List<Crossing> ofMethod = notAccepted(method);
            if (!ofMethod.isEmpty()) {
                values.add(new ElementValues(method.element(), ofMethod));
                namesOfMethods.put(HotSpotGroups.nameIn(method.element(), name), namesOf(ofMethod));
            }
        }
        return new AcceptAction("baseline.accept.with-methods.action", "baseline.accept.with-methods.hint",
                shownRun.get(), values, reason -> AcceptanceReason.askWithMethods(project, name, namesOf(ofClass),
                namesOfMethods, reason));
    }

    private static List<Crossing> notAccepted(HotSpot hotSpot) {
        return hotSpot.crossings().stream().filter(crossing -> !hotSpot.isAccepted(crossing)).toList();
    }

    private static List<String> namesOf(List<Crossing> crossings) {
        return crossings.stream().map(crossing -> AcceptanceReason.nameOf(crossing.metric(), crossing.value()))
                .toList();
    }

    /// @return the acceptance of the metric of the crossing for the element, whether it covers the value or not; null
    ///         when it has none
    @Nullable Acceptance acceptanceOf(@NotNull String element, @NotNull Crossing crossing) {
        final MetricsRun run = shownRun.get();
        final Metric metric = crossing.metric();
        return acceptances().find(metric,
                run == null ? List.of(element) : run.possibleKeys(metric.getLevel(), element),
                crossing.value(), crossing.limit());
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
        event.getPresentation().setDescription(writable ? MetroBundle.message(hint)
                : ProjectBaseline.readOnlyText(project));
    }

    /// The values of an element beyond a threshold that an item accepts.
    ///
    /// @param element   the key of the row of the element
    /// @param crossings at least one
    private record ElementValues(@NotNull String element, @NotNull List<Crossing> crossings) {

        // the crossings of an element are of the metrics of its level
        @NotNull MetricLevel level() {
            return crossings.getFirst().metric().getLevel();
        }
    }

    private final class AcceptAction extends DumbAwareAction {

        private final @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String hint;
        private final @Nullable MetricsRun run;
        private final List<ElementValues> values;
        private final UnaryOperator<@Nullable String> askReason;

        /// @param askReason asks for the reason, given the one to offer, as [AcceptanceReason] does
        AcceptAction(@NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String text,
                     @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String hint,
                     @Nullable MetricsRun run, @NotNull List<ElementValues> values,
                     @NotNull UnaryOperator<@Nullable String> askReason) {
            super(MetroBundle.message(text), MetroBundle.message(hint), null);
            this.hint = hint;
            this.run = run;
            this.values = List.copyOf(values);
            this.askReason = askReason;
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void update(@NotNull AnActionEvent event) {
            updateItem(event, !values.isEmpty(), hint);
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent event) {
            if (values.isEmpty()) {
                return;
            }
            final String reason = askReason.apply(AcceptanceReason.sharedBy(acceptances(), values.stream()
                    .flatMap(each -> each.crossings().stream().map(crossing -> acceptedAs(each.element(), crossing)))
                    .toList()));
            if (reason == null) {   // cancelled
                return;
            }
            if (run == null) {
                accept(Map.of(), reason);
            } else {
                withProjectKeys(project, run, values.stream().collect(Collectors.groupingBy(ElementValues::level,
                                Collectors.mapping(ElementValues::element, Collectors.toList()))),
                        projectKeys -> accept(projectKeys, reason));
            }
        }

        // Accepts the values under the keys of the project, in place of what they were accepted as under any key of
        // their elements
        private void accept(Map<MetricLevel, Map<String, String>> projectKeys, String reason) {
            final List<Acceptance> accepted = new ArrayList<>();
            final List<Acceptance.Key> replaced = new ArrayList<>();
            for (ElementValues each : values) {
                final String element = each.element();
                final String key = projectKeys.getOrDefault(each.level(), Map.of()).getOrDefault(element, element);
                for (Crossing crossing : each.crossings()) {
                    accepted.add(new Acceptance(crossing.metric(), key, crossing.value(), reason));
                    replaced.addAll(keysOf(run, crossing.metric(), element));
                }
            }
            ProjectBaseline.getInstance(project).accept(accepted, replaced);
            SharedFilesCheck.getInstance(project).written(ProjectBaseline.FILE_NAME);
        }

        // The key of the acceptance that the value has, or its own if it has none
        private Acceptance.Key acceptedAs(String element, Crossing crossing) {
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
