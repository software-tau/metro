package stau.metro.metrics;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.CatalogTestSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.core.PrebuiltMetricProfile;

import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

public class LinesOfCodeProfileTest extends BasePlatformTestCase {

    /// The `LinesOfCode` family: loc, cloc, jloc, rloc and ncloc (also its product and test variants).
    private static final Pattern LINES_OF_CODE_ID =
            Pattern.compile("^[a-z-]+\\.((c|j|r|nc)?loc|ncloc-(product|test))$");

    public void testContainsEveryLinesOfCodeMetric() {
        final Set<String> missing = new TreeSet<>();
        for (Metric metric : CatalogTestSupport.builtInMetrics()) {
            if (LINES_OF_CODE_ID.matcher(metric.getId()).matches()) {
                missing.add(metric.getId());
            }
        }
        for (MetricProvider provider : CatalogTestSupport.builtInProviders()) {
            for (PrebuiltMetricProfile profile : provider.getPrebuiltProfiles()) {
                if ("lines-of-code".equals(profile.getId())) {
                    missing.removeAll(profile.getMetricIds());
                }
            }
        }
        assertEquals(Set.of(), missing);
    }
}
