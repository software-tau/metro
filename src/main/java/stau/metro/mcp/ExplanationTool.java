package stau.metro.mcp;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.export.JsonWriter;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.i18n.MetricNamesBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.thresholds.ThresholdResolver;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/// What a metric measures and what to do about a bad value, from the texts of its help, and the thresholds that the
/// selected profile gives it.
final class ExplanationTool {

    /// How many metrics an answer has at most: a name such as LOC is that of a metric of each level.
    static final int MAX_METRICS = 10;

    private ExplanationTool() {
    }

    /// @param name the id, the name or the abbreviation of the metric; the last two, in English or in the language of
    ///             the plugin
    /// @throws ToolError if there is no such metric
    static @NonNls @NotNull String answer(@NotNull Project project, @NonNls @NotNull String name) {
        final MetricsProfile profile = MetricsProfileRepository.getInstance().getSelectedProfile(project);
        if (profile == null) {
            throw new ToolError("There is no metrics profile, and so no metric. Ask the user to look at the Stau Metro "
                    + "plugin.");
        }
        final String asked = name.strip().toLowerCase(Locale.ROOT);
        final List<MetricInstance> found = find(profile, each -> each.equals(asked));
        if (asked.isEmpty() || found.isEmpty()) {
            throw new ToolError(unknown(profile, name, asked));
        }
        return MetricJson.object(json -> {
            json.name("profile").value(profile.getName());
            json.name("metrics").beginArray();
            found.stream().limit(MAX_METRICS).forEach(instance -> write(json, instance));
            json.endArray();
        });
    }

    // Those of the methods first, then those of the classes and at the end those of the project: the code is changed in
    // the smaller elements
    private static List<MetricInstance> find(MetricsProfile profile, Predicate<String> matches) {
        return profile.getMetricInstances().stream()
                .filter(instance -> namesOf(instance.getMetric()).anyMatch(matches))
                .sorted(Comparator.comparing(instance -> instance.getMetric().getLevel()))
                .toList();
    }

    // In lower case
    private static Stream<String> namesOf(Metric metric) {
        final String id = metric.getId();
        return Stream.of(id, metric.getDisplayName(), metric.getAbbreviation(),
                        MetricNamesBundle.english(id + ".name"), MetricNamesBundle.english(id + ".abbreviation"))
                .filter(name -> name != null).map(name -> name.toLowerCase(Locale.ROOT));
    }

    private static String unknown(MetricsProfile profile, String name, String asked) {
        final String similar = asked.isEmpty() ? "" : find(profile, each -> each.contains(asked)).stream()
                .limit(MAX_METRICS).map(instance -> instance.getMetric().getId() + " ("
                        + instance.getMetric().getDisplayName() + ')').collect(Collectors.joining(", "));
        return "There is no metric '" + name + "'. " + (similar.isEmpty()
                ? "Use the id of a metric in the answers of the other tools of Stau Metro, such as method.cc."
                : "These are similar: " + similar + '.');
    }

    private static void write(JsonWriter json, MetricInstance instance) {
        final Metric metric = instance.getMetric();
        json.beginObject();
        json.name("id").value(metric.getId());
        json.name("name").value(metric.getDisplayName());
        json.name("abbreviation").value(metric.getAbbreviation());
        json.name("measures").value(MetricJson.kind(metric.getLevel()));
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric.getId());
        if (concept != null) {
            text(json, "summary", concept.summary());
            text(json, "howItIsCounted", concept.description());
            text(json, "interpretation", concept.interpretation());
            text(json, "whatToDo", concept.action());
        }
        final var limits = ThresholdResolver.effectiveLimits(instance);
        final Direction direction = ThresholdResolver.direction(metric, limits);
        if (direction != Direction.NEUTRAL) {
            json.name("higherIs").value(direction == Direction.HIGHER_IS_WORSE ? "worse" : "better");
        }
        MetricJson.thresholds(json, limits);
        json.name("calculatedByTheProfile").value(instance.isEnabled());
        json.endObject();
    }

    private static void text(JsonWriter json, @NonNls String name, @Nullable String html) {
        if (html != null) {
            json.name(name).value(MetricHelpRenderer.plainText(html));
        }
    }
}
