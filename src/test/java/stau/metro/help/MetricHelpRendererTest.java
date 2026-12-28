package stau.metro.help;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.testFramework.ExtensionTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.catalog.Direction;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.catalog.QualityAspect;
import stau.metro.catalog.Reference;
import stau.metro.catalog.SharedNote;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.testutil.TestMetric;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class MetricHelpRendererTest extends BasePlatformTestCase {

    private static final Metric UNKNOWN_METRIC =
            new TestMetric("NotInCatalog", "Size & \"weight\"", "S<W>", MetricLevel.CLASS);
    private static final Pattern TAG = Pattern.compile("<(/?)([a-z0-9]+)[^>]*>");
    private static final Pattern EMPTY_SECTION = Pattern.compile("</h3>\\s*(<h3>|</body>)");
    // What a paragraph cannot hold: Swing's HTML kit closes it at any of them
    private static final Set<String> BLOCKS = Set.of("p", "ul", "li", "h2", "h3");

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

    // The header of a column keeps its four lines: name and aspect, summary, thresholds in force and how to open the
    // help
    public void testTheHeaderTooltipHasFourLines() {
        english(() -> {
            final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            assertEquals("<html><b>Cyclomatic Complexity</b> (v(G)) · Complexity"
                            + "<br>" + MetricCatalog.getInstance().conceptFor(metric).summary()
                            + "<br>Higher is worse · Warning &gt; 10 · Error &gt; 20"
                            + "<br><i>Right-click → Explain This Metric for details</i></html>",
                    MetricHelpRenderer.headerTooltip(new MetricInstance(metric)));
        });
    }

    public void testTooltipOmitsDirectionForNeutralMetric() {
        english(() -> {
            final String tooltip = MetricHelpRenderer.headerTooltip(new MetricInstance(neutralMetric()));
            assertFalse(tooltip, tooltip.contains("Higher is"));
            assertFalse(tooltip, tooltip.contains("Warning"));
            assertFalse(tooltip, tooltip.contains("Informative"));
            return null;
        });
    }

    private static Metric neutralMetric() {
        return CatalogTestSupport.builtInMetrics().stream()
                .filter(metric -> MetricCatalog.getInstance().conceptFor(metric).direction() == Direction.NEUTRAL)
                .findFirst()
                .orElseThrow();
    }

    // What the metric is, how to read a value, why it matters and, last, how it is counted
    public void testTheExplanationFollowsTheQuestionsOfTheReader() {
        english(() -> {
            final Metric metric = MethodMetrics.LINES_OF_CODE;
            final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
            final String html = MetricHelpRenderer.explanation(metric);
            assertTrue(html, html.startsWith("<html><body><h2>Lines of Code (LOC)</h2><p>Size · method</p><p>"
                    + concept.summary() + "</p><h3>How to read it</h3>"
                    + "<p>Higher is worse · No reference threshold</p>"));
            // the text may mark a link that keeps its level (MetricLinks), and the help does not show the mark
            final String interpretation = concept.interpretation().replace("!\"", "\"");
            assertInOrder(html, concept.summary(), "<h3>How to read it</h3>", interpretation,
                    "<h3>Why it matters</h3>", concept.purpose(), "<h3>How it is counted</h3>", concept.description(),
                    "<h3>Details</h3>", "<b>Totals:</b>", "<b>Also available for:</b>", "<h3>References</h3>");
            assertEquals("<p>" + concept.purpose() + "</p>", section(html, "help.section.why"));
            final String details = section(html, "help.section.details");
            assertTrue(details, details.endsWith("<p><b>Also available for:</b> class, interface</p>"));
            for (Reference reference : concept.references()) {
                assertTrue(html, html.contains("href=\"" + reference.url() + "\""));
            }
            // the three labelled lines of the former header
            for (String label : List.of("Aspect:", "Measured element:", "Type:")) {
                assertFalse(label, html.contains(label));
            }
            assertWellFormed(html);
        });
    }

    private static void assertInOrder(String html, String... parts) {
        int from = 0;
        for (String part : parts) {
            final int at = html.indexOf(part, from);
            assertTrue(part + " after " + from + " in " + html, at >= 0);
            from = at + part.length();
        }
    }

    // What a section of a help in English has under its heading, up to the next one; null if the help does not have
    // the section
    private static @Nullable String section(String html, String titleKey) {
        final String heading = "<h3>" + english(() -> MetricHelpBundle.message(titleKey)) + "</h3>";
        final int from = html.indexOf(heading);
        if (from < 0) {
            return null;
        }
        final int start = from + heading.length();
        final int next = html.indexOf("<h3>", start);
        return html.substring(start, next >= 0 ? next : html.indexOf("</body>", start));
    }

    // Every tag is closed in its turn, no paragraph holds a block and no heading is left without content
    private static void assertWellFormed(String html) {
        final Deque<String> open = new ArrayDeque<>();
        final Matcher tag = TAG.matcher(html);
        while (tag.find()) {
            final String name = tag.group(2);
            if (name.equals("br")) {
                continue;       // it has no end
            }
            if (!tag.group(1).isEmpty()) {
                assertEquals(tag.group() + " at " + tag.start() + " of " + html, open.peek(), name);
                open.pop();
            } else {
                assertFalse(tag.group() + " inside a paragraph, at " + tag.start() + " of " + html,
                        BLOCKS.contains(name) && open.contains("p"));
                open.push(name);
            }
        }
        assertTrue(open + " left open in " + html, open.isEmpty());
        assertFalse(html, EMPTY_SECTION.matcher(html).find());
        assertFalse(html, html.contains("<p></p>"));
        assertFalse(html, html.contains("\n"));
    }

    public void testTheHelpOfEveryMetricIsWellFormedInBothLanguages() {
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            assertWellFormed(english(() -> MetricHelpRenderer.explanation(metric)));
            assertWellFormed(spanish(() -> MetricHelpRenderer.explanation(metric)));
        }
    }

    public void testUnknownMetricGetsEscapedFallback() {
        english(() -> {
            final String html = MetricHelpRenderer.explanation(UNKNOWN_METRIC);
            assertEquals("<html><body><h2>Size &amp; &quot;weight&quot; (S&lt;W&gt;)</h2><p>class</p>"
                    + "<p>No description available for this metric.</p>"
                    + "<h3>Details</h3><p><b>Totals:</b> " + MetricHelpBundle.message("type.count.description")
                    + "</p></body></html>", html);
            final String tooltip = MetricHelpRenderer.headerTooltip(new MetricInstance(UNKNOWN_METRIC));
            assertTrue(tooltip, tooltip.contains("Size &amp;"));
            assertEquals("", MetricHelpRenderer.searchableText(UNKNOWN_METRIC));
            return null;
        });
    }

    // A metric outside the catalog can have thresholds of its own in the profile, and a row
    public void testTheHelpOfAnUnknownMetricShowsItsRowAndTheThresholdsOfTheProfile() {
        final MetricInstance instance = new MetricInstance(UNKNOWN_METRIC);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(7));
        final String html =
                english(() -> MetricHelpRenderer.explanation(instance, RowContext.of(instance, "p.C", 9)));
        assertInOrder(html, "<p>class</p>", "<p>No description available for this metric.</p>",
                "<b>p.C</b><br><b>9</b>: beyond the warning threshold (&gt; 7)</p>",
                "<h3>How to read it</h3><p>Warning &gt; 7 (custom threshold)</p>", "<h3>Details</h3>");
        assertWellFormed(html);
    }

    // With the Kotlin plugin, the help of a metric computed on the classes that Java sees says that the Kotlin scripts
    // and the Kotlin of other platforms have no value for it, where it says how the metric is counted, after what its
    // concept says of Kotlin. A help with nothing to say of Kotlin has no label for it
    public void testTheHelpOfAMetricOfTheJavaViewHasTheNoteOfKotlin() {
        english(() -> {
            final String note = MetricHelpBundle.find("help.kotlin.java-view");
            final String coupling = MetricHelpRenderer.explanation(ClassMetrics.COUPLING_BETWEEN_OBJECTS);
            final String counted = section(coupling, "help.section.counted");
            final String kotlin = MetricHelpBundle.find("concept.coupling-between-objects.kotlin");
            assertTrue(counted, counted.endsWith("<p><b>In Kotlin</b></p><p>" + kotlin + "</p><p>" + note + "</p>"));
            final String lines = MetricHelpRenderer.explanation(MethodMetrics.LINES_OF_CODE);
            assertFalse(lines, lines.contains(note));
            final String statements = MetricHelpRenderer.explanation(MethodMetrics.NUM_EXECUTABLE_STATEMENTS);
            assertFalse(statements, statements.contains("<b>In Kotlin</b>"));
            return null;
        });
        final String spanish = StauLocale.withOverride(StauLocale.SPANISH,
                () -> MetricHelpRenderer.explanation(ClassMetrics.COUPLING_BETWEEN_OBJECTS));
        assertInOrder(spanish, "<p><b>En Kotlin</b></p>", "<p>Los scripts de Kotlin");
        assertTrue(spanish, spanish.contains("no tienen valor en esta métrica"));
    }

    // The Kotlin part of the plugin is an optional dependency: without it no Kotlin code is measured, and the help
    // says nothing of Kotlin. The filter of the metrics still finds what it would say
    public void testWithoutTheKotlinSupportTheHelpHasNoKotlinPart() {
        final Metric metric = ClassMetrics.COUPLING_BETWEEN_OBJECTS;
        final MetricConcept concept = concept(metric, false, List.of(SharedNote.KOTLIN_INIT), null);
        final Map<String, String> texts = Map.of("summary", "Summary.", "description", "Rule.",
                "details", "<b>Not counted.</b> Nothing.", "kotlin", "A companion object counts.");
        ExtensionTestUtil.maskExtensions(LanguageSupport.EXTENSION_POINT_NAME, List.of(), getTestRootDisposable());
        english(() -> {
            final String html = MetricHelpRenderer.explanation(new MetricInstance(metric), null, concept, texts::get);
            assertEquals("<p>Rule.</p><p><b>Not counted.</b> Nothing.</p>", section(html, "help.section.counted"));
            assertFalse(html, html.contains("Kotlin"));
            assertWellFormed(html);
            final String real = MetricHelpRenderer.explanation(metric);
            assertFalse(real, real.contains(MetricHelpBundle.find("help.kotlin.java-view")));
            assertFalse(real, real.contains("<b>In Kotlin</b>"));

            final String searched = MetricHelpRenderer.searchableText(metric, concept, texts::get);
            assertTrue(searched, searched.contains("A companion object counts."));
            assertTrue(searched, searched.contains("The initialization of a class (<init>) is its primary"));
        });
    }

    public void testSpanishExplanationUsesSpanishTexts() {
        final String html = StauLocale.withOverride(StauLocale.SPANISH,
                () -> MetricHelpRenderer.explanation(MethodMetrics.CYCLOMATIC_COMPLEXITY));
        assertInOrder(html, "<h2>Complejidad ciclomática (v(G))</h2><p>Complejidad · método</p>",
                "<h3>Cómo leerla</h3><p>Más alto es peor · Aviso &gt; 10 · Error &gt; 20</p>",
                "<h3>Para qué sirve</h3>", "<h3>Cómo se cuenta</h3>", "<h3>Detalles</h3><p><b>Totales:</b> ",
                "<h3>Referencias</h3>", "Página completa en metrics.stau.me</a></li></ul></body></html>");
        assertWellFormed(html);
    }

    public void testSearchableTextContainsAspectAndSummary() {
        english(() -> {
            final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric);
            final String text = MetricHelpRenderer.searchableText(metric);
            assertTrue(text, text.startsWith(QualityAspect.COMPLEXITY.displayName() + " Number of independent paths"));
            assertFalse(text, text.contains("<code>"));
            assertFalse(text, text.contains("&amp;"));
            assertTrue(text, text.contains("in a chain of && or ||"));
            assertTrue(text, text.contains(MetricHelpRenderer.plainText(concept.interpretation())));
            assertTrue(text, text.contains(MetricHelpRenderer.plainText(concept.action())));
            assertTrue(text, text.contains(MetricHelpRenderer.plainText(concept.purpose())));
            return null;
        });
    }

    // The filter of the metrics searches all that the help says of the metric, wherever its texts have it, as plain
    // words: neither a paragraph, a list item nor a link joins or splits them
    public void testSearchableTextHasEveryTextOfTheHelpAsPlainText() {
        final Metric metric = PackageMetrics.LINES_OF_CODE_RECURSIVE;
        final MetricConcept concept = concept(metric, true, List.of(SharedNote.KOTLIN_FILE_CLASS), null);
        final Map<String, String> texts = Map.of("summary", "Lines of <code>source</code> text.",
                "description", "Counts lines.\nBlank ones do not count:<ul><li>empty</li><li>spaces</li></ul>",
                "details", "<b>Not counted.</b> See <a href=\"metric:method.ncloc\">Source Lines of Code</a>.",
                "kotlin", "KDoc counts.", "interpretation", "High is long.", "action", "Split it.",
                "purpose", "Effort.");
        final String note = english(() -> SharedNote.KOTLIN_FILE_CLASS.text());
        assertEquals("Encapsulation Kotlin only Lines of source text. High is long. Split it. Effort."
                        + " Counts lines. Blank ones do not count:"
                        + " empty spaces Not counted. See Source Lines of Code."
                        + " For a package it also includes its subpackages. A package without files of its own has a"
                        + " value only with them. KDoc counts. "
                        + StringUtil.unescapeXmlEntities(StringUtil.stripHtml(note, false)),
                english(() -> MetricHelpRenderer.searchableText(metric, concept, texts::get)));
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
        assertEquals("", MetricHelpRenderer.profileHelp(new MetricsProfile("mine", List.of())));
    }

    // The details of a profile are for the profiles dialog: under the combo of the Calculate Metrics dialog they
    // would be a wall of text
    public void testTheDetailsOfAProfileAreOnlyInItsHelp() {
        final MetricsProfile smells = new MetricsProfile("design-smells", List.of());
        smells.setPrebuiltId("design-smells");
        english(() -> {
            final String description = MetricHelpBundle.find("profile.design-smells.description");
            final String when = MetricHelpBundle.find("profile.design-smells.when");
            assertEquals("<html>" + description + "<br><b>When to use:</b> " + when + "</html>",
                    MetricHelpRenderer.profileDescription(smells));
            assertFalse(description, description.contains("God Class"));

            final String help = MetricHelpRenderer.profileHelp(smells);
            assertTrue(help, help.startsWith("<html><body><h2>Design smells</h2><p>" + description + "</p>"
                    + "<p><b>God Class</b>: class ATFD above 5, WMC 47 or more and TCC below 33%.</p>"
                    + "<p><b>Feature Envy</b>: "));
            assertTrue(help, help.contains("</p><p>The Summary names these smells in its <b>Smells</b> column"));
            assertTrue(help, help.endsWith("to 5.</p><p><b>When to use:</b> " + when + "</p></body></html>"));
            assertWellFormed(help);
        });
        final String spanish = spanish(() -> MetricHelpRenderer.profileHelp(smells));
        assertTrue(spanish, spanish.contains("<p><b>Clase dios</b>: ATFD de la clase mayor que 5"));
        assertTrue(spanish, spanish.contains("<p><b>Cuándo usarlo:</b> "));
    }

    public void testTheHelpOfAProfileWithoutDetailsHasItsDescriptionAndWhenToUseIt() {
        final MetricsProfile complexity = new MetricsProfile("complexity", List.of());
        complexity.setPrebuiltId("complexity");
        english(() -> assertEquals("<html><body><h2>Complexity metrics</h2><p>"
                        + MetricHelpBundle.find("profile.complexity.description") + "</p><p><b>When to use:</b> "
                        + MetricHelpBundle.find("profile.complexity.when") + "</p></body></html>",
                MetricHelpRenderer.profileHelp(complexity)));
    }

    public void testHeaderMarksThresholdsOfTheProfile() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        final String tooltip = english(() -> MetricHelpRenderer.headerTooltip(instance));
        assertTrue(tooltip, tooltip.contains("Higher is worse · Warning &gt; 12 (custom threshold) · Error &gt; 20"));
    }

    public void testHeaderOfAMetricOutsideTheCatalogShowsTheProfileThresholds() {
        final MetricInstance instance = new MetricInstance(UNKNOWN_METRIC);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(7));
        english(() -> {
            final String tooltip = MetricHelpRenderer.headerTooltip(instance);
            assertTrue(tooltip, tooltip.contains("<br>Warning &gt; 7 (custom threshold)</html>"));
            final String more = MetricHelpBundle.message("help.tooltip.more",
                    MetroBundle.message("ui.explanation.open-action"));
            assertFalse(tooltip, tooltip.contains(StringUtil.escapeXmlEntities(more)));
            return null;
        });
    }

    // The cell is painted with the thresholds of the profile, and the help shows those, as the header of the column
    // does: not the reference ones when the profile has its own or has them off
    public void testTheHelpShowsTheThresholdsInForce() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricInstance instance = new MetricInstance(metric);
        english(() -> {
            final String reference =
                    "<h3>How to read it</h3><p>Higher is worse · Warning &gt; 10 · Error &gt; 20</p>";
            assertTrue(MetricHelpRenderer.explanation(metric).contains(reference));
            assertTrue(MetricHelpRenderer.explanation(instance, null).contains(reference));

            instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
            final String custom = MetricHelpRenderer.explanation(instance, null);
            assertTrue(custom, custom.contains("<h3>How to read it</h3>"
                    + "<p>Higher is worse · Warning &gt; 12 (custom threshold) · Error &gt; 20</p>"));
            // the shortcut for a metric alone knows no profile
            assertTrue(MetricHelpRenderer.explanation(metric).contains(reference));

            instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, ThresholdSetting.OFF);
            instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, ThresholdSetting.OFF);
            final String off = MetricHelpRenderer.explanation(instance, null);
            assertTrue(off, off.contains("<h3>How to read it</h3><p>Higher is worse · Thresholds off</p>"));

            final String none = MetricHelpRenderer.explanation(ClassMetrics.PERCENT_METHODS_JAVADOCED);
            assertTrue(none, none.contains("<h3>How to read it</h3><p>Higher is better · No reference threshold</p>"));
        });
    }

    // Most metrics have no good or bad direction, and their help says so where the others have their thresholds
    public void testTheHelpOfANeutralMetricSaysThatItIsInformative() {
        final Metric neutral = neutralMetric();
        final String english = english(() -> MetricHelpRenderer.explanation(neutral));
        assertTrue(english, english.contains("<h3>How to read it</h3><p>Informative: no good or bad direction</p>"));
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(neutral));
        assertTrue(spanish, spanish.contains("<h3>Cómo leerla</h3><p>Informativa: sin dirección buena ni mala</p>"));

        // without an interpretation, that line is all there is to read
        final Map<String, String> texts = Map.of("summary", "Summary.", "description", "Rule.");
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(neutral);
        assertEquals("<p>Informative: no good or bad direction</p>", section(english(() ->
                MetricHelpRenderer.explanation(new MetricInstance(neutral), null, concept, texts::get)),
                "help.section.read"));
    }

    // A profile may give a threshold to a metric that the catalog gives no direction. A value beyond it is marked, as
    // the line of the row says: the help has then the thresholds of the header, and does not call the metric
    // informative
    public void testTheHelpOfANeutralMetricWithAThresholdOfTheProfileDoesNotCallItInformative() {
        final Metric metric = ClassMetrics.CLASS_SIZE_ATTRIBUTES;
        assertEquals(Direction.NEUTRAL, MetricCatalog.getInstance().conceptFor(metric).direction());
        final MetricInstance instance = new MetricInstance(metric);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(10));

        final String english =
                english(() -> MetricHelpRenderer.explanation(instance, RowContext.of(instance, "p.C", 25)));
        assertTrue(english, english.contains("<b>p.C</b><br><b>25</b>: beyond the warning threshold (&gt; 10)</p>"));
        assertTrue(english, english.contains("<h3>How to read it</h3><p>Warning &gt; 10 (custom threshold)</p>"));
        assertFalse(english, english.contains("Informative"));
        final String header = english(() -> MetricHelpRenderer.headerTooltip(instance));
        assertTrue(header, header.contains("<br>Warning &gt; 10 (custom threshold)<br>"));
        assertWellFormed(english);

        final String spanish =
                spanish(() -> MetricHelpRenderer.explanation(instance, RowContext.of(instance, "p.C", 25)));
        assertTrue(spanish, spanish.contains("<b>p.C</b><br><b>25</b>: rebasa el umbral de aviso (&gt; 10)</p>"));
        assertTrue(spanish, spanish.contains("<h3>Cómo leerla</h3><p>Aviso &gt; 10 (umbral propio)</p>"));
        assertFalse(spanish, spanish.contains("Informativa"));
    }

    // Opened from a row, the help has the element and what its thresholds say of its value, after what the metric counts
    // and in a paragraph apart; opened from a header or from the profiles dialog, it has no such line
    public void testTheHelpOpenedFromARowShowsTheElementAndItsValue() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricInstance instance = new MetricInstance(metric);
        final String summary = english(() -> MetricCatalog.getInstance().conceptFor(metric).summary());
        english(() -> {
            final String error = MetricHelpRenderer.explanation(instance,
                    RowContext.of(instance, "p.Parser.<init>(List<String>)", 25));
            assertTrue(error, error.contains("</h2><p>Complexity · method</p>"
                    + "<p>" + summary + "</p>"
                    + "<p style=\"margin-top: 8px\"><b>p.Parser.&lt;init&gt;(List&lt;String&gt;)</b><br><b>25</b>: beyond the error threshold (&gt; 20)</p>"
                    + "<h3>How to read it</h3>"));
            assertWellFormed(error);

            final String ok = MetricHelpRenderer.explanation(instance, RowContext.of(instance, "p.C.m()", 4));
            assertTrue(ok, ok.contains("<b>p.C.m()</b><br><b>4</b>: not beyond any threshold (warning &gt; 10, "
                    + "error &gt; 20)</p>"));

            final String none = MetricHelpRenderer.explanation(instance, null);
            assertTrue(none, none.contains("</h2><p>Complexity · method</p><p>" + summary + "</p>"));
            assertEquals(none, MetricHelpRenderer.explanation(metric));
        });
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(11));
        final String spanish = spanish(
                () -> MetricHelpRenderer.explanation(instance, RowContext.of(instance, "p.C.m()", 12)));
        assertTrue(spanish, spanish.contains("<b>p.C.m()</b><br><b>12</b>: rebasa el umbral de aviso (&gt; 11)</p>"));

        // a metric without thresholds: the value alone
        final MetricInstance lines = new MetricInstance(MethodMetrics.LINES_OF_CODE);
        final String plain = english(
                () -> MetricHelpRenderer.explanation(lines, RowContext.of(lines, "p.C.m()", 1500)));
        assertTrue(plain, plain.contains("<b>p.C.m()</b><br><b>1,500</b></p>"));
    }

    // The results call the metric by its abbreviation, which some names have already: not "NPath Complexity (NPath)"
    public void testTheNameHasTheAbbreviationOnlyOnce() {
        english(() -> {
            assertEquals("Cyclomatic Complexity (v(G))",
                    MetricHelpRenderer.nameWithAbbreviation(MethodMetrics.CYCLOMATIC_COMPLEXITY));
            assertEquals("NPath Complexity",
                    MetricHelpRenderer.nameWithAbbreviation(MethodMetrics.NPATH_COMPLEXITY));
            assertTrue(MetricHelpRenderer.explanation(MethodMetrics.NPATH_COMPLEXITY)
                    .contains("<h2>NPath Complexity</h2>"));
            assertTrue(MetricHelpRenderer.headerTooltip(new MetricInstance(MethodMetrics.NPATH_COMPLEXITY))
                    .startsWith("<html><b>NPath Complexity</b> · "));
        });
        assertEquals("Complejidad NPath",
                spanish(() -> MetricHelpRenderer.nameWithAbbreviation(MethodMetrics.NPATH_COMPLEXITY)));
    }

    // "1.000" next to "1000" reads as one with three decimals: the texts write the numbers as the thresholds
    public void testTheTextsGroupTheDigitsAsTheThresholds() {
        for (Metric metric : List.of(MethodMetrics.NPATH_COMPLEXITY, ClassMetrics.MAXIMUM_NPATH_COMPLEXITY)) {
            final String english = english(() -> MetricHelpRenderer.explanation(metric));
            assertTrue(english, english.contains("Error &gt; 1,000") && english.contains("Above 1,000"));
            assertFalse(english, english.contains("1000"));
            final String spanish = spanish(() -> MetricHelpRenderer.explanation(metric));
            assertTrue(spanish, spanish.contains("Error &gt; 1.000") && spanish.contains("Por encima de 1.000"));
            assertFalse(spanish, spanish.contains("1000"));
        }
    }

    private static MetricConcept concept(Metric metric, boolean kotlinOnly, List<SharedNote> notes,
                                         @Nullable String page, Reference... references) {
        return new MetricConcept("test", QualityAspect.ENCAPSULATION, Direction.HIGHER_IS_WORSE, false,
                List.of(metric.getId()), Map.of(), List.of(references), kotlinOnly, notes, page);
    }

    private static String explain(Metric metric, MetricConcept concept, Map<String, String> texts) {
        return english(() -> MetricHelpRenderer.explanation(new MetricInstance(metric), null, concept, texts::get));
    }

    // Only the summary and the counting rule are required: a section whose text the concept does not have is left
    // out with its heading
    public void testASectionWithoutTextIsLeftOut() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricConcept concept = concept(metric, false, List.of(), null);
        final String least = explain(metric, concept, Map.of("summary", "Summary.", "description", "Rule."));
        final String totals = english(() -> MetricHelpBundle.message("type.count.description"));
        assertEquals("<html><body><h2>Cyclomatic Complexity (v(G))</h2><p>Encapsulation · method</p><p>Summary.</p>"
                + "<h3>How to read it</h3><p>Higher is worse · Warning &gt; 10 · Error &gt; 20</p>"
                + "<h3>How it is counted</h3><p>Rule.</p>"
                + "<h3>Details</h3><p><b>Totals:</b> " + totals + "</p></body></html>", least);
        assertWellFormed(least);

        final String all = explain(metric, concept, Map.of("summary", "Summary.", "description", "Rule.",
                "details", "<b>Not counted.</b> Lambdas.", "kotlin", "<code>when</code> entries add 1.",
                "interpretation", "Above 10 it is hard.", "action", "Extract methods.", "purpose", "Tests."));
        assertInOrder(all, "<p>Summary.</p>",
                "<h3>How to read it</h3><p>Higher is worse · Warning &gt; 10 · Error &gt; 20</p>"
                        + "<p>Above 10 it is hard.</p>",
                "<h3>What to do</h3><p>Extract methods.</p>",
                "<h3>Why it matters</h3><p>Tests.</p>",
                "<h3>How it is counted</h3><p>Rule.</p><p><b>Not counted.</b> Lambdas.</p>"
                        + "<p><b>In Kotlin</b></p><p><code>when</code> entries add 1.</p>",
                "<h3>Details</h3>");
        assertWellFormed(all);

        // a blank text is no text
        final String blank = explain(metric, concept,
                Map.of("summary", "Summary.", "description", "Rule.", "action", " ", "purpose", "\n"));
        assertEquals(least, blank);
    }

    // A line break of a text starts a paragraph, and a list is a block of its own: a <p> cannot hold a <ul>
    public void testATextIsShownAsItsParagraphsAndLists() {
        assertEquals(List.of("<p>One.</p>"), MetricHelpRenderer.blocks("One."));
        assertEquals(List.of("<p>One.</p>", "<p><b>Two.</b> More.</p>"),
                MetricHelpRenderer.blocks("One.\n<b>Two.</b> More."));
        assertEquals(List.of("<p>One.</p>", "<p>Two.</p>"), MetricHelpRenderer.blocks(" One. \r\n\n  Two.\n"));
        assertEquals(List.of("<p>Cases:</p>", "<ul><li>a</li><li>b</li></ul>", "<p>End.</p>"),
                MetricHelpRenderer.blocks("Cases:\n<ul><li>a</li><li>b</li></ul>\nEnd."));
        assertEquals(List.of("<p>Cases:</p>", "<ul><li>a</li><li>b</li></ul>", "<p>end.</p>"),
                MetricHelpRenderer.blocks("Cases: <ul><li>a</li><li>b</li></ul> end."));
        assertEquals(List.of("<ul> <li>a</li> <li>b</li> </ul>"),
                MetricHelpRenderer.blocks("<ul>\n<li>a</li>\n<li>b</li>\n</ul>"));
        assertEquals(List.of("<ul><li>a<ul><li>b</li></ul></li></ul>", "<p>End.</p>"),
                MetricHelpRenderer.blocks("<ul><li>a<ul><li>b</li></ul></li></ul>End."));
        assertEquals(List.of("<ul><li>a</li></ul>", "<ul><li>b</li></ul>"),
                MetricHelpRenderer.blocks("<ul><li>a</li></ul><ul><li>b</li></ul>"));
        // a list left open, and a tag that closes none
        assertEquals(List.of("<p>One.</p>", "<ul><li>a</li>"), MetricHelpRenderer.blocks("One.<ul><li>a</li>"));
        assertEquals(List.of("<p>One.</p>", "<p>Two.</p>"), MetricHelpRenderer.blocks("One.</ul>Two."));
        assertEquals(List.of(), MetricHelpRenderer.blocks(" \n "));

        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final String html = explain(metric, concept(metric, false, List.of(), null), Map.of(
                "summary", "Summary.",
                "description", "Adds 1 for:\n<ul><li><code>if</code></li><li>loops</li></ul>\nNothing else.",
                "details", "<b>Not counted.</b> Lambdas.\n<b>No value.</b> Abstract methods.",
                "interpretation", "Above 10 it is hard.\nAbove 20, worse.",
                "purpose", "Tests.\nDefects."));
        assertEquals("<p>Higher is worse · Warning &gt; 10 · Error &gt; 20</p><p>Above 10 it is hard.</p>"
                + "<p>Above 20, worse.</p>", section(html, "help.section.read"));
        assertEquals("<p>Tests.</p><p>Defects.</p>", section(html, "help.section.why"));
        assertEquals("<p>Adds 1 for:</p><ul><li><code>if</code></li><li>loops</li></ul><p>Nothing else.</p>"
                        + "<p><b>Not counted.</b> Lambdas.</p><p><b>No value.</b> Abstract methods.</p>",
                section(html, "help.section.counted"));
        assertWellFormed(html);
    }

    // A reference to another metric is a link to its help; to a metric that is not registered, such as one of Kotlin
    // while the Kotlin plugin is disabled, only its name
    public void testALinkToAMetricThatIsNotRegisteredIsLeftAsItsText() {
        assertEquals(List.of("<p>Use <a href=\"metric:method.ncloc\">Source Lines of Code</a> instead.</p>"),
                MetricHelpRenderer.blocks("Use <a href=\"metric:method.ncloc\">Source Lines of Code</a> instead."));
        assertEquals(List.of("<p>Use Lines of Magic and <a href=\"metric:class.wmc\">WMC</a>.</p>"),
                MetricHelpRenderer.blocks("Use <a href=\"metric:method.no-such-metric\">Lines of Magic</a> and"
                        + " <a href=\"metric:class.wmc\">WMC</a>."));
    }

    // The text of a concept is one for all its levels, and names the metric of one of them
    public void testALinkGoesToTheMetricOfTheLevelShown() {
        final String text = "Divides <a href=\"metric:package.loc-test\">Lines of Code (test code)</a> by the sum.";
        assertEquals("Divides <a href=\"metric:package.loc-test\">Lines of Code (test code)</a> by the sum.",
                described("package.test-ratio", text));
        assertEquals("Divides <a href=\"metric:module.loc-test\">Lines of Code (test code)</a> by the sum.",
                described("module.test-ratio", text));
        assertEquals("Divides <a href=\"metric:project.loc-test\">Lines of Code (test code)</a> by the sum.",
                described("project.test-ratio", text));

        // under its own name, which says that it includes the subpackages
        final Metric recursive = metric("package-recursive.loc-test");
        final String english = english(recursive::getDisplayName);
        assertFalse(english, english.equals("Lines of Code (test code)"));
        assertEquals("Divides <a href=\"metric:package-recursive.loc-test\">" + english + "</a> by the sum.",
                described("package-recursive.loc-product", text));
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(
                new MetricInstance(metric("package-recursive.loc-product")), null,
                MetricCatalog.getInstance().conceptFor("package-recursive.loc-product"),
                Map.of("summary", "Resumen.", "description",
                        "Es <a href=\"metric:package.loc-test\">Líneas de código (tests)</a>.")::get));
        assertTrue(spanish, spanish.contains("<p>Es <a href=\"metric:package-recursive.loc-test\">"
                + spanish(recursive::getDisplayName) + "</a>.</p>"));
    }

    // The lines of code are two concepts: those of a method or a class, and those of the levels above
    public void testALinkGoesToTheMetricOfTheLevelShownInAnotherConcept() {
        final String lines = "See <a href=\"metric:method.loc\">Lines of Code</a>.";
        assertEquals("See <a href=\"metric:class.loc\">Lines of Code</a>.", described("class.cloc", lines));
        assertEquals("See <a href=\"metric:package.loc\">Lines of Code</a>.", described("package.cloc", lines));
        assertEquals("See <a href=\"metric:project.loc\">Lines of Code</a>.", described("project.cloc", lines));
        final String recursive = english(metric("package-recursive.loc")::getDisplayName);
        assertEquals("See <a href=\"metric:package-recursive.loc\">" + recursive + "</a>.",
                described("package-recursive.cloc", lines));
    }

    // No metric of the level shown, or a text that speaks of another level
    public void testALinkThatHasNoOtherLevelToGoTo() {
        final String statements = "The largest <a href=\"metric:method.statements\">Statements</a> of its methods.";
        assertEquals("The largest <a href=\"metric:class.statements\">Statements</a> of its methods.",
                described("class.cloc", statements));
        assertEquals(statements, described("project.cloc", statements));
        assertEquals(statements, described("class.osmax", statements));
        assertEquals("See Magic.",
                described("class.cloc", "See <a href=\"metric:method.no-such-metric\">Magic</a>."));
    }

    // The two sentences of the catalog that are about one level in the help of the others too. The mark is not shown
    public void testALinkThatKeepsItsLevel() {
        final String method = "To judge whether a method is too long, use"
                + " <a href=\"metric:method.ncloc%s\">Source Lines of Code</a>.";
        final String classes = "To compare classes of different sizes, use"
                + " <a href=\"metric:class.not-null-assertion-density%s\">Not-Null Assertion Density</a>.";
        for (String shown : List.of("method.loc", "class.loc", "interface.loc")) {
            assertEquals(shown, method.formatted(""), described(shown, method.formatted("!")));
        }
        for (String shown : List.of("method.not-null-assertions", "class.not-null-assertions")) {
            assertEquals(shown, classes.formatted(""), described(shown, classes.formatted("!")));
        }
        // without it, they would go to the level shown
        assertTrue(described("class.loc", method.formatted("")).contains("\"metric:class.ncloc\""));
        assertTrue(described("method.not-null-assertions", classes.formatted(""))
                .contains("\"metric:method.not-null-assertion-density\""));
    }

    private static Metric metric(String id) {
        return Objects.requireNonNull(MetricsProfileRepository.getInstance().getMetric(id), id);
    }

    // What the help of the metric shows in the place of the description of its concept
    private static String described(String metricId, String description) {
        final String html = explain(metric(metricId), MetricCatalog.getInstance().conceptFor(metricId),
                Map.of("summary", "Summary.", "description", description));
        final String counted = section(html, "help.section.counted");
        return counted.substring("<p>".length(), counted.indexOf("</p>"));
    }

    // Only Kotlin code has a value: the header says so, and what the help says of Kotlin needs no label
    public void testTheHelpOfAConceptOfKotlinAloneSaysSoInItsHeader() {
        final Metric metric = ClassMetrics.COUPLING_BETWEEN_OBJECTS;
        final Map<String, String> texts =
                Map.of("summary", "Summary.", "description", "Rule.", "kotlin", "An object counts.");
        final String kotlinOnly = explain(metric, concept(metric, true, List.of(SharedNote.KOTLIN_FILE_CLASS), null),
                texts);
        assertTrue(kotlinOnly, kotlinOnly.contains("</h2><p>Encapsulation · class · Kotlin only</p><p>Summary.</p>"));
        final String counted = section(kotlinOnly, "help.section.counted");
        assertTrue(counted, counted.startsWith("<p>Rule.</p><p>An object counts.</p><p>The top-level functions"));
        assertFalse(counted, counted.contains("<b>In Kotlin</b>"));
        assertWellFormed(kotlinOnly);

        final String both = explain(metric, concept(metric, false, List.of(), null), texts);
        assertTrue(both, both.contains("</h2><p>Encapsulation · class</p><p>Summary.</p>"));
        assertFalse(both, both.contains("Kotlin only"));
        assertTrue(both, both.contains("<p>Rule.</p><p><b>In Kotlin</b></p><p>An object counts.</p>"));

        final String spanish = spanish(() -> MetricHelpRenderer.explanation(new MetricInstance(metric), null,
                concept(metric, true, List.of(), null), texts::get));
        assertTrue(spanish, spanish.contains("</h2><p>Encapsulación · clase · Solo Kotlin</p>"));
    }

    // What the initialization of a class is, and the row of the functions of a file, are written once for every
    // concept that needs them, and shown once after what the concept says of Kotlin
    public void testTheSharedNotesOfAConceptAreShownOnceInItsKotlinPart() {
        final Metric metric = MethodMetrics.LINES_OF_CODE;
        final Map<String, String> texts = Map.of("summary", "Summary.", "description", "Rule.",
                "kotlin", "The initialization of the class (<code>&lt;init&gt;</code>) counts as one method.");
        english(() -> {
            final String init = SharedNote.KOTLIN_INIT.text();
            final String fileClass = SharedNote.KOTLIN_FILE_CLASS.text();
            assertTrue(init, init.startsWith("The initialization of a class (<code>&lt;init&gt;</code>) is its"));
            final List<SharedNote> notes =
                    List.of(SharedNote.KOTLIN_INIT, SharedNote.KOTLIN_FILE_CLASS, SharedNote.KOTLIN_INIT);
            final String html = explain(metric, concept(metric, false, notes, null), texts);
            assertEquals("<p>Rule.</p><p><b>In Kotlin</b></p>"
                            + "<p>The initialization of the class (<code>&lt;init&gt;</code>) counts as one method.</p>"
                            + "<p>" + init + "</p><p>" + fileClass + "</p>",
                    section(html, "help.section.counted"));
            assertWellFormed(html);

            // the notes alone, and with the note of the language support after them
            final Map<String, String> least = Map.of("summary", "Summary.", "description", "Rule.");
            assertEquals("<p>Rule.</p><p><b>In Kotlin</b></p><p>" + fileClass + "</p>", section(explain(metric,
                    concept(metric, false, List.of(SharedNote.KOTLIN_FILE_CLASS), null), least),
                    "help.section.counted"));
            final Metric javaView = ClassMetrics.COUPLING_BETWEEN_OBJECTS;
            assertEquals("<p>Rule.</p><p><b>In Kotlin</b></p><p>" + init + "</p><p>"
                    + MetricHelpBundle.find("help.kotlin.java-view") + "</p>", section(explain(javaView,
                    concept(javaView, false, List.of(SharedNote.KOTLIN_INIT), null), least), "help.section.counted"));
            // nothing about Kotlin: no label
            assertEquals("<p>Rule.</p>",
                    section(explain(metric, concept(metric, false, List.of(), null), least), "help.section.counted"));
        });
        final String spanish = spanish(() -> SharedNote.KOTLIN_FILE_CLASS.text());
        assertTrue(spanish, spanish.contains("<code>p.UtilsKt</code> para <code>p/Utils.kt</code>"));
    }

    // The last reference is the page of the concept at the site of the metrics, for the concepts that have one
    public void testTheReferencesEndWithThePageOfTheConcept() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final Map<String, String> texts = Map.of("summary", "Summary.", "description", "Rule.");
        final Reference reference = new Reference("McCabe & others", "https://example.org/a?b=1&c=2");
        final String page = "metricas/complexity/cyclomatic-complexity";

        assertEquals("<ul><li><a href=\"https://example.org/a?b=1&amp;c=2\">McCabe &amp; others</a></li>"
                        + "<li><a href=\"https://metrics.stau.me/metricas/complexity/cyclomatic-complexity/\">"
                        + "Full page at metrics.stau.me (in Spanish)</a></li></ul>",
                section(explain(metric, concept(metric, false, List.of(), page, reference), texts),
                        "help.section.references"));
        assertEquals("<ul><li><a href=\"https://metrics.stau.me/metricas/complexity/cyclomatic-complexity/\">"
                        + "Full page at metrics.stau.me (in Spanish)</a></li></ul>",
                section(explain(metric, concept(metric, false, List.of(), page), texts), "help.section.references"));
        assertEquals("<ul><li><a href=\"https://example.org/a?b=1&amp;c=2\">McCabe &amp; others</a></li></ul>",
                section(explain(metric, concept(metric, false, List.of(), null, reference), texts),
                        "help.section.references"));
        assertNull(section(explain(metric, concept(metric, false, List.of(), null), texts),
                "help.section.references"));

        // the catalog gives the essential metrics their page
        final String real = english(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(real, real.endsWith("<li><a href=\"https://metrics.stau.me/" + page + "/\">"
                + "Full page at metrics.stau.me (in Spanish)</a></li></ul></body></html>"));
    }

    // The row of a package of the recursive variant of a metric includes its subpackages: only its help says so
    public void testOnlyTheHelpOfARecursiveMetricSaysThatItIncludesTheSubpackages() {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(PackageMetrics.LINES_OF_CODE);
        assertSame(concept, MetricCatalog.getInstance().conceptFor(PackageMetrics.LINES_OF_CODE_RECURSIVE));
        final Map<String, String> texts = Map.of("summary", "Summary.", "description", "Rule.",
                "details", "<b>Not counted.</b> Blank lines.", "kotlin", "KDoc counts.");
        english(() -> {
            // the note that the concept asks for in the catalog
            final String scripts = "<p>" + SharedNote.KOTLIN_SCRIPTS.text() + "</p>";
            assertEquals("<p>Rule.</p><p><b>Not counted.</b> Blank lines.</p>"
                            + "<p>For a package it also includes its subpackages. A package without files of its own"
                            + " has a value only with them.</p>"
                            + "<p><b>In Kotlin</b></p><p>KDoc counts.</p>" + scripts,
                    section(explain(PackageMetrics.LINES_OF_CODE_RECURSIVE, concept, texts), "help.section.counted"));
            assertEquals("<p>Rule.</p><p><b>Not counted.</b> Blank lines.</p>"
                            + "<p><b>In Kotlin</b></p><p>KDoc counts.</p>" + scripts,
                    section(explain(PackageMetrics.LINES_OF_CODE, concept, texts), "help.section.counted"));
            final String sentence = "<p>For a package it also includes its subpackages. A package without files of its"
                    + " own has a value only with them.</p>";
            assertTrue(MetricHelpRenderer.explanation(PackageMetrics.LINES_OF_CODE_RECURSIVE).contains(sentence));
            assertFalse(MetricHelpRenderer.explanation(PackageMetrics.LINES_OF_CODE).contains(sentence));
        });
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(PackageMetrics.LINES_OF_CODE_RECURSIVE));
        assertTrue(spanish, spanish.contains("<p>En un paquete incluye también sus subpaquetes. Un paquete sin"
                + " ficheros propios solo tiene valor con ellos.</p>"));
    }

    // What the Total and Average rows of the table show for the metric, which its kind decides
    public void testTheDetailsSayWhatTheTotalsOfTheTableShow() {
        english(() -> {
            assertEquals("<p><b>Totals:</b> with more than one row, the table adds the values up in the Total row and"
                            + " shows their mean in the Average row.</p>",
                    section(MetricHelpRenderer.explanation(MethodMetrics.CYCLOMATIC_COMPLEXITY),
                            "help.section.details"));
            final String score = section(MetricHelpRenderer.explanation(MethodMetrics.NUM_PARAMETERS),
                    "help.section.details");
            assertTrue(score, score.startsWith("<p><b>Totals:</b> the values cannot be combined across rows, so the"
                    + " Total and Average rows stay empty.</p>"));
            final String recursive = section(MetricHelpRenderer.explanation(PackageMetrics.LINES_OF_CODE_RECURSIVE),
                    "help.section.details");
            assertTrue(recursive, recursive.startsWith("<p><b>Totals:</b> the row of a package includes its"
                    + " subpackages, so adding the rows up would count the same code several times."));
        });
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(MethodMetrics.NUM_PARAMETERS));
        assertTrue(spanish, spanish.contains("<h3>Detalles</h3><p><b>Totales:</b> los valores no se pueden combinar"
                + " entre filas, así que las filas Total y Media quedan vacías.</p>"));
    }

    public void testCognitiveComplexityHelpExplainsTheDifferencesWithSonarQube() {
        final Metric metric = MethodMetrics.COGNITIVE_COMPLEXITY;
        final String english = english(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(english, english.contains("<b>Compared with SonarQube.</b> The values are not comparable"));
        assertTrue(english, english.contains("<code>if (a ? b : c)</code> adds 3 here and 2 there"));
        assertTrue(english, english.contains("<code>return n &lt; 2 ? n : fib(n - 1) + fib(n - 2)</code> adds 2 here"
                + " and 1 there"));
        assertTrue(english, english.contains("<code>a &amp;&amp; (b &amp;&amp; c)</code> adds 2 here and 1 there"));
        assertTrue(english, english.contains("do not expect them to match its warnings"));
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(spanish, spanish.contains("<b>Frente a SonarQube.</b> Los valores no son comparables"));
        assertTrue(spanish, spanish.contains("<code>if (a ? b : c)</code> suma 3 aquí y 2 allí"));
        assertTrue(spanish, spanish.contains("<code>return n &lt; 2 ? n : fib(n - 1) + fib(n - 2)</code> suma 2 aquí"
                + " y 1 allí"));
        assertTrue(spanish, spanish.contains("<code>a &amp;&amp; (b &amp;&amp; c)</code> suma 2 aquí y 1 allí"));
        assertTrue(spanish, spanish.contains("no esperes que coincidan con sus avisos"));
    }

    // How to read a value comes before how the metric is counted: the text that sends the reader to the differences
    // with SonarQube names the section that has them, which is below it
    public void testCognitiveComplexityHelpSendsTheReaderToTheSectionOfTheDifferences() {
        final Metric metric = MethodMetrics.COGNITIVE_COMPLEXITY;
        final String english = english(() -> MetricHelpRenderer.explanation(metric));
        assertInOrder(english, "<h3>How to read it</h3>", "The differences are listed under \"How it is counted\".",
                "<h3>How it is counted</h3>", "<b>Compared with SonarQube.</b>");
        assertFalse(english, english.contains("the differences above"));
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(metric));
        assertInOrder(spanish, "<h3>Cómo leerla</h3>", "Las diferencias están en «Cómo se cuenta».",
                "<h3>Cómo se cuenta</h3>", "<b>Frente a SonarQube.</b>");
        assertFalse(spanish, spanish.contains("las diferencias anteriores"));
    }

    // Two if statements in a row have v(G) = 3 and 4 paths: that many test cases are enough for the branches, and not
    // for the paths, which NPath complexity counts
    public void testCyclomaticComplexityHelpPromisesTheBranchesAndNotThePaths() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final String english = english(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(english, english.contains("to take every branch of the method at least once. That is every branch, not"
                + " every path."));
        assertFalse(english, english.contains("cover every path"));
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(spanish, spanish.contains("para recorrer cada rama del método al menos una vez. Son todas las ramas,"
                + " no todos los caminos."));
        assertFalse(spanish, spanish.contains("cubrir todos los caminos"));
    }

    // KotlinHierarchyTest has the values: the interfaces written in Kotlin are among those that descend from another
    public void testSubinterfacesHelpSaysThatTheKotlinOnesCount() {
        final Metric metric = InterfaceMetrics.NUM_SUBINTERFACES;
        final String english = english(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(english, english.contains("<p>Kotlin interfaces count like Java ones.</p>"));
        final String spanish = spanish(() -> MetricHelpRenderer.explanation(metric));
        assertTrue(spanish, spanish.contains("<p>Las interfaces de Kotlin cuentan como las de Java.</p>"));
    }
}
