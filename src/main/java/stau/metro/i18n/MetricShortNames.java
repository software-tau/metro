package stau.metro.i18n;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;

/// The names of the metrics where there is no room for the whole one and its abbreviation would say nothing to who does
/// not know it: a hint of the editor and the first value of an Explanation of the Summary.
public final class MetricShortNames {

    private MetricShortNames() {
    }

    /// One or two words that say what the metric is about, `Cyclomatic` or `Code lines`; the full name of a metric that
    /// has no shorter one.
    public static @NotNull @Nls String of(@NotNull Metric metric) {
        return switch (metric.getId()) {
            case "method.cc" -> MetroBundle.message("editor.hint.name.cyclomatic");
            case "method.cognitive-complexity" -> MetroBundle.message("editor.hint.name.cognitive");
            case "method.nbd" -> MetroBundle.message("editor.hint.name.nesting");
            case "class.wmc" -> MetroBundle.message("editor.hint.name.weighted-complexity");
            case "method.ncloc", "class.ncloc", "interface.ncloc" -> MetroBundle.message("editor.hint.name.code-lines");
            default -> metric.getDisplayName();
        };
    }
}
