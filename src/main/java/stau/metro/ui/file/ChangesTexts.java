package stau.metro.ui.file;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.ChangesReport;
import stau.metro.changes.ElementChange.Kind;
import stau.metro.changes.ElementChange;
import stau.metro.changes.ValueChange;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.editor.LiveValue;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/// The texts of what the changes did to the metrics, the same in the tab My Changes and in the check of a commit.
public final class ChangesTexts {

    // What the commit window shows in its usual width without cutting the link that follows the text
    private static final int COMMIT_WINDOW_CHARS = 45;

    private ChangesTexts() {
    }

    /// What got worse or is new and beyond a threshold, and then what got better: "2 methods got worse · 1 method got
    /// better". "Nothing got worse" is said too, and always what is not known: files with conflicts and metrics that
    /// could not be calculated.
    public static @NotNull @Nls String summary(@NotNull ChangesReport report) {
        final String better = counted(report, Kind.BETTER);
        final String worse = report.isWorse() ? worse(report) : MetroBundle.message("changes.nothing-worse");
        String all = better == null ? worse : joined(worse, better);
        final int conflicts = report.conflicts().size();
        if (conflicts > 0) {
            all = joined(all,
                    MetroBundle.message("changes.with-conflicts", NumberTexts.formatCount(conflicts), conflicts));
        }
        final int failed = report.failed().size();
        return failed == 0 ? all
                : joined(all, MetroBundle.message("changes.with-failed", NumberTexts.formatCount(failed), failed));
    }

    /// What got worse in a report with something, in the width of the commit window, where a link follows it: "2 methods
    /// got worse", "2 new classes beyond a threshold" or, with both, "2 got worse · 1 new beyond a threshold". A single
    /// element is named, "sell: Cyclomatic Complexity 6 → 13", unless its name and the one of the metric are too long to
    /// leave the link in sight: "1 method got worse".
    public static @NotNull @Nls String inShort(@NotNull ChangesReport report) {
        final int worse = report.of(Kind.WORSE).size();
        final int added = report.of(Kind.NEW).size();
        if (worse + added == 1) {
            final String one = ofOne(report.elements().getFirst());
            return one.length() <= COMMIT_WINDOW_CHARS ? one : worse(report);
        }
        return worse == 0 || added == 0 ? worse(report)
                : MetroBundle.message("commit.worse-and-new", NumberTexts.formatCount(worse),
                NumberTexts.formatCount(added));
    }

    private static @Nls String ofOne(ElementChange change) {
        final ValueChange first = change.values().getFirst();
        final String name = change.element().shortName();
        return first.before() == null
                ? MetroBundle.message("commit.beyond", name, FileTexts.beyond(first.after()))
                : MetroBundle.message("commit.worse", name, first.after().metric().getDisplayName(),
                first.before().shown(), first.after().shown());
    }

    // Only what got worse, for a report with something: "2 methods got worse · 1 new class beyond a threshold"
    private static @Nls String worse(ChangesReport report) {
        final String worse = counted(report, Kind.WORSE);
        final String added = counted(report, Kind.NEW);
        return worse == null ? Objects.requireNonNull(added) : added == null ? worse : joined(worse, added);
    }

    private static @Nullable @Nls String counted(ChangesReport report, Kind kind) {
        final List<ElementChange> of = report.of(kind);
        if (of.isEmpty()) {
            return null;
        }
        final boolean methods = of.stream().allMatch(each -> each.element().level() == MetricLevel.METHOD);
        final boolean classes = of.stream().allMatch(each -> each.element().level() == MetricLevel.CLASS);
        final Object[] count = {NumberTexts.formatCount(of.size()), of.size()};
        return switch (kind) {
            case WORSE -> MetroBundle.message(methods ? "changes.worse.methods" : classes ? "changes.worse.classes"
                    : "changes.worse.elements", count);
            case NEW -> MetroBundle.message(methods ? "changes.new.methods" : classes ? "changes.new.classes"
                    : "changes.new.elements", count);
            case BETTER -> MetroBundle.message(methods ? "changes.better.methods" : classes ? "changes.better.classes"
                    : "changes.better.elements", count);
        };
    }

    private static @Nls String joined(String one, String other) {
        return MetroBundle.message("summary.joined", one, other);
    }

    /// Why there is nothing to show of the report, in a sentence, and what it does not know; `null` if some element
    /// changed.
    static @Nullable @Nls String message(@NotNull ChangesReport report) {
        if (!report.elements().isEmpty()) {
            return null;
        }
        final String unknown = unknown(report);
        if (report.files() == 0) {
            return unknown.isEmpty() ? MetroBundle.message("changes.not-measured") : unknown;
        }
        return inOneText(!report.hasThresholds() ? MetroBundle.message("changes.no-thresholds", report.profileName())
                : report.accepted() == 0 ? MetroBundle.message("changes.fine")
                : MetroBundle.message("changes.accepted", NumberTexts.formatCount(report.accepted()), report.accepted()),
                unknown);
    }

    // What could not be compared, though it could have got worse; empty if everything was
    private static @Nls String unknown(ChangesReport report) {
        return inOneText(report.conflicts().isEmpty() ? ""
                        : MetroBundle.message("changes.conflicts", String.join(", ", report.conflicts())),
                report.failed().isEmpty() ? ""
                        : MetroBundle.message("changes.failed-metrics", namesOf(report.failed())));
    }

    private static @Nls String inOneText(@Nls String... sentences) {
        return Arrays.stream(sentences).filter(sentence -> !sentence.isEmpty()).collect(Collectors.joining(" "));
    }

    /// The names of some metrics, each once.
    public static @NotNull @Nls String namesOf(@NotNull List<Metric> metrics) {
        return metrics.stream().map(Metric::getDisplayName).distinct().collect(Collectors.joining(", "));
    }

    /// What happened to the element, by its first value, and how many more it has: "Cyclomatic Complexity 6 → 13, and 1
    /// more".
    static @NotNull @Nls String change(@NotNull ElementChange change) {
        final int more = change.values().size() - 1;
        return more == 0 ? first(change)
                : MetroBundle.message("file.element.worst.more", first(change), NumberTexts.formatCount(more));
    }

    /// What happened to the first value of the element: "Cyclomatic Complexity 6 → 13", or "New: Cyclomatic Complexity
    /// 13 > 10". An element that was there may have had no value, as a method without a body: "Cyclomatic Complexity 13
    /// > 10".
    static @NotNull @Nls String first(@NotNull ElementChange change) {
        final ValueChange first = change.values().getFirst();
        return change.before() == null ? MetroBundle.message("changes.element.new", FileTexts.beyond(first.after()))
                : first.before() == null ? FileTexts.beyond(first.after())
                : MetroBundle.message("changes.element.change", first.after().metric().getDisplayName(),
                first.before().shown(), first.after().shown());
    }

    /// What goes before the value that a metric has now: the one it had, "6 →"; empty if it had none.
    static @NotNull @Nls String valueBefore(@NotNull ValueChange change) {
        return change.before() == null ? "" : MetroBundle.message("changes.value.before", change.before().shown());
    }

    /// Every value of the element that changed, in a line, with what the thresholds say of it.
    static @NotNull List<String> lines(@NotNull ElementChange change) {
        final List<String> lines = new ArrayList<>();
        lines.add(change.element().key());
        final String before = before(change);
        if (before != null) {
            lines.add(before);
        }
        change.values().forEach(value -> lines.add(sentence(value)));
        return lines;
    }

    /// "Cyclomatic Complexity 13: beyond the warning threshold (> 10); it was 6".
    static @NotNull @Nls String sentence(@NotNull ValueChange change) {
        final LiveValue before = change.before();
        final String now = FileTexts.sentence(change.after());
        return before == null ? now : MetroBundle.message("changes.sentence", now, before.shown());
    }

    /// What the element was before the changes, if it was something else: "Before: p.Shop.sell(int)", or that it is new;
    /// `null` for one that only changed its code.
    static @Nullable @Nls String before(@NotNull ElementChange change) {
        if (change.before() == null) {
            return MetroBundle.message("changes.before.none");
        }
        return change.isRenamed() ? MetroBundle.message("changes.before", change.before().key()) : null;
    }

    /// With which thresholds the values are judged, and what is not compared: files with conflicts, and metrics of the
    /// profile.
    static @NotNull @Nls String note(@NotNull ChangesReport report) {
        final String thresholds = report.profileName() == null ? ""
                : MetroBundle.message("changes.thresholds", report.profileName());
        final String leftOut = report.leftOut().isEmpty() ? ""
                : MetroBundle.message("changes.left-out", namesOf(report.leftOut()));
        return inOneText(unknown(report), thresholds, leftOut);
    }
}
