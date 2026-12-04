package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.content.ContentManager;
import com.intellij.util.ui.UIUtil;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.TimeStamp;

import javax.swing.*;
import java.io.IOException;
import java.io.UncheckedIOException;

public abstract class MetricsViewTestCase extends BasePlatformTestCase {

    MetricsProfileRepository repository;

    MetricsProfile original;

    MetricsProfile profile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        ResultsToolWindow.register(getProject());
        repository = MetricsProfileRepository.getInstance();
        original = repository.getSelectedProfile();
        profile = repository.createEmptyProfile(repository.generateNewProfileName("view test"));
    }

    static MetricsRun sampleRun() {
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        run.setTimestamp(new TimeStamp());
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "A.m()", 3.0);
        return run;
    }

    ContentManager contentManager() {
        return ToolWindowManager.getInstance(getProject()).getToolWindow(MetricsView.TOOL_WINDOW_ID)
                .getContentManager();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            contentManager().removeAllContents(true);
        } finally {
            try {
                repository.deleteProfile(profile);
                repository.setSelectedProfile(original);
            } finally {
                super.tearDown();
            }
        }
    }

    // Usable inside the Runnable of english(Runnable); the views of the profile show it once this returns
    static void persist(MetricsProfile profile) {
        try {
            MetricsProfileRepository.persistProfile(profile);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        ResultsUpdates.waitForShown();
    }

    static String headerTooltip(JComponent root, String columnName) {
        final JTable table = UIUtil.findComponentsOfType(root, JTable.class).stream()
                .filter(candidate -> candidate.getModel() instanceof MetricTableModel)
                .findFirst()
                .orElse(null);
        assertNotNull(table);
        for (int column = 0; column < table.getColumnCount(); column++) {
            if (columnName.equals(table.getColumnName(column))) {
                final JComponent header = (JComponent) table.getColumnModel().getColumn(column).getHeaderRenderer()
                        .getTableCellRendererComponent(table, columnName, false, false, -1, column);
                return header.getToolTipText();
            }
        }
        throw new AssertionError("No column " + columnName);
    }

    MetricsView showViewOf(MetricsProfile profile, MetricInstance cyclomatic) {
        final MetricsRun run = sampleRun();
        run.setProfileName(profile.getName());
        run.getResults(MetricLevel.METHOD).postValue(cyclomatic.getMetric(), "A.m()", 11.0);
        final MetricsView view = new MetricsView(getProject());
        view.show(run, profile, new AnalysisScope(getProject()), false);
        ResultsUpdates.waitForShown();
        return view;
    }

    static MetricInstance enabledCyclomatic(MetricsProfile profile) {
        final MetricInstance cyclomatic = profile.getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId());
        assertNotNull(cyclomatic);
        cyclomatic.setEnabled(true);
        return cyclomatic;
    }
}
