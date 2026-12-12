package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.util.io.FileUtil;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;

import java.io.File;
import java.util.List;

/// MTR-155: Compare with Snapshot reads the file in the background and then compares the run shown when the file was
/// chosen with it, only if the view still shows that run.
public class SnapshotComparisonTest extends MetricsViewTestCase {

    private File snapshot;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        snapshot = FileUtil.createTempFile("snapshot-comparison", ".met", true);
        SnapshotFile.write(sampleRun(), snapshot.getPath());
    }

    private MetricsView show(MetricsRun run) {
        final MetricsView view = new MetricsView(getProject());
        view.show(run, new MetricsProfile("p", List.of()), new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        return view;
    }

    private DiffSnapshotAction.SnapshotComparison readFor(MetricsView view) {
        final DiffSnapshotAction.SnapshotComparison comparison =
                new DiffSnapshotAction.SnapshotComparison(view, getProject(), view.getCurrentRun(), snapshot);
        comparison.run(new EmptyProgressIndicator());
        return comparison;
    }

    public void testTheRunStillShownIsCompared() {
        final MetricsView view = show(sampleRun());
        final DiffSnapshotAction.SnapshotComparison comparison = readFor(view);

        comparison.onSuccess();
        ResultsUpdates.waitForShown();

        assertTrue(view.hasDiffOverlay());
    }

    // A Recalculate and Compare that ends while the file is read: its comparison with the run before is kept
    public void testARunRecalculatedMeanwhileKeepsItsOwnComparison() {
        final MetricsRun before = sampleRun();
        final MetricsView view = show(before);
        final DiffSnapshotAction.SnapshotComparison comparison = readFor(view);

        view.updateWithDiff(sampleRun());
        comparison.onSuccess();
        ResultsUpdates.waitForShown();

        assertSame(before, view.getSnapshotRun());
    }

    public void testAClosedTabIsNotCompared() {
        final MetricsView view = show(sampleRun());
        final DiffSnapshotAction.SnapshotComparison comparison = readFor(view);

        contentManager().removeAllContents(true);
        comparison.onSuccess();

        assertFalse(view.hasDiffOverlay());
    }
}
