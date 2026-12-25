package stau.metro.catalog;

import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.testutil.TestMetric;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.PlainTestCase;


public class AspectSelectionTest extends PlainTestCase {

    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;          // Complexity
    private static final Metric LOC = MethodMetrics.LINES_OF_CODE;            // Size
    private static final Metric OUTSIDE = TestMetric.outsideCatalog(MetricLevel.METHOD);           // Other

    public void testRankFollowsTheAspectOrderWithOtherLast() {
        assertEquals(QualityAspect.SIZE.ordinal(), AspectSelection.rank(LOC));
        assertEquals(QualityAspect.COMPLEXITY.ordinal(), AspectSelection.rank(CC));
        assertEquals(QualityAspect.values().length, AspectSelection.rank(OUTSIDE));
    }
}
