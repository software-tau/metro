package stau.metro.thresholds;

import junit.framework.TestCase;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.testutil.TestMetric;

import java.util.List;

public class ThresholdResolverTest extends TestCase {

    private static final Metric OUTSIDE_CATALOG = TestMetric.outsideCatalog(MetricLevel.CLASS);

    private static MetricInstance cyclomatic() {
        return new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
    }

    private static Severity severity(MetricInstance instance, Double value) {
        return ThresholdResolver.assess(instance, value).severity();
    }

    public void testInheritsReferenceThresholds() {
        assertEquals(List.of(new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE),
                        new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE)),
                ThresholdResolver.effectiveLimits(cyclomatic()));
    }

    public void testComparisonIsStrict() {
        final MetricInstance instance = cyclomatic();
        assertEquals(Severity.OK, severity(instance, 10.0));
        assertEquals(Severity.WARNING, severity(instance, 10.5));
        assertEquals(Severity.WARNING, severity(instance, 20.0));
        final Assessment error = ThresholdResolver.assess(instance, 21.0);
        assertEquals(Severity.ERROR, error.severity());
        assertEquals(new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE), error.crossed());
        assertEquals(2, error.limits().size());
    }

    public void testCustomValueReplacesReference() {
        final MetricInstance instance = cyclomatic();
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        assertEquals(List.of(new Limit(Side.ABOVE, ThresholdLevel.WARNING, 12, Source.PROFILE),
                        new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE)),
                ThresholdResolver.effectiveLimits(instance));
        assertEquals(Severity.OK, severity(instance, 11.0));
    }

    public void testOffDisablesReference() {
        final MetricInstance instance = cyclomatic();
        instance.setThreshold(Side.ABOVE, ThresholdLevel.ERROR, ThresholdSetting.OFF);
        assertEquals(Severity.WARNING, severity(instance, 25.0));
    }

    public void testErrorWinsOverFartherWarning() {
        final MetricInstance instance = cyclomatic();
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(25));
        final Assessment assessment = ThresholdResolver.assess(instance, 22.0);
        assertEquals(Severity.ERROR, assessment.severity());
        assertEquals(ThresholdLevel.ERROR, assessment.crossed().level());
    }

    public void testNeutralMetricOnlyUsesProfileThresholds() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.LINES_OF_CODE);
        assertEquals(Severity.NONE, severity(instance, 500.0));
        instance.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(5));
        final Assessment assessment = ThresholdResolver.assess(instance, 3.0);
        assertEquals(Severity.WARNING, assessment.severity());
        assertEquals(Source.PROFILE, assessment.crossed().source());
    }

    public void testRatioCustomValuesArePercentages() {
        final MetricInstance instance = new MetricInstance(ClassMetrics.PERCENT_METHODS_JAVADOCED);
        instance.setThreshold(Side.BELOW, ThresholdLevel.WARNING, new ThresholdSetting.Custom(50));
        assertEquals(List.of(new Limit(Side.BELOW, ThresholdLevel.WARNING, 0.5, Source.PROFILE)),
                ThresholdResolver.effectiveLimits(instance));
        assertEquals(Severity.WARNING, severity(instance, 0.4));
        assertEquals(Severity.OK, severity(instance, 0.5));
    }

    public void testRecursiveRatioCustomValueIsAPercentage() {
        final MetricInstance instance = new MetricInstance(PackageMetrics.COMMENT_RATIO_RECURSIVE);
        assertTrue(instance.getMetric().isRecursive());
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(25));
        assertEquals(Severity.WARNING, severity(instance, 0.30));
        assertEquals(Severity.OK, severity(instance, 0.20));
    }

    public void testSingleLevelReferences() {
        final MetricInstance lcom = new MetricInstance(ClassMetrics.LACK_OF_COHESION_OF_METHODS);
        assertEquals(Severity.OK, severity(lcom, 1.0));
        assertEquals(Severity.WARNING, severity(lcom, 2.0));
        final MetricInstance cycles = new MetricInstance(PackageMetrics.NUM_CYCLIC_DEPENDENCIES);
        assertEquals(Severity.OK, severity(cycles, 0.0));
        assertEquals(Severity.ERROR, severity(cycles, 1.0));
    }

    public void testNullAndNaNAreNotAssessed() {
        assertSame(Assessment.NONE, ThresholdResolver.assess(cyclomatic(), null));
        assertSame(Assessment.NONE, ThresholdResolver.assess(cyclomatic(), Double.NaN));
    }

    public void testMetricOutsideCatalogUsesOnlyProfile() {
        final MetricInstance instance = new MetricInstance(OUTSIDE_CATALOG);
        assertEquals(Severity.NONE, severity(instance, 4.0));
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(3));
        assertEquals(Severity.WARNING, severity(instance, 4.0));
    }

    public void testAssessWithResolvedLimitsFollowsTheSameRule() {
        final MetricInstance instance = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        final List<Limit> limits = ThresholdResolver.effectiveLimits(instance);

        for (Double value : new Double[]{null, Double.NaN, 5.0, 10.0, 15.0, 25.0, Double.POSITIVE_INFINITY}) {
            assertEquals(String.valueOf(value), ThresholdResolver.assess(instance, value),
                    ThresholdResolver.assess(limits, value));
        }
        assertEquals(Assessment.NONE, ThresholdResolver.assess(List.of(), 99.0));
    }

    public void testReferenceValue() {
        final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        assertEquals(10.0, ThresholdResolver.referenceValue(metric, Side.ABOVE, ThresholdLevel.WARNING));
        assertEquals(20.0, ThresholdResolver.referenceValue(metric, Side.ABOVE, ThresholdLevel.ERROR));
        assertNull(ThresholdResolver.referenceValue(metric, Side.BELOW, ThresholdLevel.WARNING));
        assertNull(ThresholdResolver.referenceValue(OUTSIDE_CATALOG, Side.ABOVE, ThresholdLevel.WARNING));
    }
}
