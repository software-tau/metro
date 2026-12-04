package stau.metro.ui.profile;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import javax.swing.tree.DefaultMutableTreeNode;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicReference;

public class MetricTreeRebindTest extends BasePlatformTestCase {

    private static final String CYCLOMATIC = "method.cc";

    private MetricTreeNode leafOf(MetricTree tree, String metricId) {
        final Enumeration<?> nodes = ((DefaultMutableTreeNode) tree.getModel().getRoot()).depthFirstEnumeration();
        while (nodes.hasMoreElements()) {
            final MetricTreeNode node = (MetricTreeNode) nodes.nextElement();
            if (node.getUserObject() instanceof MetricInstance instance
                    && instance.getMetric().getId().equals(metricId)) {
                return node;
            }
        }
        throw new AssertionError("no leaf for " + metricId);
    }

    public void testAMetricTheProfileDoesNotHaveIsUncheckedWithoutError() {
        final MetricsProfile full = new MetricsProfile(MetricsProfileRepository.getInstance().getSelectedProfile());
        final MetricInstance cyclomatic = full.getMetricInstance(CYCLOMATIC);
        assertNotNull(cyclomatic);
        cyclomatic.setEnabled(true);
        final MetricsProfile missing = new MetricsProfile(full);
        missing.removeMetricInstance(CYCLOMATIC);
        final AtomicReference<MetricsProfile> shown = new AtomicReference<>(full);
        final MetricTree tree = new MetricTree(shown::get, new MetricTree.ToggleListener() {
            @Override
            public void metricToggled(MetricInstance instance) {
            }

            @Override
            public void groupToggled() {
            }
        });
        assertTrue(leafOf(tree, CYCLOMATIC).enabled);

        shown.set(missing);
        tree.rebindToProfile();

        assertFalse(leafOf(tree, CYCLOMATIC).enabled);

        shown.set(full);
        tree.rebindToProfile();

        assertTrue(leafOf(tree, CYCLOMATIC).enabled);
    }
}
