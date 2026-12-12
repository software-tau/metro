package stau.metro.ui.results;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import org.jetbrains.concurrency.CancellablePromise;
import stau.metro.core.MetricLevel;
import stau.metro.settings.MetricDisplaySpecification;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/**
 * The tabs show what is worked out off the EDT once it is ready, under a loading state meanwhile; a newer update
 * cancels the one in course.
 */
public class MetricsDisplayUpdateTest extends MetricsDisplayTestCase {

    public void testAnUpdateIsWorkedOutOffTheEdtAndShownInIt() {
        final MetricsDisplay display = new MetricsDisplay(getProject());

        english(() -> display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4),
                selectedProfile()));

        // The call returns at once: the hot spots, the filter and the sort are not worked out in the EDT
        assertTrue(display.isUpdating());
        assertEquals("Updating the results...", display.getUpdatingLayer().getText());
        assertFalse(display.getTable(MetricLevel.METHOD).getModel() instanceof MetricTableModel);
        assertEquals(0, display.getSummaryPanel().hotSpotTable().getRowCount());

        ResultsUpdates.waitForShown();

        assertFalse(display.isUpdating());
        assertNull(display.getUpdatingLayer().getText());
        assertEquals(3, display.getTable(MetricLevel.METHOD).getRowCount());
        assertEquals(2, display.getSummaryPanel().hotSpotTable().getRowCount());
    }

    public void testTheLoadingStateIsInThePluginLanguage() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), methodRun(), selectedProfile());
        ResultsUpdates.waitForShown();

        spanish(() -> display.updateMetricsResults(methodRun()));

        assertEquals("Actualizando los resultados...", display.getUpdatingLayer().getText());
        ResultsUpdates.waitForShown();
    }

    // Only warnings on, then off again before the first filter is shown: the first one is cancelled
    public void testAFilterChangeCancelsTheOneInCourse() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();

        display.setShowOnlyWarnings(true);
        display.updateMetricsResults(cyclomaticRun(23, 12, 4));
        final CancellablePromise<ResultsComputation.Output> onlyWarnings = display.pendingUpdate();
        assertNotNull(onlyWarnings);
        display.setShowOnlyWarnings(false);
        display.updateMetricsResults(cyclomaticRun(23, 12, 4));

        assertTrue(onlyWarnings.isCancelled());
        assertNotSame(onlyWarnings, display.pendingUpdate());
        assertTrue(display.isUpdating());
        ResultsUpdates.waitForShown();
        assertFalse(display.isUpdating());
        assertEquals(3, display.getTable(MetricLevel.METHOD).getRowCount());   // every row, as asked last
    }

    // A first calculation, then an update before it was shown: the update does what the first one had to do too
    public void testAnUpdateThatCancelsAnotherDoesItsWorkToo() {
        final MetricsDisplay display = new MetricsDisplay(getProject());

        display.setMetricsResults(new MetricDisplaySpecification(), methodAndClassRun(), selectedProfile());
        display.selectInitialTab();
        display.updateMetricsResults(methodRun());
        ResultsUpdates.waitForShown();

        // New models, only the tabs of the levels with rows, and then the initial tab: no hot spots, the first level
        assertTrue(display.getTable(MetricLevel.METHOD).getModel() instanceof MetricTableModel);
        assertEquals(1, display.getTable(MetricLevel.METHOD).getRowCount());
        assertEquals(1, tabOf(display, MetricLevel.METHOD));
        assertEquals(2, display.getTabbedPane().getTabCount());   // the class tab, left empty, goes too
        assertEquals(MetricLevel.METHOD, display.getSelectedLevel());
    }

    public void testTheInitialTabWaitsForTheHotSpots() {
        final MetricsDisplay display = new MetricsDisplay(getProject());

        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        display.selectInitialTab();
        display.getTabbedPane().setSelectedIndex(2);
        ResultsUpdates.waitForShown();

        assertTrue(display.isSummarySelected());
    }

    // The tables keep a sort asked for while the rows were worked out
    public void testASortChangedDuringAnUpdateIsKept() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        ResultsUpdates.waitForShown();
        final MetricTableModel model = (MetricTableModel) display.getTable(MetricLevel.METHOD).getModel();

        display.updateMetricsResults(cyclomaticRun(23, 12, 4));
        model.changeSort(model.getElementColumn(), true);
        ResultsUpdates.waitForShown();

        assertEquals("A.error()", model.getValueAt(0, model.getElementColumn()));
        assertEquals("A.ok()", model.getValueAt(1, model.getElementColumn()));
        assertEquals("A.warning()", model.getValueAt(2, model.getElementColumn()));
    }

    private Disposable newView() {
        final Disposable view = Disposer.newDisposable("results view");
        Disposer.register(getTestRootDisposable(), view);
        return view;
    }

    // MTR-155: closing the tab during an update stops it, and nothing is shown in the closed tab
    public void testClosingTheViewStopsTheUpdateInCourse() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final Disposable view = newView();
        display.setViewLifetime(view);
        display.setMetricsResults(new MetricDisplaySpecification(), cyclomaticRun(23, 12, 4), selectedProfile());
        final CancellablePromise<ResultsComputation.Output> update = display.pendingUpdate();
        assertNotNull(update);

        Disposer.dispose(view);
        assertTrue(update.isCancelled());
        ResultsUpdates.waitForShown();

        assertFalse(display.hasShown());
        assertFalse(display.isUpdating());
        assertFalse(display.getTable(MetricLevel.METHOD).getModel() instanceof MetricTableModel);
        assertEquals(0, display.getSummaryPanel().hotSpotTable().getRowCount());
    }
}
