package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;
import stau.metro.ui.thresholds.ThresholdDialog;
import stau.metro.ui.thresholds.ThresholdEditorAccess;

import javax.swing.table.TableModel;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class EditThresholdsActionTest extends BasePlatformTestCase {

    private MetricsProfileRepository repository;
    private MetricsProfile originalSelection;
    private MetricsProfile profile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ResultsToolWindow.register(getProject());
        repository = MetricsProfileRepository.getInstance();
        originalSelection = repository.getSelectedProfile();
        profile = repository.createEmptyProfile(repository.generateNewProfileName("edit thresholds"));
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID).getContentManager()
                    .removeAllContents(true);
        } finally {
            try {
                repository.deleteProfile(profile);
                repository.setSelectedProfile(originalSelection);
            } finally {
                super.tearDown();
            }
        }
    }

    public void testDisabledWhileTheSummaryIsSelected() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final MetricsView view = showResultsOf(profile);
            final EditThresholdsAction action = new EditThresholdsAction(view);
            assertTrue(view.isSummarySelected());
            final AnActionEvent onSummary = TestActionEvent.createTestEvent(action);
            action.update(onSummary);
            assertFalse(onSummary.getPresentation().isEnabled());
            assertEquals("Select a category tab to edit its thresholds",
                    onSummary.getPresentation().getDescription());

            view.getMetricsDisplay().getTabbedPane().setSelectedIndex(1);
            final AnActionEvent onTable = TestActionEvent.createTestEvent(action);
            action.update(onTable);
            assertTrue(onTable.getPresentation().isEnabled());
            return null;
        });
    }

    public void testDisabledOnceTheProfileOfTheResultsIsDeleted() {
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            final MetricsView view = showResultsOf(profile);
            final EditThresholdsAction action = new EditThresholdsAction(view);
            view.getMetricsDisplay().getTabbedPane().setSelectedIndex(1);
            final AnActionEvent before = TestActionEvent.createTestEvent(action);
            action.update(before);
            assertTrue(before.getPresentation().isEnabled());

            try {
                repository.deleteProfile(profile);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            final AnActionEvent after = TestActionEvent.createTestEvent(action);
            action.update(after);
            assertFalse(after.getPresentation().isEnabled());
            assertEquals("The profile '" + profile.getName() + "' of these results has been deleted",
                    after.getPresentation().getDescription());
            return null;
        });
    }

    public void testAFailedSaveLeavesTheProfileAsItWas() throws IOException {
        final File blocker = MetricsProfileRepository.profileFile(profile.getName());
        try {
            final MetricInstance live = profile.getMetricInstance("method.cc");
            live.setEnabled(true);
            MetricsProfileRepository.persistProfile(profile);
            ResultsUpdates.waitForShown();
            final MetricsView view = showResultsOf(profile);
            final EditThresholdsAction action = new EditThresholdsAction(view);
            final MetricInstance edited = new MetricInstance(live);
            edited.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(15));
            FileUtil.delete(blocker);
            Files.createDirectories(blocker.toPath());
            Files.writeString(blocker.toPath().resolve("inside.txt"), "x");
            final List<String> shown = new ArrayList<>();
            TestDialogManager.setTestDialog(message -> {
                shown.add(message);
                return Messages.OK;
            }, getTestRootDisposable());

            action.applyEdits(getProject(), profile, List.of(edited));
            ResultsUpdates.waitForShown();

            assertTrue(shown.toString(), shown.stream().anyMatch(message -> message.contains(profile.getName())));
            assertEquals(ThresholdSetting.INHERIT,
                    profile.getMetricInstance("method.cc").getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
            assertSame(profile, repository.getProfileByName(profile.getName()));
        } finally {
            FileUtil.delete(blocker);
        }
    }

    // MTR-40: the Minimum and the Maximum of the dialog are those of the whole run, not of the rows with a warning
    public void testTheDialogOffersTheMinimumAndTheMaximumOfTheWholeRunWithTheFilterOn() {
        final MetricInstance live = profile.getMetricInstance("method.cc");
        live.setEnabled(true);
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.bad()", 25);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.ok()", 1);
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        final MetricTableModel model =
                (MetricTableModel) view.getMetricsDisplay().getTable(MetricLevel.METHOD).getModel();
        assertEquals(1, model.getRowCount());   // only the method over the threshold is shown

        final EditThresholdsAction action = new EditThresholdsAction(view);
        final List<MetricInstance> edited = new ArrayList<>();
        for (MetricInstance instance : model.getMetricInstances()) {
            edited.add(new MetricInstance(instance));
        }
        final ThresholdDialog dialog = action.createDialog(getProject(), profile, edited, model);
        try {
            final TableModel thresholds = dialog.metricsModel();
            assertEquals(1, thresholds.getRowCount());
            assertEquals(MetricValueFormat.format(MethodMetrics.CYCLOMATIC_COMPLEXITY, 1.0), thresholds.getValueAt(0, 2));
            assertEquals(MetricValueFormat.format(MethodMetrics.CYCLOMATIC_COMPLEXITY, 25.0), thresholds.getValueAt(0, 3));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // MTR-92: what the thresholds would flag is counted on the whole run too, whatever rows the table shows
    public void testThePreviewCountsOnTheWholeRunWithTheFilterOn() {
        final MetricInstance live = profile.getMetricInstance("method.cc");
        live.setEnabled(true);
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.bad()", 25);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.ok()", 1);
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.fine()", 2);
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), true);
        ResultsUpdates.waitForShown();
        final MetricTableModel model =
                (MetricTableModel) view.getMetricsDisplay().getTable(MetricLevel.METHOD).getModel();
        assertEquals(1, model.getRowCount());

        final EditThresholdsAction action = new EditThresholdsAction(view);
        final ThresholdDialog dialog = action.createDialog(getProject(), profile,
                List.of(new MetricInstance(live)), model);
        try {
            StauLocale.withOverride(Locale.ENGLISH, () -> {
                assertEquals("1 of 3 elements exceeds the warning", ThresholdEditorAccess.warningCountText(dialog));
                return null;
            });
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    // MTR-92: Reset All reaches every metric of the profile, and what is accepted is saved in it
    public void testResetAllReturnsTheWholeProfileToTheCatalogOnceAccepted() throws IOException {
        final MetricInstance cc = profile.getMetricInstance("method.cc");
        cc.setEnabled(true);
        cc.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        final MetricInstance loc = profile.getMetricInstance("class.loc");
        loc.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, new ThresholdSetting.Custom(900));
        MetricsProfileRepository.persistProfile(profile);
        ResultsUpdates.waitForShown();
        final MetricsView view = showResultsOf(profile);
        final MetricTableModel model =
                (MetricTableModel) view.getMetricsDisplay().getTable(MetricLevel.METHOD).getModel();
        final EditThresholdsAction action = new EditThresholdsAction(view);
        final List<MetricInstance> shown = new ArrayList<>();
        for (MetricInstance instance : model.getMetricInstances()) {
            shown.add(new MetricInstance(instance));
        }
        final ThresholdDialog dialog = action.createDialog(getProject(), profile, shown, model);
        try {
            TestDialogManager.setTestDialog(message -> Messages.YES, getTestRootDisposable());
            assertTrue(dialog.resetAll());
            // Nothing happens to the profile until the dialog is accepted
            assertEquals(new ThresholdSetting.Custom(12), cc.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));

            action.applyEdits(getProject(), profile, dialog.editedMetrics());
            ResultsUpdates.waitForShown();

            assertEquals(ThresholdSetting.INHERIT, cc.getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
            assertEquals(ThresholdSetting.INHERIT, loc.getThreshold(Side.ABOVE, ThresholdLevel.ERROR));
            assertTrue(cc.isEnabled());
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }

    private MetricsView showResultsOf(MetricsProfile profile) {
        final MetricsRun run = new MetricsRun();
        run.setProfileName(profile.getName());
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, "A.m()", 25);
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        return view;
    }
}
