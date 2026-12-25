package stau.metro.catalog;

import com.intellij.openapi.util.text.StringUtil;
import org.junit.Assert;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.help.MetricLinks;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.DefaultMetricProvider;
import stau.metro.metrics.JavaMetricProvider;
import stau.metro.metrics.kotlin.KotlinMetricProvider;
import stau.metro.testutil.BundleFiles;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CatalogTestSupport {

    private static final int MAX_SUMMARY_LENGTH = 160;
    private static final String SUMMARY = ".summary";
    // The texts the help shows as the HTML they are written in: those of the concepts and of the profiles, and the
    // shared notes about Kotlin
    private static final Pattern HTML_KEY =
            Pattern.compile("concept\\..+|help\\.kotlin\\..+|profile\\..+\\.(description|details|when)");
    // The description of a profile and when to use it, which are also one line under the profile chosen in the
    // Calculate Metrics dialog, where no link is followed: the paragraphs, the lists and the links of a profile are
    // for its details
    private static final Pattern PROFILE_LINE_KEY = Pattern.compile("profile\\..+\\.(description|when)");
    private static final Pattern TAG = Pattern.compile("<(/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>");
    private static final Pattern LINK = Pattern.compile("<a\\b([^>]*)>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern LINK_START = Pattern.compile("<a\\b");
    private static final Pattern METRIC_HREF = Pattern.compile(" href=\"(metric:[^\"]+)\"");
    private static final Pattern CONCEPT_KEY = Pattern.compile("concept\\.([^.]+)\\..+");
    private static final Set<String> INLINE_TAGS = Set.of("code", "b", "i", "a");
    private static final Set<String> HELP_TAGS = Set.of("code", "b", "i", "a", "ul", "li");
    private static final Set<String> SUMMARY_TAGS = Set.of("code");
    private static final Set<String> PROFILE_LINE_TAGS = Set.of("code", "b", "i");

    private CatalogTestSupport() {
    }

    /**
     * The bundled providers, instantiated directly so that Kotlin metrics are included even without the Kotlin plugin.
     */
    public static List<MetricProvider> builtInProviders() {
        return List.of(new DefaultMetricProvider(), new JavaMetricProvider(), new KotlinMetricProvider());
    }

    public static List<Metric> builtInMetrics() {
        final List<Metric> metrics = new ArrayList<>();
        for (MetricProvider provider : builtInProviders()) {
            metrics.addAll(provider.getMetrics());
        }
        return metrics;
    }

    /**
     * Each key must exist, not be blank and be shown verbatim, in English and in Spanish.
     */
    public static void assertTextsPresent(Collection<String> keys) {
        final Properties english = BundleFiles.properties("MetricHelpBundle", null);
        final Properties spanish = BundleFiles.properties("MetricHelpBundle", "es");
        final List<String> problems = new ArrayList<>();
        for (String key : keys) {
            check(problems, english, key, Locale.ENGLISH);
            check(problems, spanish, key, StauLocale.SPANISH);
        }
        Assert.assertTrue(String.join("\n", problems), problems.isEmpty());
    }

    /**
     * Every concept of the aspects has its required texts, and the optional ones that one language has, in English
     * and in Spanish.
     */
    public static void assertConceptTextsComplete(Set<QualityAspect> aspects) {
        final Properties english = BundleFiles.properties("MetricHelpBundle", null);
        final Properties spanish = BundleFiles.properties("MetricHelpBundle", "es");
        final List<String> keys = new ArrayList<>();
        for (MetricConcept concept : MetricCatalog.getInstance().concepts()) {
            if (aspects.contains(concept.aspect())) {
                for (String field : MetricConcept.TEXT_FIELDS) {
                    keys.add(concept.textKey(field));
                }
                for (String field : MetricConcept.OPTIONAL_TEXT_FIELDS) {
                    final String key = concept.textKey(field);
                    if (english.containsKey(key) || spanish.containsKey(key)) {
                        keys.add(key);
                    }
                }
            }
        }
        Assert.assertFalse("No concepts for " + aspects, keys.isEmpty());
        assertTextsPresent(keys);
    }

    /**
     * The built-in metrics by id, to resolve the links of the help texts.
     */
    public static Map<String, Metric> builtInMetricsById() {
        final Map<String, Metric> byId = new HashMap<>();
        builtInMetrics().forEach(metric -> byId.put(metric.getId(), metric));
        return byId;
    }

    /**
     * What is wrong with the links of a help text. A link goes to the help of another metric and is written
     * {@code <a href="metric:ID">Name</a>}, where the name is that of the metric in the language of the text; a
     * summary has none, and neither have the description of a profile and when to use it, because they are also shown
     * where a link cannot be followed. A link that keeps its level ({@link MetricLinks#keepsLevel}) is one that would
     * go to another metric from the help of some metric of its concept.
     *
     * @param key     the bundle key of the text
     * @param locale  the language of the text
     * @param metrics the metrics a link may go to, by id
     * @return one line for each problem, none for a text whose links are right or that has none
     */
    public static List<String> linkProblems(String key, String text, Locale locale, Map<String, Metric> metrics) {
        final String where = locale.getLanguage() + ": " + key;
        final List<String> problems = new ArrayList<>();
        final Matcher link = LINK.matcher(text);
        int links = 0;
        while (link.find()) {
            links++;
            final Matcher href = METRIC_HREF.matcher(link.group(1));
            if (key.endsWith(SUMMARY)) {
                problems.add(where + " is a summary and has a link: " + link.group());
            } else if (PROFILE_LINE_KEY.matcher(key).matches()) {
                problems.add(where + " is shown where no link is followed and has a link: " + link.group());
            } else if (!href.matches()) {
                problems.add(where + " has a link that is not <a href=\"metric:ID\">: " + link.group());
            } else if (!metrics.containsKey(MetricLinks.metricId(href.group(1)))) {
                problems.add(where + " links to " + MetricLinks.metricId(href.group(1)) + ", which is not a metric");
            } else {
                final String id = MetricLinks.metricId(href.group(1));
                final String name = StauLocale.withOverride(locale, metrics.get(id)::getDisplayName);
                if (!name.equals(StringUtil.unescapeXmlEntities(link.group(2)))) {
                    problems.add(where + " links to " + id + " as \"" + link.group(2)
                            + "\", and its name is \"" + name + "\"");
                }
                if (MetricLinks.keepsLevel(href.group(1)) && !changesLevel(key, id)) {
                    problems.add(where + " asks to keep the level of a link that never changes it: " + link.group());
                }
            }
        }
        if (LINK_START.matcher(text).results().count() != links) {
            problems.add(where + " has a link that is not closed");
        }
        return problems;
    }

    // Whether a link to the metric goes to that of another level from the help of some metric of the concept of the
    // text
    private static boolean changesLevel(String key, String id) {
        final Matcher concept = CONCEPT_KEY.matcher(key);
        return concept.matches() && MetricCatalog.getInstance().concepts().stream()
                .filter(each -> each.id().equals(concept.group(1)))
                .anyMatch(each -> each.metricIds().stream()
                        .anyMatch(shown -> !MetricLinks.idAtLevel(id, shown, each).equals(id)));
    }

    /**
     * What is wrong with the markup of a text that the help shows as the HTML it is written in. It may have
     * {@code <code>}, {@code <b>}, {@code <i>}, links and {@code <ul><li>} lists, closed in the order they were
     * opened; a line break, which starts a paragraph, is not inside any of the first four, and neither is a list. A
     * summary is one line with {@code <code>} at most; the description of a profile and when to use it are one line
     * each, with {@code <code>}, {@code <b>} and {@code <i>} at most.
     *
     * @return one line for each problem, none for a text that is right or that is not shown as HTML
     */
    public static List<String> markupProblems(String key, String text) {
        if (!HTML_KEY.matcher(key).matches()) {
            return List.of();
        }
        final boolean summary = key.endsWith(SUMMARY);
        final boolean oneLine = summary || PROFILE_LINE_KEY.matcher(key).matches();
        final Set<String> shown = summary ? SUMMARY_TAGS : oneLine ? PROFILE_LINE_TAGS : HELP_TAGS;
        final List<String> problems = new ArrayList<>();
        final Deque<String> open = new ArrayDeque<>();
        final Matcher tag = TAG.matcher(text);
        int from = 0;
        while (tag.find()) {
            checkPlainText(problems, key, text.substring(from, tag.start()), open, oneLine);
            from = tag.end();
            final String name = tag.group(2);
            if (!shown.contains(name)) {
                problems.add(key + " has a tag the help does not show there: " + tag.group());
            } else if (!tag.group(1).isEmpty()) {
                if (!name.equals(open.peek())) {
                    problems.add(key + " closes " + tag.group() + " where " + open.peek() + " is open");
                } else {
                    open.pop();
                }
            } else {
                final boolean inInline = open.stream().anyMatch(INLINE_TAGS::contains);
                if (name.equals("ul") && inInline || name.equals("li") && !"ul".equals(open.peek())) {
                    problems.add(key + " has " + tag.group() + " out of place, inside " + open.peek());
                }
                open.push(name);
            }
        }
        checkPlainText(problems, key, text.substring(from), open, oneLine);
        if (!open.isEmpty()) {
            problems.add(key + " leaves open: " + open);
        }
        return problems;
    }

    private static void checkPlainText(List<String> problems, String key, String text, Deque<String> open,
                                       boolean oneLine) {
        if (text.contains("<")) {
            problems.add(key + " has a < that is neither a tag nor &lt;: " + text);
        }
        if (text.contains("\n") && (oneLine || open.stream().anyMatch(INLINE_TAGS::contains))) {
            problems.add(key + " has a line break " + (oneLine ? "in a text of one line" : "inside " + open.peek()));
        }
    }

    private static void check(List<String> problems, Properties properties, String key, Locale locale) {
        final String raw = properties.getProperty(key);
        final String language = locale.getLanguage();
        if (raw == null || raw.isBlank()) {
            problems.add(language + ": missing " + key);
            return;
        }
        if (raw.contains("{") || raw.contains("}")) {
            problems.add(language + ": " + key + " must not contain braces");
        }
        if (key.endsWith(".summary") && raw.length() > MAX_SUMMARY_LENGTH) {
            problems.add(language + ": " + key + " is longer than " + MAX_SUMMARY_LENGTH + " characters");
        }
        final String shown = StauLocale.withOverride(locale, () -> MetricHelpBundle.find(key));
        if (!raw.equals(shown)) {
            problems.add(language + ": " + key + " is not shown verbatim: " + shown);
        }
    }
}
