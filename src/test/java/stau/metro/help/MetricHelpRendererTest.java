package stau.metro.help;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.catalog.QualityAspect;
import stau.metro.catalog.Reference;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.testutil.TestMetric;

import java.util.List;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class MetricHelpRendererTest extends BasePlatformTestCase {

    private static final Metric UNKNOWN_METRIC =
            new TestMetric("NotInCatalog", "Size & \"weight\"", "S<W>", MetricLevel.CLASS);

    public void testTooltipShowsNameAspectSummaryAndThresholds() {
        english(() -> {
            final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
            final String tooltip = MetricHelpRenderer.headerTooltip(new MetricInstance(metric));
            assertTrue(tooltip, tooltip.contains("Cyclomatic Complexity"));
            assertTrue(tooltip, tooltip.contains("(v(G))"));
            assertTrue(tooltip, tooltip.contains(QualityAspect.COMPLEXITY.displayName()));
            assertTrue(tooltip, tooltip.contains(concept.summary()));
            assertTrue(tooltip, tooltip.contains("Higher is worse"));
            assertTrue(tooltip, tooltip.contains("Warning &gt; 10"));
            assertTrue(tooltip, tooltip.contains("Error &gt; 20"));
            return null;
        });
    }

    public void testTooltipOmitsDirectionForNeutralMetric() {
        english(() -> {
            final Metric neutral = CatalogTestSupport.builtInMetrics().stream()
                    .filter(metric -> MetricCatalog.getInstance().conceptFor(metric).direction() == Direction.NEUTRAL)
                    .findFirst()
                    .orElseThrow();
            final String tooltip = MetricHelpRenderer.headerTooltip(new MetricInstance(neutral));
            assertFalse(tooltip, tooltip.contains("Higher is"));
            assertFalse(tooltip, tooltip.contains("Warning"));
            return null;
        });
    }

    public void testExplanationHasAllSections() {
        english(() -> {
            final Metric metric = MethodMetrics.LINES_OF_CODE;
            final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
            final String html = MetricHelpRenderer.explanation(metric);
            assertTrue(html, html.contains("<h2>" + metric.getDisplayName()));
            for (String key : List.of("help.section.what", "help.section.why", "help.section.interpret",
                    "help.section.thresholds", "help.section.available")) {
                assertTrue(key, html.contains(MetricHelpBundle.message(key)));
            }
            assertTrue(html, html.contains(concept.description()));
            assertTrue(html, html.contains(concept.purpose()));
            assertTrue(html, html.contains(concept.interpretation()));
            assertTrue(html, html.contains("<b>" + MetricHelpBundle.message("help.element") + ":</b> "
                    + LevelNames.shortName(MetricLevel.METHOD) + "<br>"));
            final List<String> available =
                    List.of(sectionText(html, MetricHelpBundle.message("help.section.available")).split(", "));
            assertTrue(available.toString(),
                    available.contains(LevelNames.shortName(MetricLevel.CLASS)));
            for (Reference reference : concept.references()) {
                assertTrue(html, html.contains("href=\"" + reference.url() + "\""));
            }
            return null;
        });
    }

    private static String sectionText(String html, String title) {
        final String start = "<h3>" + title + "</h3><p>";
        final int from = html.indexOf(start);
        assertTrue(html, from >= 0);
        return html.substring(from + start.length(), html.indexOf("</p>", from));
    }

    public void testUnknownMetricGetsEscapedFallback() {
        english(() -> {
            final String html = MetricHelpRenderer.explanation(UNKNOWN_METRIC);
            assertTrue(html, html.contains("Size &amp; &quot;weight&quot;"));
            assertTrue(html, html.contains("S&lt;W&gt;"));
            assertTrue(html, html.contains(MetricHelpBundle.message("help.no.description")));
            final String tooltip = MetricHelpRenderer.headerTooltip(new MetricInstance(UNKNOWN_METRIC));
            assertTrue(tooltip, tooltip.contains("Size &amp;"));
            assertEquals("", MetricHelpRenderer.searchableText(UNKNOWN_METRIC));
            return null;
        });
    }

    // With the Kotlin plugin, the help of a metric computed on the classes that Java sees says that the Kotlin scripts
    // and the Kotlin of other platforms have no value for it, after what it measures
    public void testTheHelpOfAMetricOfTheJavaViewHasTheNoteOfKotlin() {
        english(() -> {
            final String note = MetricHelpBundle.message("help.kotlin.java-view");
            final String coupling = MetricHelpRenderer.explanation(ClassMetrics.COUPLING_BETWEEN_OBJECTS);
            assertTrue(coupling, coupling.contains("<p>" + note + "</p>"));
            assertTrue(coupling, coupling.indexOf(note)
                    < coupling.indexOf(MetricHelpBundle.message("help.section.why")));
            final String lines = MetricHelpRenderer.explanation(MethodMetrics.LINES_OF_CODE);
            assertFalse(lines, lines.contains(note));
            return null;
        });
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH,
                () -> MetricHelpRenderer.explanation(ClassMetrics.COUPLING_BETWEEN_OBJECTS));
        assertTrue(spanish, spanish.contains("no tienen valor en esta métrica"));
    }

    public void testSpanishExplanationUsesSpanishTexts() {
        final String html = StauLocale.withOverride(StauLocale.SPANISH,
                () -> MetricHelpRenderer.explanation(MethodMetrics.CYCLOMATIC_COMPLEXITY));
        assertTrue(html, html.contains("Qué mide"));
        assertTrue(html, html.contains("Complejidad ciclomática"));
    }

    public void testSearchableTextContainsAspectAndSummary() {
        english(() -> {
            final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            final String text = MetricHelpRenderer.searchableText(metric);
            assertTrue(text, text.contains(QualityAspect.COMPLEXITY.displayName()));
            assertFalse(text, text.contains("<code>"));
            return null;
        });
    }

    public void testPrebuiltProfileDescription() {
        english(() -> {
            final MetricsProfile complexity = new MetricsProfile("complexity", List.of());
            complexity.setPrebuiltId("complexity");
            final String html = MetricHelpRenderer.profileDescription(complexity);
            assertTrue(html, html.contains(MetricHelpBundle.message("profile.complexity.description")));
            assertTrue(html, html.contains(MetricHelpBundle.message("help.profile.when")));
            assertTrue(html, html.contains(MetricHelpBundle.message("profile.complexity.when")));
            return null;
        });
    }

    public void testUserProfileHasNoDescription() {
        assertEquals("", MetricHelpRenderer.profileDescription(new MetricsProfile("mine", List.of())));
    }

    public void testHeaderMarksThresholdsOfTheProfile() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        final String tooltip = english(() -> MetricHelpRenderer.headerTooltip(instance));
        assertTrue(tooltip, tooltip.contains("Higher is worse · Warning &gt; 12 (your profile) · Error &gt; 20"));
    }

    public void testHeaderOfAMetricOutsideTheCatalogShowsTheProfileThresholds() {
        final MetricInstance instance = new MetricInstance(UNKNOWN_METRIC);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(7));
        english(() -> {
            final String tooltip = MetricHelpRenderer.headerTooltip(instance);
            assertTrue(tooltip, tooltip.contains("<br>Warning &gt; 7 (your profile)</html>"));
            final String more = MetricHelpBundle.message("help.tooltip.more",
                    MetroBundle.message("ui.explanation.open-action"));
            assertFalse(tooltip, tooltip.contains(StringUtil.escapeXmlEntities(more)));
            return null;
        });
    }

    public void testCognitiveComplexityHelpExplainsTheDifferencesWithSonarQube() {
        final Metric metric = MethodMetrics.COGNITIVE_COMPLEXITY;
        final String english = english(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(english, english.contains("not comparable with SonarQube"));
        assertTrue(english, english.contains("<code>if (a ? b : c)</code> adds 3 here and 2 there"));
        assertTrue(english, english.contains("<code>return n &lt; 2 ? n : fib(n - 1) + fib(n - 2)</code> adds 2 here"
                + " and 1 there"));
        assertTrue(english, english.contains("<code>a &amp;&amp; (b &amp;&amp; c)</code> adds 2 here and 1 there"));
        assertTrue(english, english.contains("cannot be carried over"));
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(spanish, spanish.contains("no sean comparables con los de SonarQube"));
        assertTrue(spanish, spanish.contains("<code>if (a ? b : c)</code> suma 3 aquí y 2 allí"));
        assertTrue(spanish, spanish.contains("<code>return n &lt; 2 ? n : fib(n - 1) + fib(n - 2)</code> suma 2 aquí"
                + " y 1 allí"));
        assertTrue(spanish, spanish.contains("<code>a &amp;&amp; (b &amp;&amp; c)</code> suma 2 aquí y 1 allí"));
        assertTrue(spanish, spanish.contains("no se pueden trasladar tal cual"));
    }

    // Two if statements in a row have v(G) = 3 and 4 paths: that many test cases are enough for the branches, and not
    // for the paths, which NPath complexity counts
    public void testCyclomaticComplexityHelpPromisesTheBranchesAndNotThePaths() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final String english = english(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(english, english.contains("every branch of the method at least once, not every path"));
        assertFalse(english, english.contains("cover every path"));
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(spanish, spanish.contains("cada rama del método al menos una vez, no todos sus caminos"));
        assertFalse(spanish, spanish.contains("cubrir todos los caminos"));
    }

    // KotlinHierarchyTest has the values: the interfaces written in Kotlin are among those that descend from another
    public void testSubinterfacesHelpSaysThatTheKotlinOnesCount() {
        final Metric metric = InterfaceMetrics.NUM_SUBINTERFACES;
        final String english = english(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(english, english.contains("Kotlin interfaces count like those of Java; "));
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(spanish, spanish.contains("Las interfaces de Kotlin cuentan como las de Java; "));
    }
}
