package stau.metro.profile;

import junit.framework.TestCase;
import stau.metro.metrics.methods.MethodMetrics;

public class MetricInstanceTest extends TestCase {

    public void testEqualityFollowsTheMetricId() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        final MetricInstance sameMetric = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        sameMetric.setEnabled(true);
        final MetricInstance otherMetric = new MetricInstance(MethodMetrics.LINES_OF_CODE);

        assertFalse(instance.equals(null));
        assertFalse(instance.equals("method.cc"));
        assertEquals(instance, sameMetric);
        assertEquals(instance.hashCode(), sameMetric.hashCode());
        assertFalse(instance.equals(otherMetric));
    }
}
