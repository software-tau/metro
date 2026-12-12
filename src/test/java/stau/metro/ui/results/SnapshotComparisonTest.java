package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.util.io.FileUtil;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.SnapshotFile;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.scope.ScopeKey;

import java.io.File;
import java.util.Arrays;
import java.util.List;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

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

    // MTR-190: a run of the files changed since a reference measured part of its scope, which is what a whole run of
    // that scope measured, as the CI command compares them: no other origin. Nor is a run of the same changed files
    public void testARunOfChangedFilesIsComparedWithTheOriginOfItsScope() {
        final AnalysisScope module = new AnalysisScope(getModule());
        final MetricsRun changed = runOver(new ChangedFilesScope(getProject(), "main", null));
        final MetricsRun changedInModule = runOver(new ChangedFilesScope(getProject(), "main", module));

        assertFalse(DiffSnapshotAction.hasOtherOrigin(changed, snapshotOf("project")));
        assertFalse(DiffSnapshotAction.hasOtherOrigin(changed, snapshotOf("changed:main:project")));
        assertTrue(DiffSnapshotAction.hasOtherOrigin(changed, snapshotOf(ScopeKey.of(module))));
        assertFalse(DiffSnapshotAction.hasOtherOrigin(changedInModule, snapshotOf(ScopeKey.of(module))));
        assertTrue(DiffSnapshotAction.hasOtherOrigin(changedInModule, snapshotOf("project")));
        // MTR-192: a whole run and a snapshot of the files changed within its scope, the other way round, are not of
        // another origin either: the snapshot is said to be partial instead. Two runs of files changed since other
        // references within the same scope neither
        assertFalse(DiffSnapshotAction.hasOtherOrigin(runOver(new AnalysisScope(getProject())),
                snapshotOf("changed:main:project")));
        assertTrue(DiffSnapshotAction.hasOtherOrigin(runOver(new AnalysisScope(getProject())),
                snapshotOf("changed:main:" + ScopeKey.of(module))));
        assertFalse(DiffSnapshotAction.hasOtherOrigin(runOver(module),
                snapshotOf("changed:main:" + ScopeKey.of(module))));
        assertFalse(DiffSnapshotAction.hasOtherOrigin(changed, snapshotOf("changed:origin/main:project")));
        assertTrue(DiffSnapshotAction.hasOtherOrigin(changedInModule, snapshotOf("changed:main:project")));
        assertFalse(DiffSnapshotAction.hasOtherOrigin(runOver(new AnalysisScope(getProject())),
                snapshotOf("project")));
    }

    // MTR-192: compared with a snapshot of the files changed since a reference, the tab says that the snapshot covers
    // only those files, in its tooltip, as it says it of a run of changed files; with both, it says both
    public void testTheTabSaysThatAPartialSnapshotCoversOnlyTheFilesChangedSinceItsReference() {
        english(() -> {
            final MetricsView view = show(sampleRun());
            final MetricsRun partial = sampleRun();
            partial.setScopeKey("changed:origin/main:project");
            view.reloadAsDiff(partial);
            ResultsUpdates.waitForShown();
            final String description = descriptionOf(view);
            assertNotNull(description);
            assertTrue(description, description.startsWith("The snapshot measured only the files changed since "
                    + "origin/main"));

            view.reloadAsDiff(sampleRun());
            ResultsUpdates.waitForShown();
            assertNull(descriptionOf(view));

            final MetricsView changed = new MetricsView(getProject());
            changed.show(sampleRun(), new MetricsProfile("p", List.of()),
                    new ChangedFilesScope(getProject(), "main", null), false);
            ResultsUpdates.waitForShown();
            changed.reloadAsDiff(partial);
            ResultsUpdates.waitForShown();
            final String both = descriptionOf(changed);
            assertNotNull(both);
            assertTrue(both, both.contains("cover only the files changed since main"));
            assertTrue(both, both.contains("The snapshot measured only the files changed since origin/main"));
        });
        spanish(() -> {
            final MetricsView view = show(sampleRun());
            final MetricsRun partial = sampleRun();
            partial.setScopeKey("changed:origin/main:project");
            view.reloadAsDiff(partial);
            ResultsUpdates.waitForShown();
            final String description = descriptionOf(view);
            assertNotNull(description);
            assertTrue(description, description.contains("origin/main"));
            assertFalse(description, description.contains("The snapshot"));
        });
    }

    // The tooltip of the tab of the view
    private String descriptionOf(MetricsView view) {
        return Arrays.stream(contentManager().getContents())
                .filter(content -> content.getUserData(MetricsView.VIEW) == view).findFirst().orElseThrow()
                .getDescription();
    }

    private MetricsRun runOver(AnalysisScope scope) {
        final MetricsRun run = new MetricsRun();
        run.setScope(scope);
        return run;
    }

    private MetricsRun snapshotOf(String scopeKey) {
        final MetricsRun run = new MetricsRun();
        run.setProjectName(getProject().getName());
        run.setScopeName("Some scope");
        run.setScopeKey(scopeKey);
        return run;
    }
}
