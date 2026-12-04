package stau.metro.profile;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.core.PrebuiltMetricProfile;

import java.util.Set;
import java.util.TreeSet;

public class QuickHealthCheckProfileTest extends BasePlatformTestCase {

    public void testContainsExactlyTheEssentialMetrics() {
        final Set<String> expected = new TreeSet<>();
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric.getId());
            if (concept != null && concept.essential()) {
                expected.add(metric.getId());
            }
        }
        final Set<String> actual = new TreeSet<>();
        for (MetricProvider provider : CatalogTestSupport.builtInProviders()) {
            for (PrebuiltMetricProfile profile : provider.getPrebuiltProfiles()) {
                if (PrebuiltMetricProfile.QUICK_HEALTH_CHECK.equals(profile.getId())) {
                    actual.addAll(profile.getMetricIds());
                }
            }
        }
        assertEquals(26, expected.size());
        assertEquals(expected, actual);
    }
}
