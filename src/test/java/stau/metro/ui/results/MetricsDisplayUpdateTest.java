package stau.metro.ui.results;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.LoggedErrorProcessor;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.concurrency.AsyncPromise;
import org.jetbrains.concurrency.CancellablePromise;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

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
        assertEquals(2, tabOf(display, MetricLevel.METHOD));   // after the Summary and the map
        assertEquals(3, display.getTabbedPane().getTabCount());   // the class tab, left empty, goes too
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

    // MTR-179: an update and a new calculation of a large table with text in its filter field give it its rows
    // filtered off the EDT, with the rest of the update
    public void testALargeTableIsFilteredByItsFieldOffTheEdtWithAnUpdate() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        final LargeRunReadInEdt run = new LargeRunReadInEdt();
        display.setMetricsResults(specification, run, selectedProfile());
        ResultsUpdates.waitForShown();
        display.getFilterField(MetricLevel.METHOD).setText("parser");
        ResultsUpdates.waitForShown();
        final List<String> filtered = ((MetricTableModel) display.getTable(MetricLevel.METHOD).getModel()).rowsNow();
        assertTrue(filtered.size() > TableColumnLayout.MEASURED_ROWS && filtered.size() < 2_500);
        for (boolean newCalculation : new boolean[]{false, true}) {
            run.methods.read.clear();

            if (newCalculation) {
                display.setMetricsResults(specification, run, selectedProfile());
            } else {
                display.updateMetricsResults(run);
            }
            ResultsUpdates.waitForShown();

            // Only the rows whose width the layout of the columns measures are read in the EDT; filtering there would
            // read every one
            assertEquals(Set.copyOf(filtered.subList(0, TableColumnLayout.MEASURED_ROWS)), run.methods.read);
            final MetricTableModel model = (MetricTableModel) display.getTable(MetricLevel.METHOD).getModel();
            assertFalse(model.isWorkingOutRows());
            assertEquals(filtered, model.rowsNow());
        }
    }

    // MTR-179: the rows of a large table that could not be worked out off the EDT, a bug, are worked out in it: the
    // table shows those of the text of its field
    public void testRowsThatFailAreThoseOfTheFilterField() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        display.setMetricsResults(new MetricDisplaySpecification(), largeMethodRun(), selectedProfile());
        ResultsUpdates.waitForShown();
        final MetricTableModel model = (MetricTableModel) display.getTable(MetricLevel.METHOD).getModel();
        final List<String> every = model.rowsNow();
        final List<Consumer<Throwable>> failures = new ArrayList<>();
        model.workOffEdt((rows, failed) -> {
            failures.add(failed);
            return new AsyncPromise<>();
        }, () -> {
        });

        display.getFilterField(MetricLevel.METHOD).setText("writer");
        assertTrue(model.isWorkingOutRows());
        failures.get(0).accept(new IllegalStateException("A bug"));

        assertFalse(model.isWorkingOutRows());
        final List<String> expected = every.stream().filter(NameFilter.of("writer")).toList();
        assertFalse(expected.isEmpty());
        assertEquals(expected, model.rowsNow());
        assertEquals(expected, display.shown().rows().get(MetricLevel.METHOD));
    }

    // MTR-179: a text typed while a new calculation of a large table is worked out filters its new rows off the EDT,
    // from those of the text it was worked out with
    public void testATextTypedDuringANewCalculationFiltersOffTheEdt() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final MetricDisplaySpecification specification = new MetricDisplaySpecification();
        final LargeRunReadInEdt run = new LargeRunReadInEdt();
        display.setMetricsResults(specification, run, selectedProfile());
        ResultsUpdates.waitForShown();

        display.setMetricsResults(specification, run, selectedProfile());
        display.getFilterField(MetricLevel.METHOD).setText("writer");
        run.methods.read.clear();
        ResultsUpdates.waitForShown();
        ResultsUpdates.waitForShown();   // the rows of the text typed, worked out after the update is shown

        final MetricTableModel model = (MetricTableModel) display.getTable(MetricLevel.METHOD).getModel();
        assertFalse(model.isWorkingOutRows());
        final List<String> writers = model.rowsNow();
        assertTrue(writers.size() > TableColumnLayout.MEASURED_ROWS && writers.size() < 2_500);
        assertTrue(writers.stream().allMatch(NameFilter.of("writer")));
        // In the EDT only the rows that the layout of the columns measures, those of the update, which no text filtered
        assertTrue(run.methods.read.size() + " read", run.methods.read.size() <= TableColumnLayout.MEASURED_ROWS);
        assertNull(display.getUpdatingLayer().getText());
    }

    /// The methods of [#largeMethodRun()], which tell whether they were read off the EDT and whether in a read action
    private static final class ReadsOffTheEdt extends MetricsRun {
        volatile boolean read = false;
        volatile boolean inReadAction = false;
        private final MetricsResult methods = new MetricsResult() {
            @Override
            public Double getValueForMetric(Metric metric, String measured) {
                if (!ApplicationManager.getApplication().isDispatchThread()) {
                    read = true;
                    inReadAction |= ApplicationManager.getApplication().isReadAccessAllowed();
                }
                return super.getValueForMetric(metric, measured);
            }
        };

        ReadsOffTheEdt() {
            final MetricsResult large = largeMethodRun().getResults(MetricLevel.METHOD);
            for (Metric metric : large.getMetrics()) {
                large.getValuesByElement(metric).forEach((method, value) -> methods.postValue(metric, method, value));
            }
        }

        @Override
        public MetricsResult getResults(@NotNull MetricLevel level) {
            return level == MetricLevel.METHOD ? methods : super.getResults(level);
        }
    }

    // They read only the results: a read action would start them again at every write action, as each key typed in an
    // editor, and make it wait
    public void testTheRowsAreWorkedOutWithoutAReadAction() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final ReadsOffTheEdt run = new ReadsOffTheEdt();
        display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
        ResultsUpdates.waitForShown();
        assertTrue(run.read);
        assertFalse("the update", run.inReadAction);

        run.read = false;
        final MetricTableModel model = (MetricTableModel) display.getTable(MetricLevel.METHOD).getModel();
        model.changeSort(model.getElementColumn() == 0 ? 1 : 0, true);
        assertTrue(model.isWorkingOutRows());
        ResultsUpdates.waitForShown();
        assertFalse(model.isWorkingOutRows());
        assertTrue(run.read);
        assertFalse("the rows of another sort", run.inReadAction);
    }

    public void testCancellingTheRowsStopsTheirWork() throws InterruptedException {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch stopped = new CountDownLatch(1);
        final List<Throwable> failures = new ArrayList<>();
        final CancellablePromise<?> rows = display.workOutRows(() -> {
            started.countDown();
            try {
                while (true) {
                    ProgressManager.checkCanceled();
                    Thread.onSpinWait();
                }
            } finally {
                stopped.countDown();
            }
        }, failures::add);
        assertTrue(started.await(10, TimeUnit.SECONDS));

        rows.cancel();

        assertTrue(stopped.await(10, TimeUnit.SECONDS));
        ResultsUpdates.waitForShown();
        assertEquals(1, failures.size());
        assertTrue(MetricTableModel.isCancellation(failures.get(0)));
    }

    // What the display logs of a bug in an update or in the rows of a table
    private static final String LOGGED = "Stau Metro could not update the results shown";

    // MTR-179: a bug in the rows of a table counts as their cancellation once the view is closed, so that a table of
    // a closed view works nothing out in the EDT; while it lasts, it is a bug
    public void testABugOnceTheViewIsClosedOnlyCancelsTheRows() {
        final MetricsDisplay display = new MetricsDisplay(getProject());
        for (boolean closed : new boolean[]{false, true}) {
            final Disposable view = newView();
            display.setViewLifetime(view);
            final List<Throwable> failures = new ArrayList<>();

            final List<String> errors = Collections.synchronizedList(new ArrayList<>());
            LoggedErrorProcessor.executeWith(new LoggedErrorProcessor() {
                @Override
                public @NotNull Set<Action> processError(@NotNull String category, @NotNull String message,
                                                         String @NotNull [] details, Throwable t) {
                    errors.add(message);
                    return Action.NONE;
                }
            }, () -> {
                display.workOutRows(() -> {
                    throw new IllegalStateException("A bug");
                }, failures::add);
                // The display logs the bug off the EDT and then asks the EDT to tell the table
                final long end = System.currentTimeMillis() + 10_000;
                while (!errors.contains(LOGGED) && System.currentTimeMillis() < end) {
                    Thread.onSpinWait();
                }
            });
            if (closed) {
                Disposer.dispose(view);
            }
            // What it asked the EDT to do, once it is asked
            PlatformTestUtil.waitWithEventsDispatching("The table was not told", () -> !failures.isEmpty(), 10);

            assertTrue(errors.toString(), errors.contains(LOGGED));
            assertEquals(1, failures.size());
            if (closed) {
                assertInstanceOf(failures.get(0), CancellationException.class);
            } else {
                assertInstanceOf(failures.get(0), IllegalStateException.class);
            }
        }
    }
}
