package stau.metro.run;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Metric;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;

import java.util.List;

public class MetricsResultTest extends BasePlatformTestCase {

    private static MetricInstance instance(Metric metric, Double lower, Double upper) {
        final MetricInstance instance = new MetricInstance(metric);
        instance.setEnabled(true);
        if (lower != null) {
            instance.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(lower));
        }
        if (upper != null) {
            instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(upper));
        }
        return instance;
    }

    private static MetricsProfile profile(MetricInstance... instances) {
        return new MetricsProfile("test", List.of(instances));
    }

    @SuppressWarnings("StringOperationCanBeSimplified")
    public void testEveryMetricOfAnElementSharesOneKey() {
        final MetricsResult results = new MetricsResult();
        final String first = new String("A.m()");

        results.postValue(MethodMetrics.CYCLOMATIC_COMPLEXITY, first, 1.0);
        results.postValue(MethodMetrics.LINES_OF_CODE, new String("A.m()"), 2.0);

        assertSame(first, results.canonicalKey(new String("A.m()")));
        assertSame(first, results.getMeasuredObjects()[0]);
        assertEquals(2.0, results.getValueForMetric(MethodMetrics.LINES_OF_CODE, "A.m()"));
    }

    public void testMissingValueDoesNotRaiseWarning() {
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricsResult result = new MetricsResult();
        result.postValue(loc, "x", 10.0);
        result.postValue(cc, "y", 1.0);

        assertFalse(result.hasWarnings(profile(instance(loc, 5.0, null), instance(cc, null, null))));
    }

    public void testDisabledMetricDoesNotRaiseWarning() {
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricsResult result = new MetricsResult();
        result.postValue(loc, "x", 10.0);
        final MetricInstance disabled = instance(loc, null, 5.0);
        disabled.setEnabled(false);

        assertFalse(result.hasWarnings(profile(disabled)));
    }

    public void testRatioThresholdsArePercentages() {
        final MetricDefinition ratio = ClassMetrics.PERCENT_METHODS_JAVADOCED;
        final MetricsProfile profile = profile(instance(ratio, null, 50.0));
        final MetricsResult above = new MetricsResult();
        above.postValue(ratio, "A", 3.0, 5.0);
        final MetricsResult below = new MetricsResult();
        below.postValue(ratio, "A", 2.0, 5.0);

        assertTrue(above.hasWarnings(profile));
        assertFalse(below.hasWarnings(profile));
        assertEquals(1, above.filterRowsWithoutWarnings(profile).getMeasuredObjects().length);
        assertEquals(0, below.filterRowsWithoutWarnings(profile).getMeasuredObjects().length);
    }

    public void testFilteredRowsDoNotGetInventedValues() {
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricsResult result = new MetricsResult();
        result.postValue(loc, "x", 10.0);
        result.postValue(cc, "y", 1.0);

        final MetricsResult filtered =
                result.filterRowsWithoutWarnings(profile(instance(loc, null, 5.0), instance(cc, null, null)));

        assertEquals(10.0, filtered.getValueForMetric(loc, "x"));
        assertNull(filtered.getValueForMetric(cc, "x"));
    }

    public void testCatalogThresholdsApplyWithoutProfileLimits() {
        final MetricDefinition cc = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricsResult result = new MetricsResult();
        result.postValue(cc, "complex", 12.0);
        result.postValue(cc, "simple", 2.0);
        final MetricsProfile profile = profile(instance(cc, null, null));

        assertTrue(result.hasWarnings(profile));
        assertEquals(List.of("complex"), List.of(result.filterRowsWithoutWarnings(profile).getMeasuredObjects()));
    }

    public void testAggregatesOfMetricWithoutValuesAreNull() {
        final MetricDefinition loc = MethodMetrics.LINES_OF_CODE;
        final MetricsResult result = new MetricsResult();

        assertNull(result.getMinimumForMetric(loc));
        assertNull(result.getMaximumForMetric(loc));
        assertNull(result.getTotalForMetric(loc));
        assertNull(result.getAverageForMetric(loc));
    }

    public void testRatioWithoutDenominatorHasNoValueAndNoWarning() {
        final MetricDefinition ratio = ClassMetrics.PERCENT_METHODS_JAVADOCED;
        final MetricsResult result = new MetricsResult();
        result.postValue(ratio, "Marker", 0.0, 0.0);
        result.postValue(ratio, "Documented", 3.0, 5.0);

        assertNull(result.getValueForMetric(ratio, "Marker"));
        assertEquals(0.6, result.getMinimumForMetric(ratio));
        assertEquals(0.6, result.getMaximumForMetric(ratio));
        assertEquals(0.6, result.getAverageForMetric(ratio));
        assertEquals(2, result.getMeasuredObjects().length);
        // Warn below 50%: the marker has nothing to document, so it is not a warning
        assertFalse(result.hasWarnings(profile(instance(ratio, 50.0, null))));
    }

    public void testFilteredRowsKeepTheirFractions() {
        final MetricDefinition ratio = ClassMetrics.PERCENT_METHODS_JAVADOCED;
        final MetricsResult result = new MetricsResult();
        result.postValue(ratio, "A", 3.0, 5.0);
        result.postValue(ratio, "B", 1.0, 1.0);
        // Warn above 50%: both rows stay
        final MetricsProfile profile = profile(instance(ratio, null, 50.0));

        final MetricsResult filtered = result.filterRowsWithoutWarnings(profile);

        assertEquals(2, filtered.getMeasuredObjects().length);
        // The average is the ratio of the sums, not the mean of the ratios
        assertEquals(4.0 / 6.0, filtered.getAverageForMetric(ratio));
        assertEquals(result.getAverageForMetric(ratio), filtered.getAverageForMetric(ratio));
    }
}
