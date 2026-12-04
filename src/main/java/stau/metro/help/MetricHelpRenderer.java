package stau.metro.help;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.catalog.MetricTypeTexts;
import stau.metro.catalog.Reference;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.util.List;
import java.util.Objects;

/**
 * Builds the help shown for a metric in the current plugin language, from the metrics catalog.
 */
public final class MetricHelpRenderer {

    private MetricHelpRenderer() {
    }

    /**
     * Short help for a column header: name, abbreviation, aspect, summary, direction and the effective thresholds of
     * the profile.
     */
    public static @NotNull @Nls String headerTooltip(@NotNull MetricInstance instance) {
        final Metric metric = instance.getMetric();
        final StringBuilder html = new StringBuilder("<html><b>").append(escape(metric.getDisplayName()))
                .append("</b> (").append(escape(metric.getAbbreviation())).append(')');
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
        if (concept != null) {
            html.append(" · ").append(escape(concept.aspect().displayName()));
            appendLine(html, concept.summary());
        }
        // A metric outside the catalog can still have thresholds of its own in the profile
        final String thresholds = ThresholdTexts.effectiveThresholds(instance);
        if (thresholds != null) {
            html.append("<br>").append(escape(thresholds));
        }
        if (concept != null) {
            html.append("<br><i>").append(escape(MetricHelpBundle.message("help.tooltip.more",
                    MetroBundle.message("ui.explanation.open-action")))).append("</i>");
        }
        return html.append("</html>").toString();
    }

    /**
     * Full help for a metric, shown in the explanation dialog and in the metrics configuration dialog.
     */
    public static @NotNull @Nls String explanation(@NotNull Metric metric) {
        final StringBuilder html = new StringBuilder("<html><body><h2>").append(escape(metric.getDisplayName()))
                .append(" (").append(escape(metric.getAbbreviation())).append(")</h2><p>");
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
        if (concept != null) {
            appendFact(html, "help.aspect", concept.aspect().displayName());
        }
        appendFact(html, "help.element", LevelNames.shortName(metric.getLevel()));
        appendFact(html, "help.type", MetricTypeTexts.description(metric));
        html.append("</p>");
        if (concept == null) {
            html.append("<p>").append(escape(MetricHelpBundle.message("help.no.description"))).append("</p>");
            return html.append("</body></html>").toString();
        }
        if (concept.summary() != null) {
            html.append("<p><i>").append(concept.summary()).append("</i></p>");
        }
        appendSection(html, "help.section.what", concept.description());
        appendLanguageNotes(html, metric);
        appendSection(html, "help.section.why", concept.purpose());
        appendSection(html, "help.section.interpret", concept.interpretation());
        final String thresholds = ThresholdTexts.directionAndThresholds(metric, concept,
                value -> ThresholdTexts.formatLimit(metric, value));
        appendSection(html, "help.section.thresholds", thresholds == null ? null : escape(thresholds));
        final List<String> otherLevels = otherLevels(metric, concept);
        if (!otherLevels.isEmpty()) {
            appendSection(html, "help.section.available", escape(String.join(", ", otherLevels)));
        }
        if (!concept.references().isEmpty()) {
            html.append("<h3>").append(escape(MetricHelpBundle.message("help.section.references"))).append("</h3><ul>");
            for (Reference reference : concept.references()) {
                html.append("<li><a href=\"").append(escape(reference.url())).append("\">")
                        .append(escape(reference.title())).append("</a></li>");
            }
            html.append("</ul>");
        }
        return html.append("</body></html>").toString();
    }

    /**
     * Description and "when to use" of a prebuilt profile, or "" for user profiles.
     */
    public static @NotNull @Nls String profileDescription(@NotNull MetricsProfile profile) {
        final String id = profile.getPrebuiltId();
        if (id == null) {
            return "";
        }
        final String description = MetricHelpBundle.find("profile." + id + ".description");
        if (description == null) {
            return "";
        }
        final StringBuilder html = new StringBuilder("<html>").append(description);
        final String when = MetricHelpBundle.find("profile." + id + ".when");
        if (when != null) {
            html.append("<br><b>").append(escape(MetricHelpBundle.message("help.profile.when"))).append(":</b> ")
                    .append(when);
        }
        return html.append("</html>").toString();
    }

    /**
     * Plain text of the help of a metric (aspect, summary and description), used when filtering metrics.
     */
    public static @NotNull String searchableText(@NotNull Metric metric) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
        if (concept == null) {
            return "";
        }
        final String text = String.join(" ", concept.aspect().displayName(),
                Objects.requireNonNullElse(concept.summary(), ""),
                Objects.requireNonNullElse(concept.description(), ""));
        return StringUtil.unescapeXmlEntities(StringUtil.stripHtml(text, false));
    }

    private static List<String> otherLevels(Metric metric, MetricConcept concept) {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        return concept.metricIds().stream()
                .filter(id -> !id.equals(metric.getId()))
                .map(repository::getMetric)
                .filter(Objects::nonNull)
                .map(Metric::getLevel)
                .filter(level -> level != metric.getLevel())
                .distinct()
                .sorted()
                .map(LevelNames::shortName)
                .toList();
    }

    // What the language supports say of the metric (the Kotlin files without the classes that Java sees), after what
    // it measures
    private static void appendLanguageNotes(StringBuilder html, Metric metric) {
        for (LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
            final String note = support.helpNote(metric);
            if (note != null) {
                html.append("<p>").append(note).append("</p>");
            }
        }
    }

    private static void appendLine(StringBuilder html, @Nullable String bundleText) {
        if (bundleText != null) {
            html.append("<br>").append(bundleText);
        }
    }

    private static void appendFact(StringBuilder html, @NonNls String labelKey, String value) {
        html.append("<b>").append(escape(MetricHelpBundle.message(labelKey))).append(":</b> ").append(escape(value))
                .append("<br>");
    }

    // Bundle texts are trusted and may contain <code>, <b> and <i>
    private static void appendSection(StringBuilder html, @NonNls String titleKey, @Nullable String bundleText) {
        if (bundleText == null) {
            return;
        }
        html.append("<h3>").append(escape(MetricHelpBundle.message(titleKey))).append("</h3><p>").append(bundleText)
                .append("</p>");
    }

    private static String escape(String text) {
        return StringUtil.escapeXmlEntities(text);
    }
}
