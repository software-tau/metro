package stau.metro.ai;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.thresholds.Limit;

import java.util.List;

/// A value beyond a threshold that a prompt asks to improve.
///
/// @param limits  the thresholds of the metric, all of them: the value is to be within the strictest one
/// @param ofFile  whether the metric is calculated for a file alone, and so by [AssistantTools#FILE_METRICS] too
/// @param addedUp what adds up to the value, a text for each line of code; empty when it is not known
public record PromptValue(@NotNull Metric metric, double value, @NotNull List<Limit> limits, boolean ofFile,
                          @NotNull List<String> addedUp) {

    public PromptValue(@NotNull Metric metric, double value, @NotNull List<Limit> limits, boolean ofFile) {
        this(metric, value, limits, ofFile, List.of());
    }

    @NotNull PromptValue withAddedUp(@NotNull List<String> lines) {
        return new PromptValue(metric, value, limits, ofFile, lines);
    }
}
