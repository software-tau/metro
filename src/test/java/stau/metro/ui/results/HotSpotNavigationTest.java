package stau.metro.ui.results;

import com.intellij.ide.OccurenceNavigator;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.pom.Navigatable;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.testutil.HotSpotFixture;

import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.Languages.english;

/// MTR-166: Next Hot Spot and Previous Hot Spot, and the Next Occurrence and Previous Occurrence of the IDE, go through
/// the hot spots of the Summary in the order it lists them, round at the ends, and open each one.
public class HotSpotNavigationTest extends BasePlatformTestCase {

    // The keys of the elements opened, and whether each took the focus
    private final List<String> opened = new ArrayList<>();
    private final List<Boolean> focuses = new ArrayList<>();

    // p.Util (a context row) with parse() and format(), p.Big with sign() and verify(), then p.KKt.top(): the classes
    // collapsed
    private SummaryPanel nestedPanel() {
        final SummaryPanel panel = new SummaryPanel((level, element) -> () -> new Recording(element),
                (level, element) -> true);
        panel.show(new HotSpotReport(HotSpotFixture.nested(), 850, true, false, 0), HotSpotFixture.TYPES);
        return panel;
    }

    private final class Recording implements Navigatable {
        private final String element;

        Recording(String element) {
            this.element = element;
        }

        @Override
        public void navigate(boolean requestFocus) {
            opened.add(element);
            focuses.add(requestFocus);
        }

        @Override
        public boolean canNavigate() {
            return true;
        }

        @Override
        public boolean canNavigateToSource() {
            return true;
        }
    }

    private static String selected(SummaryPanel panel) {
        final HotSpotTable table = panel.hotSpotTable();
        return ((HotSpotTableModel) table.getModel()).elementAt(table.getSelectedRow());
    }

    private static void go(SummaryPanel panel, boolean next, int times) {
        for (int i = 0; i < times; i++) {
            assertNotNull(panel.goToHotSpot(next));
        }
    }

    public void testNextGoesThroughTheHotSpotsInTheOrderOfTheSummaryAndRoundToTheFirst() {
        final SummaryPanel panel = nestedPanel();
        assertTrue(panel.hasHotSpots());

        go(panel, true, 1);
        // the collapsed class of the method is expanded to select it
        assertEquals("p.Util.parse()", selected(panel));
        assertEquals(5, panel.hotSpotTable().getRowCount());
        assertTrue("autoscroll does not open it again", panel.hotSpotTable().isSelectionRestored());

        go(panel, true, 6);
        assertEquals(List.of("p.Util.parse()", "p.Util.format()", "p.Big", "p.Big.sign()", "p.Big.verify()",
                "p.KKt.top()", "p.Util.parse()"), opened);
        assertEquals("opened with the focus, as a double click does", List.of(true, true, true, true, true, true, true),
                focuses);
    }

    public void testPreviousStartsFromTheLastAndGoesRoundToTheLast() {
        final SummaryPanel panel = nestedPanel();

        go(panel, false, 7);

        assertEquals(List.of("p.KKt.top()", "p.Big.verify()", "p.Big.sign()", "p.Big", "p.Util.format()",
                "p.Util.parse()", "p.KKt.top()"), opened);
    }

    public void testTheyGoOnFromTheRowTheUserSelected() {
        final SummaryPanel panel = nestedPanel();
        final HotSpotTable table = panel.hotSpotTable();

        table.setRowSelectionInterval(1, 1);   // p.Big, collapsed
        go(panel, true, 1);
        assertEquals("p.Big.sign()", selected(panel));

        // a context row stands right before its first method
        table.setRowSelectionInterval(0, 0);   // p.Util
        go(panel, true, 1);
        assertEquals("p.Util.parse()", selected(panel));
        table.setRowSelectionInterval(0, 0);
        go(panel, false, 1);
        assertEquals("p.KKt.top()", selected(panel));
    }

    // As when the hot spot clicked is accepted, or fixed and calculated again: the next one is the one in its place
    public void testTheyGoOnFromAHotSpotSelectedWithAClickThatLeftTheRows() {
        final SummaryPanel panel = nestedPanel();
        panel.levelLink(MetricLevel.METHOD).doClick();   // parse(), sign(), verify(), top() and format()
        go(panel, true, 1);
        assertEquals("p.Util.parse()", selected(panel));

        panel.hotSpotTable().setRowSelectionInterval(2, 2);
        assertEquals("p.Big.verify()", selected(panel));
        final List<HotSpot> left = HotSpotFixture.nested().stream()
                .filter(hotSpot -> !hotSpot.element().equals("p.Big.verify()")).toList();
        panel.show(new HotSpotReport(left, 850, true, false, 0), HotSpotFixture.TYPES);
        assertEquals(-1, panel.hotSpotTable().getSelectedRow());

        go(panel, true, 1);
        assertEquals("p.KKt.top()", selected(panel));
    }

    public void testAChosenLevelGoesOnlyThroughItsHotSpots() {
        final SummaryPanel panel = nestedPanel();
        panel.levelLink(MetricLevel.CLASS).doClick();

        go(panel, true, 2);
        assertEquals(List.of("p.Big", "p.Big"), opened);

        opened.clear();
        panel.levelLink(MetricLevel.METHOD).doClick();
        go(panel, true, 2);
        // p.Big is no row of the methods: they start from the first one
        assertEquals(List.of("p.Util.parse()", "p.Big.sign()"), opened);
    }

    public void testTheOrderFollowsTheSortOfTheSummary() {
        final SummaryPanel panel = nestedPanel();
        panel.levelLink(MetricLevel.METHOD).doClick();
        panel.hotSpotTable().getRowSorter().toggleSortOrder(HotSpotTableModel.ELEMENT_COLUMN);

        go(panel, true, 5);

        assertEquals(List.of("p.Big.sign()", "p.Big.verify()", "p.KKt.top()", "p.Util.format()", "p.Util.parse()"),
                opened);
    }

    public void testASummaryWithoutHotSpotsHasNothingToGoTo() {
        final SummaryPanel panel = nestedPanel();
        // the table keeps its rows under the message
        panel.show(new HotSpotReport(List.of(), 850, true, false, 0));

        assertFalse(panel.hasHotSpots());
        assertNull(panel.goToHotSpot(true));
        assertFalse(((OccurenceNavigator) panel.getComponent()).hasNextOccurence());
        assertEquals(List.of(), opened);
    }

    public void testTheSummaryIsTheOccurrenceNavigatorOfTheIde() {
        english(() -> {
            final SummaryPanel panel = nestedPanel();
            assertTrue(panel.getComponent() instanceof OccurenceNavigator);
            final OccurenceNavigator navigator = (OccurenceNavigator) panel.getComponent();
            assertTrue(navigator.hasNextOccurence());
            assertTrue(navigator.hasPreviousOccurence());
            assertEquals("Next Hot Spot", navigator.getNextOccurenceActionName());
            assertEquals("Previous Hot Spot", navigator.getPreviousOccurenceActionName());

            final OccurenceNavigator.OccurenceInfo first = navigator.goNextOccurence();
            assertEquals(1, first.getOccurenceNumber());
            assertEquals(6, first.getOccurencesCount());
            // opened already: the platform does not open it again
            assertNull(first.getNavigateable());
            final OccurenceNavigator.OccurenceInfo last = navigator.goPreviousOccurence();
            assertEquals(6, last.getOccurenceNumber());
            assertEquals(List.of("p.Util.parse()", "p.KKt.top()"), opened);
        });
    }

    // The action of the IDE finds the navigator above the focused component
    public void testNextOccurrenceOfTheIdeGoesToTheNextHotSpot() {
        final SummaryPanel panel = nestedPanel();
        final AnAction nextOccurrence = ActionManager.getInstance().getAction("NextOccurence");
        assertNotNull(nextOccurrence);
        final AnActionEvent event = TestActionEvent.createTestEvent(nextOccurrence, SimpleDataContext.builder()
                .add(CommonDataKeys.PROJECT, getProject())
                .add(PlatformCoreDataKeys.CONTEXT_COMPONENT, panel.hotSpotTable())
                .build());

        nextOccurrence.update(event);
        assertTrue(event.getPresentation().isEnabled());
        nextOccurrence.actionPerformed(event);

        assertEquals(List.of("p.Util.parse()"), opened);
    }
}
