package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Condition;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;

import javax.swing.*;

import static stau.metro.testutil.Languages.english;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class MetricsViewProfileChangeTest extends MetricsViewTestCase {

    // Task 2: a profile saved or reloaded outside the window refreshes the window of that profile
    public void testPersistingTheProfileOfTheRunRefreshesTheView() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        english(() -> {
            showViewOf(profile, cyclomatic);
            final JComponent root = contentManager().getContents()[0].getComponent();
            assertTrue(headerTooltip(root, "v(G)"), headerTooltip(root, "v(G)").contains("Warning &gt; 10 · "));

            cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
            persist(profile);

            assertTrue(headerTooltip(root, "v(G)"),
                    headerTooltip(root, "v(G)").contains("Warning &gt; 12 (custom threshold)"));
        });
    }

    public void testReloadingTheProfileOfTheRunRefreshesTheView() throws IOException {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        persist(profile);
        english(() -> {
            final MetricsView view = showViewOf(profile, cyclomatic);
            final JComponent root = contentManager().getContents()[0].getComponent();
            // An unsaved edit that the view shows, then discarded by reloading from disk
            cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(15));
            view.refreshThresholds();
            ResultsUpdates.waitForShown();
            assertTrue(headerTooltip(root, "v(G)"),
                    headerTooltip(root, "v(G)").contains("Warning &gt; 15 (custom threshold)"));
            repository.reloadProfileFromStorage(profile);
            ResultsUpdates.waitForShown();

            assertTrue(headerTooltip(root, "v(G)"),
                    headerTooltip(root, "v(G)").contains("Warning &gt; 12 (custom threshold)"));
        });
    }

    // MTR-104: the project profiles read again from disk are announced from a background thread
    public void testAProfileSavedOffTheEdtRefreshesTheViewOnTheEdt() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        english(() -> {
            showViewOf(profile, cyclomatic);
            final JComponent root = contentManager().getContents()[0].getComponent();

            cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
            ResultsUpdates.offTheEdt(() -> MetricsProfileRepository.persistProfile(profile));
            assertTrue("Nothing changed off the EDT: " + headerTooltip(root, "v(G)"),
                    headerTooltip(root, "v(G)").contains("Warning &gt; 10 · "));

            ResultsUpdates.waitForNoticesShown();
            assertTrue(headerTooltip(root, "v(G)"),
                    headerTooltip(root, "v(G)").contains("Warning &gt; 12 (custom threshold)"));
        });
    }

    public void testAnotherProfileChangingDoesNotRefreshTheView() throws IOException {
        final MetricsProfile other = repository.createEmptyProfile(repository.generateNewProfileName("view other"));
        try {
            final MetricInstance cyclomatic = enabledCyclomatic(profile);
            english(() -> {
                showViewOf(profile, cyclomatic);
                final JComponent root = contentManager().getContents()[0].getComponent();

                cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
                persist(other);

                assertTrue(headerTooltip(root, "v(G)"), headerTooltip(root, "v(G)").contains("Warning &gt; 10 · "));
            });
        } finally {
            repository.deleteProfile(other);
        }
    }

    public void testAReleasedViewIsNotRefreshed() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        english(() -> {
            showViewOf(profile, cyclomatic);
            final JComponent root = contentManager().getContents()[0].getComponent();
            contentManager().removeAllContents(true);

            cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
            persist(profile);

            assertTrue(headerTooltip(root, "v(G)"), headerTooltip(root, "v(G)").contains("Warning &gt; 10 · "));
        });
    }

    public void testAViewIsSubscribedToProfileChangesOnlyOnceShown() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricsView view = new MetricsView(getProject());
        assertFalse(view.isSubscribedToProfileChanges());

        final MetricsRun run = sampleRun();
        run.setProfileName(profile.getName());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        assertTrue(view.isSubscribedToProfileChanges());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        assertTrue(view.isSubscribedToProfileChanges());
        assertNotNull(cyclomatic);
    }

    private static MetricsRun twoMetricRun(String profileName, Metric first, Metric second) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profileName);
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(first, "A.m()", 3.0);
        run.getResults(MetricLevel.METHOD).postValue(second, "A.m()", 10.0);
        return run;
    }

    public void testMetricsRemovedFromTheProfileLeaveTheView() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricInstance lines = profile.getMetricInstance(MethodMetrics.LINES_OF_CODE.getId());
        assertNotNull(lines);
        lines.setEnabled(true);
        final MetricsView view = new MetricsView(getProject());
        view.show(twoMetricRun(profile.getName(), cyclomatic.getMetric(), lines.getMetric()), profile,
                new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        final MetricTableModel model = (MetricTableModel) view.getMetricsDisplay()
                .getTable(MetricLevel.METHOD).getModel();
        assertEquals(2, model.getMetricInstances().length);

        profile.removeMetricInstance(lines.getMetric().getId());
        MetricsProfileRepository.publishProfileChanged(profile.getName());
        ResultsUpdates.waitForShown();

        assertEquals(List.of(cyclomatic.getMetric()), view.getCurrentRun().getMetrics());
        assertEquals(1, model.getMetricInstances().length);
        assertSame(cyclomatic.getMetric(), model.getMetricInstances()[0].getMetric());
    }

    public void testEnablingAMetricAfterTheRunAsksForARecalculation() {
        final MetricInstance lines = profile.getMetricInstance(MethodMetrics.LINES_OF_CODE.getId());
        assertNotNull(lines);
        lines.setEnabled(true);
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 3.0);
        run.setCalculatedMetrics(List.of(lines.getMetric()));
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();

        english(() -> {
            enabledCyclomatic(profile);
            MetricsProfileRepository.publishProfileChanged(profile.getName());
            ResultsUpdates.waitForShown();
            final String message = view.getMetricsDisplay().getSummaryPanel().messageText();
            assertNotNull(message);
            assertTrue(message, message.startsWith("The metrics with thresholds were not calculated"));
        });
    }

    // A change published off the EDT reaches the view later: if the project closed meanwhile, it is dropped
    public void testAChangeQueuedWhenTheProjectClosesIsDropped() throws Exception {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricInstance lines = profile.getMetricInstance(MethodMetrics.LINES_OF_CODE.getId());
        assertNotNull(lines);
        lines.setEnabled(true);
        final AtomicBoolean closed = new AtomicBoolean();
        final Project project = getProject();
        // the real project for everything, but closed once the flag is set
        final Project closing = (Project) Proxy.newProxyInstance(Project.class.getClassLoader(),
                new Class<?>[]{Project.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "isDisposed" -> closed.get();
                    case "getDisposed" -> (Condition<Object>) ignored -> closed.get();
                    default -> method.invoke(project, args);
                });
        final MetricsView view = new MetricsView(closing);
        view.show(twoMetricRun(profile.getName(), cyclomatic.getMetric(), lines.getMetric()), profile,
                new AnalysisScope(project), false);
        ResultsUpdates.waitForShown();

        profile.removeMetricInstance(lines.getMetric().getId());
        ApplicationManager.getApplication()
                .executeOnPooledThread(() -> MetricsProfileRepository.publishProfileChanged(profile.getName()))
                .get(10, TimeUnit.SECONDS);
        closed.set(true);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();

        assertEquals(2, view.getCurrentRun().getMetrics().size());
    }

    public void testMetricsRemovedFromTheProfileLeaveTheSnapshot() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricInstance lines = profile.getMetricInstance(MethodMetrics.LINES_OF_CODE.getId());
        assertNotNull(lines);
        lines.setEnabled(true);
        final MetricsView view = new MetricsView(getProject());
        view.show(twoMetricRun(profile.getName(), cyclomatic.getMetric(), lines.getMetric()), profile,
                new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        final MetricsRun snapshot = twoMetricRun(profile.getName(), cyclomatic.getMetric(), lines.getMetric());
        view.reloadAsDiff(snapshot);
        ResultsUpdates.waitForShown();
        assertTrue(view.hasDiffOverlay());

        profile.removeMetricInstance(lines.getMetric().getId());
        MetricsProfileRepository.publishProfileChanged(profile.getName());
        ResultsUpdates.waitForShown();

        assertTrue(view.hasDiffOverlay());
        assertEquals(List.of(cyclomatic.getMetric()), view.getCurrentRun().getMetrics());
        final MetricsRun shownSnapshot = view.getMetricsDisplay().getSnapshotRun();
        assertNotNull(shownSnapshot);
        assertEquals(List.of(cyclomatic.getMetric()), shownSnapshot.getMetrics());
    }

    public void testAMetricOnlyInTheSnapshotLeavesItWhenRemovedFromTheProfile() {
        final MetricInstance cyclomatic = enabledCyclomatic(profile);
        final MetricInstance lines = profile.getMetricInstance(MethodMetrics.LINES_OF_CODE.getId());
        assertNotNull(lines);
        lines.setEnabled(true);
        final MetricsRun current = new MetricsRun();
        current.setProfileName(profile.getName());
        current.setTimestamp(new TimeStamp());
        current.getResults(MetricLevel.METHOD).postValue(cyclomatic.getMetric(), "A.m()", 3.0);
        final MetricsView view = new MetricsView(getProject());
        view.show(current, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        view.reloadAsDiff(twoMetricRun(profile.getName(), cyclomatic.getMetric(), lines.getMetric()));
        ResultsUpdates.waitForShown();
        assertTrue(view.hasDiffOverlay());

        profile.removeMetricInstance(lines.getMetric().getId());
        MetricsProfileRepository.publishProfileChanged(profile.getName());
        ResultsUpdates.waitForShown();

        assertTrue(view.hasDiffOverlay());
        final MetricsRun shownSnapshot = view.getMetricsDisplay().getSnapshotRun();
        assertNotNull(shownSnapshot);
        assertEquals(List.of(cyclomatic.getMetric()), shownSnapshot.getMetrics());
    }
}
