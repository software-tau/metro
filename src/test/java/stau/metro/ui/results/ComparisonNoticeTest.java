package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.content.Content;
import com.intellij.util.ui.UIUtil;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.ui.results.ComparisonNotice.Origin;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// CMP-03: while a comparison is on, the view says what the results are compared with, beside the ways out of it.
public class ComparisonNoticeTest extends MetricsViewTestCase {

    private static final String IN_BOLD = "In bold, what got worse.";

    private MetricsView show() {
        enabledCyclomatic(profile);
        final MetricsView view = new MetricsView(getProject());
        view.show(run(3.0), profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        return view;
    }

    private static MetricsRun run(double complexity) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", complexity);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.same()", 7.0);
        return run;
    }

    private static String compare(MetricsView view, MetricsRun with, Origin origin) {
        view.reloadAsDiff(with, origin);
        ResultsUpdates.waitForShown();
        return textOf(view);
    }

    private static String textOf(MetricsView view) {
        return view.getComparisonNotice().text();
    }

    public void testItNamesWhatTheResultsAreComparedWithInBothLanguages() {
        final MetricsRun before = run(2.0);
        english(() -> {
            final MetricsView view = show();
            // with seconds, as both results are of the same minute
            final String moment = before.getTimestamp().toShortDisplayString(view.getCurrentRun().getTimestamp());
            assertNull(textOf(view));
            assertEquals("Compared with the snapshot release-1.met (" + moment + "). " + IN_BOLD,
                    compare(view, before, Origin.snapshot("release-1.met")));
            assertEquals("Compared with the previous run (" + moment + "). " + IN_BOLD,
                    compare(view, before, Origin.PREVIOUS_RUN));
            assertEquals("Compared with an earlier run (" + moment + "). " + IN_BOLD,
                    compare(view, before, Origin.EARLIER_RUN));
        });
        spanish(() -> {
            final MetricsView view = show();
            final String moment = before.getTimestamp().toShortDisplayString(view.getCurrentRun().getTimestamp());
            final String inBold = "En negrita, lo que empeora.";
            assertEquals("Comparado con la instantánea release-1.met (" + moment + "). " + inBold,
                    compare(view, before, Origin.snapshot("release-1.met")));
            assertEquals("Comparado con la ejecución anterior (" + moment + "). " + inBold,
                    compare(view, before, Origin.PREVIOUS_RUN));
            assertEquals("Comparado con una ejecución anterior (" + moment + "). " + inBold,
                    compare(view, before, Origin.EARLIER_RUN));
        });
    }

    public void testRecalculateAndCompareIsComparedWithTheResultsBefore() {
        english(() -> {
            final MetricsView view = show();
            final TimeStamp before = view.getCurrentRun().getTimestamp();
            view.updateWithDiff(run(5.0));
            ResultsUpdates.waitForShown();
            assertEquals("Compared with the results before recalculating ("
                    + before.toShortDisplayString(view.getCurrentRun().getTimestamp()) + "). " + IN_BOLD, textOf(view));
        });
        // short: next to it are two links, and its end says what the bold is
        spanish(() -> {
            final MetricsView view = show();
            final TimeStamp before = view.getCurrentRun().getTimestamp();
            view.updateWithDiff(run(5.0));
            ResultsUpdates.waitForShown();
            assertEquals("Comparado con los resultados de antes de recalcular ("
                    + before.toShortDisplayString(view.getCurrentRun().getTimestamp())
                    + "). En negrita, lo que empeora.", textOf(view));
        });
    }

    public void testItLastsAsLongAsTheComparison() {
        english(() -> {
            final MetricsView view = show();
            final String compared = compare(view, run(2.0), Origin.snapshot("release-1.met"));

            view.update(run(4.0));    // Recalculate keeps the comparison
            ResultsUpdates.waitForShown();
            assertEquals(compared, textOf(view));

            view.getComparisonNotice().getDismissLink().doClick();
            ResultsUpdates.waitForShown();
            assertFalse(view.hasDiffOverlay());
            assertNull(textOf(view));
        });
    }

    // Recalculate keeps the comparison, and what it is with is no longer the run before the one shown
    public void testAfterRecalculatingItIsAnEarlierRun() {
        english(() -> {
            final MetricsView view = show();
            assertTrue(compare(view, run(2.0), Origin.PREVIOUS_RUN).startsWith("Compared with the previous run ("));
            view.update(run(4.0));
            ResultsUpdates.waitForShown();
            assertTrue(textOf(view), textOf(view).startsWith("Compared with an earlier run ("));

            view.updateWithDiff(run(5.0));
            ResultsUpdates.waitForShown();
            assertTrue(textOf(view).startsWith("Compared with the results before recalculating ("));
            view.update(run(6.0));
            ResultsUpdates.waitForShown();
            assertTrue(textOf(view), textOf(view).startsWith("Compared with an earlier run ("));
        });
    }

    // Its links are the first ones that the keyboard finds: Enter would follow one as soon as the results are shown
    public void testTheRowsTakeTheKeyboardAndNotItsLinks() {
        english(() -> {
            final MetricsView view = show();
            assertNotNull(compare(view, run(2.0), Origin.PREVIOUS_RUN));
            final MetricsDisplay display = view.getMetricsDisplay();
            final Content content = contentManager().getSelectedContent();
            for (int tab = 0; tab < display.getTabbedPane().getTabCount(); tab++) {
                display.getTabbedPane().setSelectedIndex(tab);
                final JComponent focused = content.getPreferredFocusableComponent();
                assertTrue("tab " + tab, SwingUtilities.isDescendingFrom(focused,
                        display.getTabbedPane().getComponentAt(tab)));
                assertTrue("tab " + tab, focused.isFocusable());
                assertFalse("tab " + tab, focused instanceof ActionLink);
            }
        });
    }

    public void testItSaysThatNoValueChanged() {
        english(() -> {
            final MetricsView view = show();
            final MetricsRun same = run(3.0);
            assertEquals("Compared with the previous run ("
                    + same.getTimestamp().toShortDisplayString(view.getCurrentRun().getTimestamp()) + "). No value changed.", compare(view, same, Origin.PREVIOUS_RUN));
            // Nothing to leave alone
            assertFalse(view.getComparisonNotice().getOnlyChangedLink().isVisible());
            assertTrue(view.getComparisonNotice().getDismissLink().isVisible());
        });
    }

    public void testItsLinkLeavesOnlyTheChangedRowsAndBringsBackTheOthers() {
        english(() -> {
            final MetricsView view = show();
            compare(view, run(2.0), Origin.PREVIOUS_RUN);
            final ComparisonNotice notice = view.getComparisonNotice();
            assertEquals("Show Only Changed Rows", notice.getOnlyChangedLink().getText());

            notice.getOnlyChangedLink().doClick();
            ResultsUpdates.waitForShown();
            assertTrue(view.isShowOnlyChanged());
            assertEquals("Show Unchanged Rows Too", notice.getOnlyChangedLink().getText());

            notice.getOnlyChangedLink().doClick();
            ResultsUpdates.waitForShown();
            assertFalse(view.isShowOnlyChanged());
            assertEquals("Show Only Changed Rows", notice.getOnlyChangedLink().getText());
        });
    }

    // A results file without a date, and a name that looks like HTML, which the label must not read
    public void testAnUndatedSnapshotAndANameWithMarkup() {
        english(() -> {
            final MetricsView view = show();
            final MetricsRun undated = run(2.0);
            undated.setTimestamp(null);
            assertEquals("Compared with the snapshot <html><b>x.met. " + IN_BOLD,
                    compare(view, undated, Origin.snapshot("<html><b>x.met")));
            final String shown = UIUtil.findComponentsOfType(view.getComparisonNotice().getComponent(),
                    WrappingText.class).getFirst().getText();
            assertTrue(shown, shown.contains("&lt;html&gt;&lt;b&gt;x.met"));
        });
    }
}
