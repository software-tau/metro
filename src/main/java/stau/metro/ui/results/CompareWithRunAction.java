package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.ui.SimpleListCellRenderer;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.hotspots.HotSpotTrend;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.run.LeftOut;
import stau.metro.run.MeasurementTexts;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunHistory;
import stau.metro.run.TimeStamp;

import javax.swing.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/// Choose a Run to Compare With...: lists the earlier runs of the history with the scope and the profile of the
/// results, the latest first, and compares them with the one chosen, as Compare with Previous Run.
///
/// Only the runs measured in the same way as the results are listed ([LeftOut#between]), as what changed since the
/// others may not be the code; the list says how many are not there and why. Compare with Previous Run compares with
/// whatever run is the previous one, and its notice says it when it was measured in another way.
final class CompareWithRunAction extends DumbAwareAction implements TooltipDescriptionProvider {

    private final MetricsView view;
    private final Project project;

    CompareWithRunAction(@NotNull MetricsView view, @NotNull Project project) {
        super(MetroBundle.messagePointer("ui.history.choose-action"),
                MetroBundle.messagePointer("ui.history.choose-hint"), AllIcons.Actions.ListFiles);
        this.view = view;
        this.project = project;
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    @Override
    public void update(@NotNull AnActionEvent event) {
        final MetricsRun current = view.getCurrentRun();
        final boolean dated = current != null && current.getTimestamp() != null;
        event.getPresentation().setEnabled(dated);
        ToolbarPopupGroup.describe(event.getPresentation(),
                MetroBundle.message(dated ? "ui.history.choose-hint" : "ui.history.compare-disabled"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final MetricsRun current = view.getCurrentRun();
        if (current != null) {
            new RunSearch(current).queue();
        }
    }

    /// The runs that the results can be compared with.
    ///
    /// @param runs    the latest first
    /// @param leftOut how many others of the scope and the profile there are, by why
    record Offer(@NotNull List<RunHistory.SavedRun> runs, @NotNull Map<LeftOut, Integer> leftOut) {

        /// Reads the root of the files of the history: off the EDT.
        static @NotNull Offer of(@NotNull RunHistory history, @NotNull MetricsRun current) {
            final TimeStamp timestamp = current.getTimestamp();
            if (timestamp == null) {
                return new Offer(List.of(), Map.of());
            }
            final Instant moment = RunHistory.momentOf(timestamp);
            final List<RunHistory.SavedRun> runs = new ArrayList<>();
            final Map<LeftOut, Integer> leftOut = new EnumMap<>(LeftOut.class);
            for (RunHistory.SavedRun saved : history.seriesOf(current).reversed()) {
                if (!saved.entry().moment().isBefore(moment)) {
                    continue;   // the run shown, and those made after it
                }
                final LeftOut why = LeftOut.between(current, saved.header());
                if (why == null) {
                    runs.add(saved);
                } else {
                    leftOut.merge(why, 1, Integer::sum);
                }
            }
            return new Offer(List.copyOf(runs), Map.copyOf(leftOut));
        }

        /// The runs as the list names them: with their date and, when the Summary has counted them, their hot spots.
        ///
        /// @param trend the hot spots of the last runs, null if they are not counted
        @NotNull List<Choice> choices(@Nullable HotSpotTrend trend) {
            final Map<String, Integer> hotSpots = hotSpotsOf(trend);
            return IntStream.range(0, runs.size()).mapToObj(at -> {
                final String date = dateOf(at);
                final Integer count = hotSpots.get(timestampOf(at).toString());
                return new Choice(runs.get(at), count == null ? date
                        : MetroBundle.message("ui.history.choose.run", date, NumberTexts.formatCount(count)));
            }).toList();
        }

        // The files keep the dates to the second: of two runs of one second, the count of neither is told
        private static Map<String, Integer> hotSpotsOf(@Nullable HotSpotTrend trend) {
            final Map<String, Integer> hotSpots = new HashMap<>();
            if (trend != null) {
                final Map<String, Integer> runs = new HashMap<>();
                for (HotSpotTrend.Point point : trend.points()) {
                    hotSpots.put(point.timestamp().toString(), point.total());
                    runs.merge(point.timestamp().toString(), 1, Integer::sum);
                }
                hotSpots.keySet().removeIf(timestamp -> runs.get(timestamp) > 1);
            }
            return hotSpots;
        }

        // With the seconds, which make it longer, when the run before or after it in the list is of the same minute
        private @Nls String dateOf(int at) {
            final TimeStamp timestamp = timestampOf(at);
            return Stream.of(at - 1, at + 1).filter(beside -> beside >= 0 && beside < runs.size())
                    .map(beside -> timestamp.toShortDisplayString(timestampOf(beside)))
                    .max(Comparator.comparingInt(String::length)).orElseGet(timestamp::toShortDisplayString);
        }

        private TimeStamp timestampOf(int at) {
            return runs.get(at).header().getTimestamp();
        }
    }

    /// A run of the list with its text.
    record Choice(@NotNull RunHistory.SavedRun run, @NotNull @Nls String text) {
    }

    /// Reads the history in the background and then lists its runs, if the view still shows the run the action started
    /// from.
    private final class RunSearch extends Task.Backgroundable {

        private final MetricsRun current;
        private Offer offer = new Offer(List.of(), Map.of());

        private RunSearch(@NotNull MetricsRun current) {
            super(CompareWithRunAction.this.project, MetroBundle.message("history.read.progress"));
            this.current = current;
        }

        @Override
        public void run(@NotNull ProgressIndicator indicator) {
            offer = Offer.of(RunHistory.getInstance(project), current);
        }

        @Override
        public void onSuccess() {
            if (!project.isDisposed() && view.stillShows(current)) {
                show(offer, current);
            }
        }
    }

    private void show(@NotNull Offer offer, @NotNull MetricsRun current) {
        final String leftOut = MeasurementTexts.ofLeftOut(offer.leftOut());
        if (!offer.runs().isEmpty()) {
            popup(offer.choices(view.shownTrend()), leftOut, current).showInCenterOf(view.getMetricsDisplay().getComponent());
        } else if (leftOut == null) {
            RunComparison.tellThereIsNone(project);
        } else {
            ToolWindowManager.getInstance(project).notifyByBalloon(MetricsView.TOOL_WINDOW_ID, MessageType.INFO,
                    StringUtil.escapeXmlEntities(MetroBundle.message("history.choose.none", leftOut)));
        }
    }

    private @NotNull JBPopup popup(@NotNull List<Choice> choices, @Nullable @Nls String leftOut,
                                   @NotNull MetricsRun current) {
        return JBPopupFactory.getInstance().createPopupChooserBuilder(choices)
                .setTitle(MetroBundle.message("ui.history.choose.title"))
                .setRenderer(new SimpleListCellRenderer<>() {
                    @Override
                    public void customize(@NotNull JList<? extends Choice> list, Choice choice, int index,
                                          boolean selected, boolean hasFocus) {
                        setText(choice.text());
                    }
                })
                .setNamerForFiltering(Choice::text)
                .setAdText(leftOut)
                .setItemChosenCallback(choice -> compare(choice.run().entry(), current))
                .createPopup();
    }

    /// Compares the results with that run of the history.
    void compare(@NotNull RunHistory.Entry chosen, @NotNull MetricsRun current) {
        new RunComparison(view, project, current, () -> chosen, ComparisonNotice.Origin.EARLIER_RUN,
                MetroBundle.message("ui.history.choose-action")).queue();
    }
}
