package stau.metro.ui.profile;

import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Profiles;
import stau.metro.ui.help.ShownExplanation;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.util.Enumeration;

public abstract class ConfigurationDialogTestCase extends BasePlatformTestCase {

    static final String CYCLOMATIC = "method.cc";

    MetricsProfileRepository repository;

    MetricsProfile originalSelection;

    MetricsProfile quickHealthCheck;

    MetricsProfile copy;

    MetricsConfigurationDialog dialog;

    boolean originalGrouping;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        originalGrouping = StauMetroConfig.getInstance().isGroupMetricsByAspect();
        StauMetroConfig.getInstance().setGroupMetricsByAspect(true);
        repository = MetricsProfileRepository.getInstance();
        originalSelection = repository.getSelectedProfile();
        quickHealthCheck = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        repository.setSelectedProfile(quickHealthCheck);
        copy = repository.duplicateSelectedProfile(repository.generateNewProfileName("dialog test"));
        repository.setSelectedProfile(quickHealthCheck);
        dialog = new MetricsConfigurationDialog(getProject(), repository);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            StauMetroConfig.getInstance().setGroupMetricsByAspect(originalGrouping);
            Disposer.dispose(dialog.getDisposable());
            repository.deleteProfile(copy);
            repository.setSelectedProfile(originalSelection);
        } finally {
            super.tearDown();
        }
    }

    /// The text of the description pane, without its markup
    String describedText() {
        return ShownExplanation.plainText(dialog.descriptionPane());
    }

    /// The heading of what the description pane shows: the name of a metric, of a group or of a profile
    String describedTitle() {
        return describedText().strip().lines().findFirst().orElse("").strip();
    }

    void selectMetric(String metricId) {
        final DefaultMutableTreeNode root = (DefaultMutableTreeNode) dialog.metricsTree().getModel().getRoot();
        final Enumeration<?> nodes = root.depthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            final DefaultMutableTreeNode node = (DefaultMutableTreeNode) nodes.nextElement();
            if (node.getUserObject() instanceof MetricInstance instance
                    && instance.getMetric().getId().equals(metricId)) {
                dialog.metricsTree().setSelectionPath(new TreePath(node.getPath()));
                return;
            }
        }
        fail("no node for " + metricId);
    }
}
