package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.util.io.FileUtil;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.run.SnapshotFile;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.scope.ScopeKey;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.RunSettings;
import stau.metro.testutil.ShownNotices;

import javax.swing.*;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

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

    // MTR-192: compared with a snapshot of the files changed since a reference, the view says that the snapshot covers
    // only those files, above the tabs of the results and whatever tab is selected, as it says it of a run of changed
    // files (MTR-190). Not in the tooltip of the tab: the platform shows there the title, which is always cut
    public void testTheViewSaysThatAPartialSnapshotCoversOnlyTheFilesChangedSinceItsReference() {
        english(() -> {
            final MetricsView view = show(sampleRun());
            assertNoCoverageNotice(view);
            view.reloadAsDiff(partialSnapshot("origin/main"));
            ResultsUpdates.waitForShown();
            assertCoverageNotice(view, "The results compared with cover only the files changed since origin/main. "
                    + "The elements of the other files are not compared, and the package, module, file type and project "
                    + "metrics of those results cover only those files.");

            view.reloadAsDiff(sampleRun());
            ResultsUpdates.waitForShown();
            assertNoCoverageNotice(view);
        });
        spanish(() -> {
            final MetricsView view = show(sampleRun());
            view.reloadAsDiff(partialSnapshot("origin/main"));
            ResultsUpdates.waitForShown();
            assertCoverageNotice(view, "Los resultados con los que se compara cubren solo los ficheros cambiados "
                    + "desde origin/main. Los elementos de los demás ficheros no se comparan, y las métricas de "
                    + "paquete, módulo, tipo de fichero y proyecto de esos resultados cubren solo esos ficheros.");
        });
    }

    // Another version of the plugin may give other values to the same code: said while its snapshot is compared
    public void testTheViewSaysThatAnotherVersionMeasuredTheSnapshot() {
        final MetricsRun old = sampleRun();
        old.setPluginVersion("0.0.1");
        english(() -> {
            final MetricsView view = show(sampleRun());
            view.reloadAsDiff(old);
            ResultsUpdates.waitForShown();
            assertCoverageNotice(view, "The results compared with were measured with Stau Metro 0.0.1 (these, with "
                    + PluginVersion.get() + "). Some values can differ although the code has not changed.");

            view.removeDiffOverlay();
            ResultsUpdates.waitForShown();
            assertNoCoverageNotice(view);
        });
        spanish(() -> {
            final MetricsView view = show(sampleRun());
            view.reloadAsDiff(old);
            ResultsUpdates.waitForShown();
            assertCoverageNotice(view, "Los resultados con los que se compara se midieron con Stau Metro 0.0.1 "
                    + "(estos, con " + PluginVersion.get() + "). Algunos valores pueden ser distintos aunque el código "
                    + "no haya cambiado.");
        });
    }

    // One message for all that was measured in another way, and that elements may be missing when the files are others
    public void testTheViewSaysInOneMessageAllThatWasMeasuredInAnotherWay() {
        final MetricsRun old = sampleRun();
        old.setPluginVersion("0.0.1");
        old.setExcluded(ExcludedCode.of(List.of("src/legacy")), 3);
        old.setOptions(Set.of(RunSettings.Option.GENERATED_CODE));
        final MetricsRun current = sampleRun();
        current.setExcluded(ExcludedCode.of(List.of()), 0);
        current.setOptions(Set.of(RunSettings.Option.KOTLIN_SCRIPTS));
        english(() -> {
            final MetricsView view = show(current);
            view.reloadAsDiff(old);
            ResultsUpdates.waitForShown();
            assertCoverageNotice(view, "The results compared with were measured with Stau Metro 0.0.1 (these, with "
                    + PluginVersion.get() + "), another list of excluded code and other measurement options (generated "
                    + "code, Kotlin scripts). Some values can differ, and some elements can be on only one side, "
                    + "although the code has not changed.");
        });
    }

    // MTR-190: a run of the files changed since a reference says so in the view while it lasts, through a Recalculate
    // and a comparison, and with a partial snapshot as well, each on its line
    public void testTheViewSaysThatARunOfChangedFilesCoversOnlyThem() {
        english(() -> {
            final MetricsView changed = showChanged("main");
            final String run = "Package, module, file type and project metrics of this run cover only the files changed "
                    + "since main and the uncommitted changes, not the whole project.";
            assertCoverageNotice(changed, run);

            changed.update(sampleRun());
            ResultsUpdates.waitForShown();
            assertCoverageNotice(changed, run);

            changed.reloadAsDiff(partialSnapshot("origin/main"));
            ResultsUpdates.waitForShown();
            assertCoverageNotice(changed, run + "\nThe results compared with cover only the files changed since "
                    + "origin/main. The elements of the other files are not compared, and the package, module, "
                    + "file type and project metrics of those results cover only those files.");

            changed.removeDiffOverlay();
            ResultsUpdates.waitForShown();
            assertCoverageNotice(changed, run);
        });
        spanish(() -> assertCoverageNotice(showChanged("main"), "Las métricas de paquete, módulo, tipo de fichero y "
                + "proyecto de esta ejecución cubren solo los ficheros cambiados desde main y los cambios sin confirmar, no todo el "
                + "proyecto."));
    }

    // Neither a whole run nor a whole snapshot: no notice, nor once Stop Comparing ends a comparison with a partial one
    public void testTheCoverageNoticeLeavesWithThePartialSnapshot() {
        english(() -> {
            final MetricsView view = show(sampleRun());
            view.updateWithDiff(sampleRun());
            ResultsUpdates.waitForShown();
            assertNoCoverageNotice(view);

            view.reloadAsDiff(partialSnapshot("origin/main"));
            ResultsUpdates.waitForShown();
            view.removeDiffOverlay();
            ResultsUpdates.waitForShown();
            assertNoCoverageNotice(view);
        });
    }

    // The reference comes from the snapshot file: it is shown as it is, not read as HTML
    public void testTheReferenceOfTheSnapshotIsShownAsItIs() {
        english(() -> {
            final MetricsView view = show(sampleRun());
            view.reloadAsDiff(partialSnapshot("<b>main</b>"));
            ResultsUpdates.waitForShown();
            for (String shown : ShownNotices.shownTextInEveryTab(componentOf(view), "The results compared with cover")) {
                assertTrue(shown, shown.contains("changed since <b>main</b>."));
            }
        });
    }

    private MetricsView showChanged(String reference) {
        final MetricsView changed = new MetricsView(getProject());
        changed.show(sampleRun(), new MetricsProfile("p", List.of()),
                new ChangedFilesScope(getProject(), reference, null), false);
        ResultsUpdates.waitForShown();
        return changed;
    }

    private static MetricsRun partialSnapshot(String reference) {
        final MetricsRun partial = sampleRun();
        partial.setScopeKey("changed:" + reference + ":project");
        return partial;
    }

    // The notice is shown, alone and whole, with the Summary or the table of any level selected
    private void assertCoverageNotice(MetricsView view, String expected) {
        final List<String> shown = ShownNotices.shownTextInEveryTab(componentOf(view), expected.substring(0, 20));
        assertFalse(shown.isEmpty());
        for (String text : shown) {
            assertEquals(expected, text);
        }
    }

    private void assertNoCoverageNotice(MetricsView view) {
        for (String fragment : List.of("changed since", "cambiados desde")) {
            for (String text : ShownNotices.shownTextInEveryTab(componentOf(view), fragment)) {
                assertEquals("", text);
            }
        }
    }

    // What the tab of the view shows
    private JComponent componentOf(MetricsView view) {
        return Arrays.stream(contentManager().getContents())
                .filter(content -> content.getUserData(MetricsView.VIEW) == view).findFirst().orElseThrow()
                .getComponent();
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
