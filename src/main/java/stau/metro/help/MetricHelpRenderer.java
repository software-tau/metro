package stau.metro.help;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.catalog.MetricTypeTexts;
import stau.metro.catalog.Reference;
import stau.metro.catalog.SharedNote;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the help shown for a metric in the current plugin language, from the metrics catalog.
 */
public final class MetricHelpRenderer {

    @NonNls
    private static final String SEPARATOR = " · ";
    // <ul> and <ol>, opening or closing: a list is a block between paragraphs
    private static final Pattern LIST_TAG = Pattern.compile("<(/?)[uo]l\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINE_BREAK = Pattern.compile("\\R");
    private static final Pattern WHITE_SPACE = Pattern.compile("\\s+");
    private static final Pattern METRIC_LINK =
            Pattern.compile("<a href=\"(" + MetricLinks.SCHEME + ":[^\"]*)\">(.*?)</a>", Pattern.DOTALL);
    // The tags that end a word when a help text is read as plain text; <code>, <b>, <i> and <a> are inside a sentence
    private static final Pattern BLOCK_TAG = Pattern.compile("</?(?:ul|ol|li|p|br)\\b[^>]*>", Pattern.CASE_INSENSITIVE);

    private MetricHelpRenderer() {
    }

    /**
     * @return the name of the metric with its abbreviation, by which the results call it, "Cyclomatic Complexity
     * (v(G))"; only the name when that is a word of it, as in "NPath Complexity"
     */
    public static @NotNull @Nls String nameWithAbbreviation(@NotNull Metric metric) {
        final String name = metric.getDisplayName();
        final String abbreviation = metric.getAbbreviation();
        return List.of(name.split("\\s+")).contains(abbreviation) ? name : name + " (" + abbreviation + ")";
    }

    /**
     * Short help for a column header: name, abbreviation, aspect, summary, direction and the effective thresholds of
     * the profile.
     */
    public static @NotNull @Nls String headerTooltip(@NotNull MetricInstance instance) {
        final Metric metric = instance.getMetric();
        final String name = metric.getDisplayName();
        final StringBuilder html = new StringBuilder("<html><b>").append(escape(name)).append("</b>")
                .append(escape(nameWithAbbreviation(metric).substring(name.length())));
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
        if (concept != null) {
            html.append(SEPARATOR).append(escape(concept.aspect().displayName()));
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
     * Full help for a metric as no profile has changed it: {@link #explanation(MetricInstance, RowContext)} with the
     * reference thresholds of the catalog and no row.
     */
    public static @NotNull @Nls String explanation(@NotNull Metric metric) {
        return explanation(new MetricInstance(metric), null);
    }

    /**
     * Full help for a metric, shown in the explanation dialog and in the metrics configuration dialog, in the order
     * of the questions of somebody with a value to judge: what the metric is, how to read a value, what to do about a
     * bad one, why it matters and, last, how it is counted. A part with nothing to show is left out with its heading.
     *
     * @param instance the metric as a profile has it: the help shows the thresholds in force there, as the tooltip of
     *                 the column header does
     * @param row      the row the help was opened from, shown under the summary, or null when it was opened from a
     *                 column header or from the metrics configuration dialog
     */
    public static @NotNull @Nls String explanation(@NotNull MetricInstance instance, @Nullable RowContext row) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(instance.getMetric());
        return explanation(instance, row, concept, concept == null ? field -> null : concept::text);
    }

    /**
     * {@link #explanation(MetricInstance, RowContext)} with the concept and its texts given, for the ones that the
     * catalog and the bundle do not have. The thresholds are still those of the metric of the instance.
     *
     * @param written the text of a field of the concept ({@link MetricConcept#TEXT_FIELDS},
     *                {@link MetricConcept#OPTIONAL_TEXT_FIELDS}), or null if it has none
     */
    @VisibleForTesting
    static @NotNull @Nls String explanation(@NotNull MetricInstance instance, @Nullable RowContext row,
                                            @Nullable MetricConcept concept,
                                            @NotNull Function<String, String> written) {
        final Metric metric = instance.getMetric();
        final Function<String, String> texts = concept == null ? written
                : field -> withLinksFrom(metric, concept, written.apply(field));
        final StringBuilder html = new StringBuilder("<html><body><h2>")
                .append(escape(nameWithAbbreviation(metric))).append("</h2>");
        appendParagraph(html, escape(String.join(SEPARATOR, headerFacts(metric, concept))));
        // The summary is one sentence: it has no paragraphs of its own
        appendParagraph(html, concept == null
                ? escape(MetricHelpBundle.message("help.no.description")) : texts.apply("summary"));
        if (row != null) {
            // After what the metric counts, which the value means nothing without, and apart from it: the paragraphs of
            // the pane have no margins
            html.append("<p style=\"margin-top: 8px\"><b>").append(escape(row.element())).append("</b><br>")
                    .append(valueSentence(metric, row))
                    .append("</p>");
        }

        final StringBuilder read = new StringBuilder();
        final String thresholds = ThresholdTexts.helpThresholds(instance);
        appendParagraph(read, thresholds == null ? null : escape(thresholds));
        appendParagraphs(read, texts.apply("interpretation"));
        appendSection(html, "help.section.read", read);

        appendSection(html, "help.section.action", paragraphs(texts.apply("action")));
        appendSection(html, "help.section.why", paragraphs(texts.apply("purpose")));
        if (concept != null) {
            appendSection(html, "help.section.counted", counted(metric, concept, texts));
        }

        final StringBuilder details = new StringBuilder();
        appendLabelled(details, "help.label.totals", MetricTypeTexts.description(metric));
        final List<String> otherLevels = concept == null ? List.of() : otherLevels(metric, concept);
        if (!otherLevels.isEmpty()) {
            appendLabelled(details, "help.label.available", String.join(", ", otherLevels));
        }
        appendSection(html, "help.section.details", details);

        if (concept != null) {
            appendSection(html, "help.section.references", references(concept));
        }
        return html.append("</body></html>").toString();
    }

    /**
     * Description and "when to use" of a prebuilt profile, or "" for user profiles. Without the details of the
     * profile, which {@link #profileHelp} shows. The two texts are written as they are, each one line without lists
     * or links, since the pane under the profile chosen in the Calculate Metrics dialog follows no link: the
     * paragraphs, the lists and the links of a profile are for its details.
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
     * Full help of a prebuilt profile, for the metrics configuration dialog: its name, its description, its details
     * ({@code profile.<id>.details}, for the profiles that have them) and when to use it; "" for user profiles.
     */
    public static @NotNull @Nls String profileHelp(@NotNull MetricsProfile profile) {
        final String id = profile.getPrebuiltId();
        if (id == null) {
            return "";
        }
        final String description = MetricHelpBundle.find("profile." + id + ".description");
        if (description == null) {
            return "";
        }
        final StringBuilder html = new StringBuilder("<html><body><h2>").append(escape(profile.getName()))
                .append("</h2>");
        appendParagraphs(html, description);
        appendParagraphs(html, MetricHelpBundle.find("profile." + id + ".details"));
        final String when = MetricHelpBundle.find("profile." + id + ".when");
        if (when != null) {
            html.append("<p><b>").append(escape(MetricHelpBundle.message("help.profile.when"))).append(":</b> ")
                    .append(when).append("</p>");
        }
        return html.append("</body></html>").toString();
    }

    /**
     * Plain text of the help of a metric, used when filtering metrics: its aspect and every text that the help has of
     * it, with what it says of Kotlin, whether or not the Kotlin plugin is enabled.
     */
    public static @NotNull String searchableText(@NotNull Metric metric) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
        return concept == null ? "" : searchableText(metric, concept, concept::text);
    }

    /**
     * {@link #searchableText(Metric)} with the concept and its texts given, as in
     * {@link #explanation(MetricInstance, RowContext, MetricConcept, Function)}.
     */
    @VisibleForTesting
    static @NotNull String searchableText(@NotNull Metric metric, @NotNull MetricConcept concept,
                                          @NotNull Function<String, String> texts) {
        final List<String> parts = new ArrayList<>();
        parts.add(escape(concept.aspect().displayName()));
        if (concept.kotlinOnly()) {
            parts.add(escape(MetricHelpBundle.message("help.label.kotlin-only")));
        }
        parts.add(texts.apply("summary"));
        parts.add(texts.apply("interpretation"));
        parts.add(texts.apply("action"));
        parts.add(texts.apply("purpose"));
        parts.add(texts.apply("description"));
        parts.add(texts.apply("details"));
        if (metric.isRecursive()) {
            parts.add(escape(MetricHelpBundle.message("help.recursive")));
        }
        parts.add(texts.apply("kotlin"));
        for (SharedNote note : new LinkedHashSet<>(concept.notes())) {
            parts.add(note.text());
        }
        parts.removeIf(Objects::isNull);
        return plainText(String.join("\n", parts));
    }

    /**
     * A text of the help without its markup, for the places that show it as it is, such as a hint of the editor, and
     * for the files that other programs read. A paragraph or a list item ends a word; the tags inside a sentence do
     * not.
     */
    public static @NotNull @Nls String plainText(@NotNull @Nls String html) {
        final String text = StringUtil.stripHtml(BLOCK_TAG.matcher(html).replaceAll(" "), false);
        return WHITE_SPACE.matcher(StringUtil.unescapeXmlEntities(text)).replaceAll(" ").trim();
    }

    // Under the title: "Complexity · method", and "Kotlin only" for a concept that only Kotlin code has a value of
    private static List<String> headerFacts(Metric metric, @Nullable MetricConcept concept) {
        final List<String> facts = new ArrayList<>();
        if (concept != null) {
            facts.add(concept.aspect().displayName());
        }
        facts.add(LevelNames.shortName(metric.getLevel()));
        if (concept != null && concept.kotlinOnly()) {
            facts.add(MetricHelpBundle.message("help.label.kotlin-only"));
        }
        return facts;
    }

    // The counting rule, the rest of the count, that a recursive metric includes the subpackages and what the metric
    // does with Kotlin code
    private static StringBuilder counted(Metric metric, MetricConcept concept, Function<String, String> texts) {
        final StringBuilder html = new StringBuilder();
        appendParagraphs(html, texts.apply("description"));
        appendParagraphs(html, texts.apply("details"));
        if (metric.isRecursive()) {
            appendParagraph(html, escape(MetricHelpBundle.message("help.recursive")));
        }
        appendKotlin(html, metric, concept, texts);
        return html;
    }

    // What the concept says of Kotlin code, the shared notes it asks for and what the language supports say of the
    // metric (the Kotlin files without the classes that Java sees), under a label that a concept of Kotlin alone does
    // not need. Only with the Kotlin part of the plugin, an optional dependency that registers the one language
    // support there is: without it no Kotlin code is measured.
    private static void appendKotlin(StringBuilder html, Metric metric, MetricConcept concept,
                                     Function<String, String> texts) {
        final List<LanguageSupport> supports = LanguageSupport.EXTENSION_POINT_NAME.getExtensionList();
        if (supports.isEmpty()) {
            return;
        }
        final StringBuilder kotlin = new StringBuilder();
        appendParagraphs(kotlin, texts.apply("kotlin"));
        for (SharedNote note : new LinkedHashSet<>(concept.notes())) {
            appendParagraphs(kotlin, note.text());
        }
        for (LanguageSupport support : supports) {
            appendParagraphs(kotlin, support.helpNote(metric));
        }
        if (kotlin.isEmpty()) {
            return;
        }
        if (!concept.kotlinOnly()) {
            appendParagraph(html, "<b>" + escape(MetricHelpBundle.message("help.label.kotlin")) + "</b>");
        }
        html.append(kotlin);
    }

    // The references of the catalog and, last, the page of the concept
    private static StringBuilder references(MetricConcept concept) {
        final List<Reference> references = new ArrayList<>(concept.references());
        final String page = concept.pageUrl();
        if (page != null) {
            references.add(new Reference(MetricHelpBundle.message("help.reference.page"), page));
        }
        final StringBuilder html = new StringBuilder();
        if (!references.isEmpty()) {
            html.append("<ul>");
            for (Reference reference : references) {
                html.append("<li><a href=\"").append(escape(reference.url())).append("\">")
                        .append(escape(reference.title())).append("</a></li>");
            }
            html.append("</ul>");
        }
        return html;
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

    // "184: beyond the error threshold (> 47)", with the value in bold: it is what the help was opened for
    private static String valueSentence(Metric metric, RowContext row) {
        final String sentence = escape(ThresholdTexts.valueSentence(metric, row.value(), row.assessment()));
        final String value = escape(MetricValueFormat.formatInText(metric, row.value()));
        return sentence.startsWith(value) ? "<b>" + value + "</b>" + sentence.substring(value.length()) : sentence;
    }

    private static void appendLine(StringBuilder html, @Nullable String bundleText) {
        if (bundleText != null) {
            html.append("<br>").append(bundleText);
        }
    }

    private static void appendSection(StringBuilder html, @NonNls String titleKey, CharSequence body) {
        if (!body.isEmpty()) {
            html.append("<h3>").append(escape(MetricHelpBundle.message(titleKey))).append("</h3>").append(body);
        }
    }

    // "Totals: ..."
    private static void appendLabelled(StringBuilder html, @NonNls String labelKey, String value) {
        appendParagraph(html, "<b>" + escape(MetricHelpBundle.message(labelKey)) + ":</b> " + escape(value));
    }

    private static void appendParagraph(StringBuilder html, @Nullable String trustedHtml) {
        if (trustedHtml != null && !trustedHtml.isBlank()) {
            html.append("<p>").append(trustedHtml.strip()).append("</p>");
        }
    }

    private static StringBuilder paragraphs(@Nullable String bundleText) {
        final StringBuilder html = new StringBuilder();
        appendParagraphs(html, bundleText);
        return html;
    }

    private static void appendParagraphs(StringBuilder html, @Nullable String bundleText) {
        if (bundleText != null) {
            blocks(bundleText).forEach(html::append);
        }
    }

    /**
     * The blocks a help text is shown as. Bundle texts are trusted and may contain {@code <code>}, {@code <b>},
     * {@code <i>}, links and lists. A line break starts a new paragraph, and a list is a block of its own between
     * two paragraphs wherever it is written, since a {@code <p>} cannot hold a {@code <ul>}.
     *
     * @return each paragraph in its {@code <p>} and each list as it is written, without line breaks
     */
    @VisibleForTesting
    static @NotNull List<String> blocks(@NotNull String bundleText) {
        final String text = withoutDeadLinks(bundleText);
        final List<String> blocks = new ArrayList<>();
        final Matcher tag = LIST_TAG.matcher(text);
        int from = 0;
        while (tag.find(from)) {
            addParagraphs(blocks, text.substring(from, tag.start()));
            final int start = tag.start();
            final boolean opens = tag.group(1).isEmpty();
            from = opens ? listEnd(tag, text) : tag.end();
            // a tag that closes no list is dropped
            if (opens) {
                blocks.add(LINE_BREAK.matcher(text.substring(start, from).strip()).replaceAll(" "));
            }
        }
        addParagraphs(blocks, text.substring(from));
        return blocks;
    }

    // Where the list that the tag just found opens ends: after the tag that closes it, which is not that of a list
    // inside it; the end of the text for a list left open
    private static int listEnd(Matcher tag, String text) {
        int depth = 1;
        while (tag.find()) {
            depth += tag.group(1).isEmpty() ? 1 : -1;
            if (depth == 0) {
                return tag.end();
            }
        }
        return text.length();
    }

    private static void addParagraphs(List<String> blocks, String text) {
        for (String paragraph : LINE_BREAK.split(text)) {
            if (!paragraph.isBlank()) {
                blocks.add("<p>" + paragraph.strip() + "</p>");
            }
        }
    }

    // A text of the concept with its links as the help of the metric has them: each to the metric of the level shown,
    // under the name of that metric, which is another for one of a package that includes its subpackages
    private static @Nullable String withLinksFrom(Metric metric, MetricConcept concept, @Nullable String text) {
        return text == null ? null : METRIC_LINK.matcher(text).replaceAll(link -> {
            final Metric target = MetricLinks.target(link.group(1), metric, concept);
            if (target == null) {
                return Matcher.quoteReplacement(link.group());
            }
            final String name = target.getId().equals(MetricLinks.metricId(link.group(1)))
                    ? link.group(2) : escape(target.getDisplayName());
            return Matcher.quoteReplacement("<a href=\"" + MetricLinks.href(target) + "\">" + name + "</a>");
        });
    }

    // A link to a metric that is not registered now, as a Kotlin metric while the Kotlin plugin is disabled, would lead
    // nowhere: only its text stays
    private static String withoutDeadLinks(String text) {
        return METRIC_LINK.matcher(text).replaceAll(link -> Matcher.quoteReplacement(
                MetricLinks.target(link.group(1)) == null ? link.group(2) : link.group()));
    }

    private static String escape(String text) {
        return StringUtil.escapeXmlEntities(text);
    }
}
