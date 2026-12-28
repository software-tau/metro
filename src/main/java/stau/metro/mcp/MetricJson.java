package stau.metro.mcp;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.export.JsonWriter;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/// What the answers of the tools have in common. They are JSON with the ids of the metrics, whose names change with the
/// language of the plugin, and with the values in plain numbers: a ratio is a fraction, as in the JSON export.
final class MetricJson {

    private static final int DECIMALS = 4;

    private MetricJson() {
    }

    /// The text of an object.
    static @NonNls @NotNull String object(@NotNull Consumer<JsonWriter> members) {
        final StringWriter text = new StringWriter();
        final JsonWriter json = new JsonWriter(new PrintWriter(text));
        json.beginObject();
        members.accept(json);
        json.endObject();
        return text.toString();
    }

    /// The member `metrics`: the id, the name and the thresholds of each metric that the answer has values of.
    static void metrics(@NotNull JsonWriter json, @NotNull Collection<Metric> metrics,
                        @NotNull Function<Metric, List<Limit>> limitsOf) {
        json.name("metrics").beginArray();
        for (final Metric metric : metrics) {
            json.beginObject(true).name("id").value(metric.getId()).name("name").value(metric.getDisplayName());
            thresholds(json, limitsOf.apply(metric));
            json.endObject();
        }
        json.endArray();
    }

    /// The members `failedMetrics` and `partialMetrics`, with the ids of the metrics without values and of those that
    /// may lack some: without them, an answer with no value beyond a threshold would say that there is none. Nothing
    /// for a set that is empty.
    static void incomplete(@NotNull JsonWriter json, @NotNull Set<Metric> failed, @NotNull Set<Metric> partial) {
        ids(json, "failedMetrics", failed);
        ids(json, "partialMetrics", partial);
    }

    private static void ids(JsonWriter json, @NonNls String name, Set<Metric> metrics) {
        if (!metrics.isEmpty()) {
            json.name(name).beginArray(true);
            metrics.stream().map(Metric::getId).sorted().forEach(json::value);
            json.endArray();
        }
    }

    /// The member `thresholds`, a text for each one: `warning > 10`.
    static void thresholds(@NotNull JsonWriter json, @NotNull List<Limit> limits) {
        json.name("thresholds").beginArray(true);
        for (final Limit limit : limits) {
            json.value(limit.level().name().toLowerCase(Locale.ROOT) + ' ' + limit.side().operator() + ' '
                    + JsonWriter.text(limit.value()));
        }
        json.endArray();
    }

    /// The value of a metric with the decimals that say something, at most four.
    static void value(@NotNull JsonWriter json, double value) {
        json.value(Double.isFinite(value)
                ? BigDecimal.valueOf(value).setScale(DECIMALS, RoundingMode.HALF_UP).doubleValue() : value);
    }

    /// The lines of an element, from 1, with the comment that documents it.
    static void lines(@NotNull JsonWriter json, @NotNull Document document, @NotNull TextRange element) {
        json.name("startLine").value(document.getLineNumber(element.getStartOffset()) + 1);
        json.name("endLine").value(document.getLineNumber(element.getEndOffset()) + 1);
    }

    /// The word for a level: `method`, `class`, `interface`, `package`, `module`, `file_type` or `project`.
    static @NonNls @NotNull String kind(@NotNull MetricLevel level) {
        return level.name().toLowerCase(Locale.ROOT);
    }

    /// The word for a severity beyond a threshold: `warning` or `error`.
    static @NonNls @NotNull String severity(@NotNull Severity severity) {
        return severity.name().toLowerCase(Locale.ROOT);
    }
}
