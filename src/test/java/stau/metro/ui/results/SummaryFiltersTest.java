package stau.metro.ui.results;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.UIUtil;
import stau.metro.core.MetricLevel;
import stau.metro.frequency.ChangeFrequency;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotGroups;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.SmellTexts;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.testutil.HotSpotFixture;
import stau.metro.testutil.Tooltips;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.ui.results.HotSpotFilter.SeverityChoice;

import javax.swing.JComponent;
import javax.swing.JTextField;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// The line of filters above the hot spots of the Summary: what it offers, what it leaves and what it says.
public class SummaryFiltersTest extends BasePlatformTestCase {

    private static SummaryPanel panel() {
        return new SummaryPanel((level, element) -> null, (level, element) -> true);
    }

    private static SummaryPanel panel(List<HotSpot> hotSpots) {
        final SummaryPanel panel = panel();
        show(panel, hotSpots);
        return panel;
    }

    private static void show(SummaryPanel panel, List<HotSpot> hotSpots) {
        panel.show(new HotSpotReport(hotSpots, 850, true, false, 0), HotSpotFixture.TYPES);
    }

    // m00() is the worst
    private static List<HotSpot> many(int count) {
        final List<HotSpot> hotSpots = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            hotSpots.add(HotSpotFixture.method("p.Util.m" + String.format("%02d", i) + "()", 100 - i, Change.NONE));
        }
        return hotSpots;
    }

    // A warning for its lines
    private static HotSpot ofLines(String element) {
        return new HotSpot(MetricLevel.METHOD, element, List.of(new Crossing(MethodMetrics.LINES_OF_CODE, 90,
                new Limit(Side.ABOVE, ThresholdLevel.WARNING, 60, Source.REFERENCE), Severity.WARNING, 0.5)),
                Change.NONE);
    }

    private static List<String> rows(SummaryPanel panel) {
        final HotSpotTableModel model = (HotSpotTableModel) panel.hotSpotTable().getModel();
        final List<String> rows = new ArrayList<>();
        for (int row = 0; row < model.getRowCount(); row++) {
            rows.add("  ".repeat(model.depthAt(row)) + model.shownName(row));
        }
        return rows;
    }

    // It is there also when there is none, as nothing else says that the Summary finds design smells
    public void testTheSmellsNotMeasuredCanBeCalculated() {
        english(() -> {
            final List<String> asked = new ArrayList<>();
            final SummaryPanel panel = panel();
            panel.filters().setFindSmells(() -> asked.add("smells"));
            show(panel, many(3));
            final ChoiceLink<?> smells = panel.filters().smellLink();
            assertTrue(smells.isVisible());
            assertTrue(smells.isEnabled());
            assertEquals("Smell: not measured", smells.getText());

            final AnAction[] items = smells.choiceActions().getChildActionsOrStubs();
            assertEquals(1, items.length);
            assertEquals("Find Design Smells...", items[0].getTemplatePresentation().getText());
            items[0].actionPerformed(TestActionEvent.createTestEvent(items[0]));
            assertEquals(List.of("smells"), asked);

            panel.filters().setFindSmells(null);
            show(panel, many(3));
            assertTrue(smells.isVisible());
            assertFalse("there is nothing to choose", smells.isEnabled());
            assertEquals("Smell: none", smells.getText());
        });
        spanish(() -> {
            final SummaryPanel panel = panel();
            panel.filters().setFindSmells(() -> { });
            show(panel, many(3));
            assertEquals("Defecto de diseño: sin medir", panel.filters().smellLink().getText());
            assertEquals("Buscar defectos de diseño...", panel.filters().smellLink().choiceActions()
                    .getChildActionsOrStubs()[0].getTemplatePresentation().getText());
        });
    }

    // "Errors (3)", with a star the one chosen
    private static List<String> choices(ChoiceLink<?> link) {
        final List<String> texts = new ArrayList<>();
        for (AnAction action : link.choiceActions().getChildActionsOrStubs()) {
            if (action instanceof Separator separator) {
                texts.add("-- " + separator.getText());
            } else {
                texts.add((((ToggleAction) action).isSelected(TestActionEvent.createTestEvent(action)) ? "*" : "")
                        + action.getTemplatePresentation().getText());
            }
        }
        return texts;
    }

    private static void choose(ChoiceLink<?> link, String start) {
        for (AnAction action : link.choiceActions().getChildActionsOrStubs()) {
            if (action instanceof ToggleAction toggle && action.getTemplatePresentation().getText().startsWith(start)) {
                toggle.setSelected(TestActionEvent.createTestEvent(action), true);
                return;
            }
        }
        throw new AssertionError("No choice " + start + " in " + choices(link));
    }

    // A class whose method matches stays, open, with only the methods that match
    public void testTheNameKeepsTheMethodsThatMatchUnderTheirClass() {
        english(() -> {
            final SummaryPanel panel = panel(HotSpotFixture.nested());
            panel.filters().nameField().setText("verify");
            assertEquals(List.of("p.Big", "  verify()"), rows(panel));
            assertEquals("methods shown: 1 of 2 · the filters hide its own values",
                    panel.hotSpotTable().getValueAt(0, HotSpotTableModel.EXPLANATION_COLUMN));

            panel.filters().nameField().setText("util");
            assertEquals(List.of("p.Util", "  parse()", "  format()"), rows(panel));

            panel.filters().nameField().setText("");
            assertEquals(List.of("p.Util", "p.Big", "p.KKt.top()"), rows(panel));
        });
    }

    public void testTheGlobalLineIsOfTheRunAndTheLevelLinksOfWhatTheFiltersLeave() {
        english(() -> {
            final SummaryPanel panel = panel(HotSpotFixture.nested());
            assertFalse(panel.filters().shownCount().isVisible());

            choose(panel.filters().severityLink(), "Warnings");

            assertEquals("Hot spots: 6 of 850 elements · errors: 3", panel.globalLineText());
            assertEquals("Methods 3", panel.levelLink(MetricLevel.METHOD).getText());
            assertEquals("a link does not come and go", "Classes 0", panel.levelLink(MetricLevel.CLASS).getText());
            assertTrue(panel.filters().shownCount().isVisible());
            assertEquals("Shown: 3 of 6", panel.filters().shownCount().getCount().getText());
            assertEquals("Hidden hot spots: 3. Filters: Severity: warnings.",
                    Tooltips.shown(panel.filters().shownCount().getCount().getToolTipText()));

            panel.levelLink(MetricLevel.METHOD).doClick();
            assertEquals("Shown: 3 of 6", panel.filters().shownCount().getCount().getText());
            panel.filters().shownCount().getLink().doClick();
            assertEquals(6, ((HotSpotTableModel) panel.hotSpotTable().getModel()).hotSpotsInOrder().size());
            assertEquals("Severity: all", panel.filters().severityLink().getText());
            assertFalse(panel.filters().shownCount().isVisible());
        });
    }

    public void testEachLinkOffersWhatTheRunHasWithItsCounts() {
        english(() -> {
            final SummaryPanel panel = panel(HotSpotFixture.smelly());
            assertEquals(List.of("*All (6)", "Errors (3)", "Warnings (3)"), choices(panel.filters().severityLink()));
            assertEquals(List.of("*All (6)", "God Class (1)", "Feature Envy (2)", "Brain Method (1)",
                            "Dispersed Coupling (1)"),
                    choices(panel.filters().smellLink()));
            assertFalse("one metric is nothing to choose", panel.filters().metricLink().isVisible());

            choose(panel.filters().smellLink(), "Feature");
            assertEquals("Smell: Feature Envy", panel.filters().smellLink().getText());
            assertEquals(List.of("*All (2)", "Errors (2)", "Warnings (0)"), choices(panel.filters().severityLink()));
            assertEquals(List.of("p.Util", "  parse()", "p.Big", "  sign()"), rows(panel));

            assertEquals(List.of("*All (25)", "The 10 worst (10)"), choices(panel(many(25)).filters().severityLink()));
            assertFalse(panel(many(3)).filters().severityLink().isVisible());
        });
        spanish(() -> {
            final SummaryPanel panel = panel(HotSpotFixture.smelly());
            assertEquals("Gravedad: todas", panel.filters().severityLink().getText());
            assertEquals("Defecto de diseño: todos", panel.filters().smellLink().getText());
        });
    }

    public void testTheWorstTenAreShownWithTheirMethodsOpen() {
        english(() -> {
            final SummaryPanel panel = panel(many(25));
            choose(panel.filters().severityLink(), "The 10");
            assertEquals("Severity: the 10 worst", panel.filters().severityLink().getText());
            assertEquals(11, rows(panel).size());
            assertEquals("  m09()", rows(panel).get(10));
            assertEquals("Shown: 10 of 25", panel.filters().shownCount().getCount().getText());
        });
    }

    // The metrics of each category together, with their names; the link has room for the abbreviation only
    public void testTheMetricIsChosenAmongThoseBeyondAThreshold() {
        english(() -> {
            final List<HotSpot> hotSpots = new ArrayList<>(HotSpotFixture.nested());
            hotSpots.add(ofLines("p.Util.parse()"));
            hotSpots.add(ofLines("p.Util.long()"));
            final SummaryPanel panel = panel(hotSpots);
            assertTrue(panel.filters().metricLink().isVisible());
            final List<String> offered = choices(panel.filters().metricLink());
            assertEquals(offered.toString(), "*All (8)", offered.get(0));
            assertTrue(offered.toString(), offered.contains("Lines of Code · LOC (2)"));

            choose(panel.filters().metricLink(), "Lines of Code");
            assertEquals("Metric: LOC", panel.filters().metricLink().getText());
            assertEquals("Shown: 2 of 8", panel.filters().shownCount().getCount().getText());
        });
    }

    // Each key would build again the rows of thousands of hot spots, in the thread that takes the keys
    public void testWithManyHotSpotsTheNameWaitsForThePauseAndEnterDoesNot() {
        final SummaryPanel panel = panel();
        final Disposable lifetime = Disposer.newDisposable(getTestRootDisposable());
        panel.filters().setViewLifetime(lifetime);
        show(panel, many(SummaryFilterBar.HOT_SPOTS_THAT_WAIT));
        final JTextField field = panel.filters().nameField().getTextEditor();

        field.setText("m0");
        assertEquals("", panel.filters().filter().name());
        assertEquals(1, panel.filters().typing().getActiveRequestCount());
        panel.filters().typing().drainRequestsInTest();
        assertEquals("m0", panel.filters().filter().name());

        field.setText("m01");
        assertEquals("m0", panel.filters().filter().name());
        for (KeyListener listener : field.getKeyListeners()) {
            listener.keyPressed(new KeyEvent(field, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_ENTER, '\n'));
        }
        assertEquals("m01", panel.filters().filter().name());
        assertEquals("nothing is left to do", 0, panel.filters().typing().getActiveRequestCount());

        show(panel, many(20));
        field.setText("m02");
        assertEquals("few rows are built at once", "m02", panel.filters().filter().name());

        show(panel, many(SummaryFilterBar.HOT_SPOTS_THAT_WAIT));
        field.setText("m03");
        Disposer.dispose(lifetime);
        assertNull("the pause goes with the view", panel.filters().typing());
    }

    // An update, or a recalculation, brings other hot spots: a filter stays while it has something to find
    public void testTheFiltersSurviveAnUpdateWhileTheyMakeSense() {
        final SummaryPanel panel = panel(HotSpotFixture.smelly());
        panel.filters().nameField().setText("p.");
        choose(panel.filters().smellLink(), SmellTexts.name(DesignSmell.FEATURE_ENVY));
        panel.filters().setFilter(panel.filters().filter().withSeverity(SeverityChoice.ERRORS));

        show(panel, HotSpotFixture.smelly());
        assertEquals(new HotSpotFilter("p.", SeverityChoice.ERRORS, null, DesignSmell.FEATURE_ENVY),
                panel.filters().filter());
        assertEquals(4, rows(panel).size());

        show(panel, HotSpotFixture.nested());   // no smells now
        assertEquals(new HotSpotFilter("p.", SeverityChoice.ERRORS, null, null), panel.filters().filter());

        show(panel, List.of(HotSpotFixture.method("p.KKt.top()", 12, Change.NONE)));   // nor errors
        assertEquals(HotSpotFilter.NONE.withName("p."), panel.filters().filter());
        assertEquals("p.", panel.filters().nameField().getText());
        assertEquals(List.of("p.KKt.top()"), rows(panel));
    }

    // With nothing left the line stays, to change what was typed, and the message says what hides the hot spots
    public void testWithoutResultsTheFiltersStayAndTheMessageSaysWhy() {
        english(() -> {
            final SummaryPanel panel = panel(HotSpotFixture.nested());
            panel.filters().nameField().setText("nothing");
            choose(panel.filters().severityLink(), "Errors");

            assertEquals("No hot spot passes the filters: name 'nothing' · Severity: errors", panel.messageText());
            assertTrue(panel.filters().getComponent().isVisible());
            assertFalse(panel.hasHotSpots());
            assertTrue(panel.showAllLink().isVisible());

            panel.showAllLink().doClick();
            assertNull(panel.messageText());
            assertEquals("", panel.filters().nameField().getText());
            assertEquals(3, rows(panel).size());
        });
    }

    public void testOnlyChangedIsOneMoreFilter() {
        english(() -> {
            final SummaryPanel panel = panel();
            final List<Boolean> asked = new ArrayList<>();
            panel.setShowUnchanged(() -> {
                asked.add(true);
                panel.setOnlyChanged(false);
            });
            final List<HotSpot> hotSpots = HotSpotFixture.nested();
            panel.show(new HotSpotReport(hotSpots, 850, true, true, 0),
                    HotSpotGroups.group(hotSpots, HotSpotFixture.TYPES), List.of(),
                    Map.of(MetricLevel.METHOD, Set.of("p.Util.parse()", "p.Big.verify()")), true);
            assertEquals(List.of("p.Util", "p.Big"), rows(panel));
            assertEquals("Shown: 2 of 6", panel.filters().shownCount().getCount().getText());

            choose(panel.filters().severityLink(), "Errors");
            assertEquals(List.of("p.Util", "  parse()"), rows(panel));
            assertEquals("Hidden hot spots: 5. Filters: Severity: errors · Show Only Changed Rows.",
                    Tooltips.shown(panel.filters().shownCount().getCount().getToolTipText()));

            panel.showAllHotSpots();
            assertEquals(List.of(true), asked);
            assertEquals(3, rows(panel).size());
        });
    }

    public void testCopyAllAndNextHotSpotTakeWhatIsShown() {
        english(() -> {
            final SummaryPanel panel = panel(HotSpotFixture.nested());
            assertFalse(panel.markdownHeading().contains("Shown"));
            choose(panel.filters().severityLink(), "Warnings");

            final String markdown = panel.hotSpotTable().allAsMarkdown();
            assertTrue(markdown, markdown.startsWith(
                    "Hot spots: 6 of 850 elements · errors: 3 · Shown: 3 of 6 · Severity: warnings"));
            assertTrue(markdown, markdown.contains("p.Big.verify()"));
            assertFalse(markdown, markdown.contains("p.Big.sign()"));

            final List<String> visited = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                panel.hotSpotTable().selectHotSpot(true);
                visited.add(panel.selectedHotSpot().element());
            }
            assertEquals(List.of("p.Big.verify()", "p.KKt.top()", "p.Util.format()", "p.Big.verify()"), visited);
        });
    }

    // Pasted elsewhere, the rows would pass for all of them
    public void testTheCopySaysWhateverHidesHotSpots() {
        english(() -> {
            final SummaryPanel panel = panel(HotSpotFixture.nested());
            panel.levelLink(MetricLevel.CLASS).doClick();
            assertEquals(List.of("p.Big"), rows(panel));
            assertEquals("Hot spots: 6 of 850 elements · errors: 3 · Shown: 1 of 6 · Category: classes",
                    firstLine(panel));

            final List<HotSpot> hotSpots = HotSpotFixture.nested();
            final SummaryPanel compared = panel();
            compared.show(new HotSpotReport(hotSpots, 850, true, true, 0),
                    HotSpotGroups.group(hotSpots, HotSpotFixture.TYPES), List.of(),
                    Map.of(MetricLevel.METHOD, Set.of("p.Util.parse()", "p.Big.verify()")), true);
            assertTrue(firstLine(compared), firstLine(compared).endsWith(
                    " · Shown: 2 of 6 · Show Only Changed Rows"));

            compared.setOnlyChanged(false);
            assertFalse(firstLine(compared), firstLine(compared).contains("Shown"));
        });
    }

    private static String firstLine(SummaryPanel panel) {
        return panel.hotSpotTable().allAsMarkdown().lines().findFirst().orElseThrow();
    }

    public void testTheElementsShownAreGivenToAnExportOnlyWhenSomeAreHidden() {
        final SummaryPanel panel = panel(HotSpotFixture.nested());
        assertNull(panel.filteredElements());
        panel.filters().nameField().setText("Big");
        final Map<MetricLevel, List<String>> elements = panel.filteredElements();
        assertNotNull(elements);
        assertEquals(List.of("p.Big"), elements.get(MetricLevel.CLASS));
        assertEquals(List.of("p.Big.sign()", "p.Big.verify()"), elements.get(MetricLevel.METHOD));
        assertEquals(List.of(), elements.get(MetricLevel.PACKAGE));
    }

    // The commits come later, and the filters stay on what they left
    public void testTheCommitsDoNotUndoAFilter() {
        final SummaryPanel panel = panel(HotSpotFixture.nested());
        panel.filters().nameField().setText("verify");
        panel.showFrequency(new ChangeFrequency(LocalDate.of(2025, 12, 22),
                Map.of(MetricLevel.CLASS, Map.of("p.Big", 10)), List.of()));
        assertEquals(List.of("p.Big", "  verify()"), rows(panel));
    }

    // The filters may leave none when the commits come, and all of them again later
    public void testWhyTheCommitsWereNotCountedIsSaidWithoutHotSpotsInSight() {
        final SummaryPanel panel = panel(HotSpotFixture.nested());
        panel.filters().nameField().setText("nothing");
        assertEquals(List.of(), rows(panel));
        panel.showFrequency(new ChangeFrequency(null, Map.of(), List.of("a shallow clone")));
        panel.showAllHotSpots();
        assertTrue(panel.noticeStrips().stream().filter(NoticeStrip::hasToSay)
                .anyMatch(strip -> strip.lines().contains("a shallow clone")));
    }

    // In Spanish, the longest texts: at 900 pixels, one row without filters and another with all of them
    public void testTheLineIsOneRowAtTheUsualWidthAndWrapsWithFiltersOrWhenNarrow() {
        spanish(() -> {
            final List<HotSpot> hotSpots = new ArrayList<>(HotSpotFixture.smelly());
            hotSpots.addAll(many(400));
            hotSpots.add(ofLines("p.Util.long()"));
            final SummaryPanel panel = panel();
            show(panel, hotSpots);
            final JComponent line = panel.filters().getComponent();
            assertEquals(1, rowsAt(line, 900));

            panel.filters().setFilter(new HotSpotFilter("p.", SeverityChoice.WORST,
                    MethodMetrics.CYCLOMATIC_COMPLEXITY.getId(), DesignSmell.DISPERSED_COUPLING));
            show(panel, hotSpots);
            for (Component component : line.getComponents()) {
                assertTrue(component.toString(), component.isVisible());
            }
            assertEquals("Mostrados: 1 de 407", panel.filters().shownCount().getCount().getText());
            assertEquals(2, rowsAt(line, 900));
            assertTrue("more rows when narrow", rowsAt(line, 320) > 2);
        });
    }

    // The links that count the hot spots by level were cut when they did not fit beside the global line
    public void testTheLevelLinksGoOnInAnotherRowWhenNarrow() {
        spanish(() -> {
            final SummaryPanel panel = panel(HotSpotFixture.nested());
            final JComponent links = (JComponent) panel.levelLink(MetricLevel.METHOD).getParent();
            final int oneRow = laidOut(links, 900);
            final int narrow = laidOut(links, 120);
            assertTrue(narrow + " <= " + oneRow, narrow > oneRow);
            links.setSize(120, narrow);
            links.doLayout();
            for (Component link : links.getComponents()) {
                assertTrue(link.toString(), !link.isVisible() || link.getY() + link.getHeight() <= narrow);
            }
        });
    }

    // At the side of the IDE: the counts and how they go first, then the links together, all of them whole
    public void testTheRowOfTheCountsIsWholeInANarrowSummary() {
        spanish(() -> {
            final SummaryPanel panel = panel(HotSpotFixture.nested());
            panel.showExcluded(55, List.of("src/legacy"));
            final JComponent row = (JComponent) panel.excludedLink().getParent();
            final Component counts = row.getComponent(0);
            final Component all = panel.levelLink(null);

            laidOut(row, 900);
            assertEquals("beside the counts", counts.getY() + counts.getHeight() / 2, all.getY() + all.getHeight() / 2,
                    1);
            assertEquals("at the right", 900 - row.getInsets().right,
                    panel.excludedLink().getX() + panel.excludedLink().getWidth());

            for (int width = 560; width >= 160; width -= 40) {
                laidOut(row, width);   // the counts wrap once they have their width, as the notices do
                final int height = laidOut(row, width);
                assertTrue("at " + width, width > 480 || all.getY() >= counts.getY() + counts.getHeight());
                for (Component component : row.getComponents()) {
                    assertTrue(width + " " + component, !component.isVisible()
                            || component.getX() + component.getWidth() <= width
                            && component.getY() + component.getHeight() <= height
                            && component.getHeight() >= component.getPreferredSize().height);
                }
            }
        });
    }

    // Without hot spots there is no row of counts, and the message would be half of what there is to say
    public void testTheExcludedFilesAreUnderTheMessageWithoutHotSpots() {
        english(() -> {
            final SummaryPanel panel = panel(HotSpotFixture.nested());
            final List<String> opened = new ArrayList<>();
            panel.setShowExcludedList(() -> opened.add("list"));
            panel.showExcluded(55, List.of("src/legacy"));
            final Component beside = panel.excludedLink();

            show(panel, List.of());
            assertNotSame(beside, panel.excludedLink());
            assertTrue(panel.excludedLink().isVisible());
            assertEquals("Excluded files: 55", panel.excludedLink().getText());
            panel.excludedLink().doClick();
            assertEquals(List.of("list"), opened);

            show(panel, HotSpotFixture.nested());
            assertSame(beside, panel.excludedLink());
            panel.filters().nameField().setText("nothing has this name");
            assertSame("once is enough", beside, panel.excludedLink());
        });
    }

    // The texts have another width with the font of each system, and the IDE has its own one in all of them
    private static void setFontOfTheIde(Component component) {
        final Font font = new Font("Inter", Font.PLAIN, 13);
        assertEquals("Inter", font.getFamily());
        component.setFont(font);
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                setFontOfTheIde(child);
            }
        }
    }

    // How many rows the line has with the font of the IDE, none of them cut: the parts of a row have their middle at the
    // same height
    private static int rowsAt(JComponent line, int width) {
        setFontOfTheIde(line);
        laidOut(line, width);
        final List<Integer> middles = new ArrayList<>();
        for (Component component : line.getComponents()) {
            if (component.isVisible()) {
                assertTrue(component.toString(), component.getX() + component.getWidth() <= width);
                middles.add(component.getY() + component.getHeight() / 2);
            }
        }
        middles.sort(null);
        int rows = 1;
        for (int i = 1; i < middles.size(); i++) {
            if (middles.get(i) - middles.get(i - 1) > 5) {
                rows++;
            }
        }
        return rows;
    }

    private static int laidOut(JComponent line, int width) {
        line.setSize(width, 100);
        UIUtil.dispatchAllInvocationEvents();
        line.doLayout();
        final Dimension size = line.getPreferredSize();
        return size.height;
    }
}
