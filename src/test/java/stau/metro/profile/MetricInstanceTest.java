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

    public void testResetThresholdsInheritsTheCatalogAndKeepsTheMetricEnabled() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        instance.setEnabled(true);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        instance.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1));

        instance.resetThresholds();

        for (Side side : Side.values()) {
            for (ThresholdLevel level : ThresholdLevel.values()) {
                assertEquals(ThresholdSetting.INHERIT, instance.getThreshold(side, level));
            }
        }
        assertTrue(instance.isEnabled());
    }
}
