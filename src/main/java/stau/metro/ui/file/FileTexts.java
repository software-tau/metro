package stau.metro.ui.file;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.baseline.Acceptance;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.LiveValue;
import stau.metro.editor.MeasuredElement;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.newcode.NewCode;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/// The texts of the current file, the same in its tab and in the widget of the status bar.
final class FileTexts {

    private FileTexts() {
    }

    /// How many elements of the file have a value beyond a threshold that is not accepted.
    static int beyond(@NotNull FileMetrics metrics) {
        return (int) metrics.elements().stream().filter(element -> element.severity().isProblem()).count();
    }

    /// How many elements have an error, and how many a warning at worst: "With errors: 2 · with warnings: 1"; `null`
    /// without any.
    static @Nullable @Nls String severities(@NotNull FileMetrics metrics) {
        return beyond(metrics) == 0 ? null : MetroBundle.message("file.widget.severities",
                NumberTexts.formatCount(count(metrics, Severity.ERROR)),
                NumberTexts.formatCount(count(metrics, Severity.WARNING)));
    }

    private static int count(FileMetrics metrics, Severity severity) {
        return (int) metrics.elements().stream().filter(element -> element.severity() == severity).count();
    }

    /// The severity of the worst element.
    static @NotNull Severity severity(@NotNull FileMetrics metrics) {
        return metrics.elements().stream().map(MeasuredElement::severity).max(Comparator.naturalOrder())
                .orElse(Severity.NONE);
    }

    /// The file in one sentence: "3 of 42 elements beyond a threshold", "All 42 elements are within their thresholds",
    /// with "· 2 accepted values" if the project accepted some.
    static @NotNull @Nls String summary(@NotNull FileMetrics metrics) {
        final int elements = metrics.elements().size();
        if (elements == 0) {
            return MetroBundle.message("file.empty");
        }
        if (!metrics.hasThresholds()) {
            return MetroBundle.message("file.no-thresholds", metrics.profileName());
        }
        final int beyond = beyond(metrics);
        final String summary = beyond > 0
                ? MetroBundle.message("file.beyond", NumberTexts.formatCount(beyond), NumberTexts.formatCount(elements),
                elements)
                : MetroBundle.message("file.within", NumberTexts.formatCount(elements), elements);
        final int accepted = metrics.elements().stream().mapToInt(element -> element.accepted().size()).sum();
        return accepted == 0 ? summary : MetroBundle.message("summary.joined", summary, accepted(accepted));
    }

    /// The worst value of the element: "Cognitive Complexity 23 > 15". If none is beyond a threshold, how many values are
    /// accepted; `null` if none are either.
    static @Nullable @Nls String worst(@NotNull MeasuredElement element) {
        final List<LiveValue> beyond = element.beyond();
        if (beyond.isEmpty()) {
            final int accepted = element.accepted().size();
            return accepted == 0 ? null : accepted(accepted);
        }
        return beyond(beyond.getFirst());
    }

    /// A value beyond a threshold, and which one: "Cognitive Complexity 23 > 15".
    static @NotNull @Nls String beyond(@NotNull LiveValue value) {
        final Limit crossed = Objects.requireNonNull(value.assessment().crossed());
        return MetroBundle.message("file.element.worst", value.metric().getDisplayName(), value.shown(),
                crossed.side().operator(), ThresholdTexts.formatLimit(value.metric(), crossed.value()));
    }

    /// The same, with how many more values are beyond a threshold: "Cognitive Complexity 23 > 15, and 2 more".
    static @Nullable @Nls String worstAndMore(@NotNull MeasuredElement element) {
        final int more = element.beyond().size() - 1;
        return more < 1 ? worst(element)
                : MetroBundle.message("file.element.worst.more", worst(element), NumberTexts.formatCount(more));
    }

    private static @Nls String accepted(int values) {
        return MetroBundle.message("file.accepted", NumberTexts.formatCount(values), values);
    }

    /// The name of the element among those of the file: with the types it is in, but for the one of the file when it is
    /// the only one at the top.
    ///
    /// @param onlyTop the only type at the top of the file, or `null` if there are several or none
    static @NotNull @Nls String nameInFile(@NotNull MeasuredElement element, @Nullable MeasuredElement onlyTop) {
        final MeasuredElement owner = element.owner();
        return owner == null || owner.isSameAs(onlyTop) ? element.name()
                : MetroBundle.message("file.element.in", nameInFile(owner, onlyTop), element.name());
    }

    /// Each value of the element that is beyond a threshold, in a line, with its whole sentence.
    static @NotNull List<String> tooltip(@NotNull MeasuredElement element) {
        final List<String> lines = new ArrayList<>();
        lines.add(element.key());
        element.beyond().forEach(value -> lines.add(sentence(value)));
        element.accepted().forEach(value -> lines.add(sentence(value)));
        return lines;
    }

    /// The metric, its value, what the thresholds say of it and whether the project accepted it: "Cognitive Complexity
    /// 23: beyond the error threshold (> 20); accepted: Generated".
    static @NotNull @Nls String sentence(@NotNull LiveValue value) {
        final String sentence =
                MetroBundle.message("editor.hint.tooltip.value", value.metric().getDisplayName(), value.sentence());
        final Acceptance acceptance = value.acceptance();
        if (acceptance == null) {
            return sentence;
        }
        if (!value.accepted()) {
            return MetroBundle.message("inspection.threshold.problem.over.accepted", sentence,
                    MetricValueFormat.formatInText(value.metric(), acceptance.value()));
        }
        return acceptance.reason() == null ? MetroBundle.message("inspection.threshold.problem.accepted", sentence)
                : MetroBundle.message("inspection.threshold.problem.accepted.reason", sentence, acceptance.reason());
    }

    /// The threshold to look at beside a value: the one it is beyond, or else the first that it would reach; and whether
    /// the project accepted it. Empty for a metric that is not judged.
    static @NotNull @Nls String limit(@NotNull LiveValue value) {
        if (!value.isJudged()) {
            return "";
        }
        final Limit crossed = value.assessment().crossed();
        final Limit shown = crossed != null ? crossed : value.assessment().limits().stream()
                .min(Comparator.comparing((Limit limit) -> limit.level() == ThresholdLevel.ERROR)).orElseThrow();
        final String limit = ThresholdTexts.limit(value.metric(), shown);
        final Acceptance acceptance = value.acceptance();
        return acceptance == null ? limit : MetroBundle.message("summary.joined", limit, value.accepted()
                ? MetroBundle.message("file.value.accepted")
                : MetroBundle.message("file.value.accepted-at",
                MetricValueFormat.formatInText(value.metric(), acceptance.value())));
    }

    /// What there is to say of a file without values, in a sentence; `null` for one that has them.
    static @Nullable @Nls String message(@NotNull FileState state) {
        final String name = state.file() == null ? "" : state.file().getName();
        return switch (state.kind()) {
            case NO_EDITOR -> MetroBundle.message("file.no-editor");
            case OTHER_LANGUAGE -> MetroBundle.message("file.other-language", name);
            case KOTLIN_DISABLED -> MetroBundle.message("file.kotlin-disabled", name);
            case COMPILED -> MetroBundle.message("file.compiled", name);
            case TOO_LARGE -> MetroBundle.message("file.too-large", name);
            case EXCLUDED -> MetroBundle.message("file.excluded", name);
            case LEFT_OUT -> MetroBundle.message("file.left-out", name);
            case INDEXING -> MetroBundle.message("file.indexing", name);
            case MEASURING -> MetroBundle.message("file.measuring", name);
            case MEASURED -> state.hasElements() ? null : MetroBundle.message("file.empty.named", name);
        };
    }

    /// The file in one sentence, as [#summary(FileMetrics)]; with only the new code, that there is none if so.
    static @NotNull @Nls String summary(@NotNull FileState state) {
        final FileMetrics metrics = Objects.requireNonNull(state.metrics());
        return state.newCode() != null && metrics.elements().isEmpty()
                ? MetroBundle.message("new-code.none", since(state.newCode().code())) : summary(metrics);
    }

    /// What there is of the file with the option Only New Code, away from it: "Only new code since main: 3 of 42
    /// elements", or why it is all; `null` without the option.
    static @Nullable @Nls String newCode(@NotNull FileState state) {
        return newCode(state, "new-code.shown");
    }

    /// The same under the option, which says already that it is only the new code: "3 of 42 elements have changed since
    /// main".
    static @Nullable @Nls String changed(@NotNull FileState state) {
        return newCode(state, "new-code.changed");
    }

    private static @Nullable @Nls String newCode(FileState state,
                                                 @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String shown) {
        final FileState.NewElements newCode = state.newCode();
        if (newCode == null) {
            return null;
        }
        final String name = Objects.requireNonNull(state.file()).getName();
        return switch (newCode.code().state()) {
            case NOT_IN_VCS -> MetroBundle.message("new-code.not-in-vcs", name);
            case UNREADABLE -> MetroBundle.message("new-code.unreadable", name);
            case PENDING, KNOWN -> MetroBundle.message(shown, since(newCode.code()),
                    NumberTexts.formatCount(Objects.requireNonNull(state.metrics()).elements().size()),
                    NumberTexts.formatCount(newCode.all()), newCode.all());
        };
    }

    // The branch since which the code is new, or "the last commit"
    private static @Nls String since(NewCode.InFile code) {
        final String branch = code.branch();
        return branch == null ? MetroBundle.message("new-code.last-commit") : branch;
    }
}
