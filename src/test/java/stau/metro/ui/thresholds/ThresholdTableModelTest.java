package stau.metro.ui.thresholds;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricDefinition;
import stau.metro.i18n.StauLocale;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;

import java.util.List;
import java.util.Locale;

public class ThresholdTableModelTest extends BasePlatformTestCase {

    public void testThresholdsColumnSummarisesEffectiveLimits() {
        final MetricDefinition metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final MetricInstance instance = new MetricInstance(metric);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(12));
        final MetricsResult result = new MetricsResult();
        result.postValue(metric, "A.m()", 3.0);
        final ThresholdTableModel model = new ThresholdTableModel(List.of(instance), result);

        assertEquals("Warning > 12 (your profile) · Error > 20",
                StauLocale.withOverride(Locale.ENGLISH, () -> model.getValueAt(0, 4)));
        assertFalse(model.isCellEditable(0, 4));
        assertSame(instance, model.getMetricInstance(0));
    }

    public void testAFilterLeavesOutTheMetricsWhoseNameOrAbbreviationDoesNotHaveItsWords() {
        final MetricInstance cc = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        final MetricInstance loc = new MetricInstance(MethodMetrics.LINES_OF_CODE);
        final ThresholdTableModel model = new ThresholdTableModel(List.of(cc, loc), new MetricsResult());
        StauLocale.withOverride(Locale.ENGLISH, () -> {
            model.setFilter("cyclomatic");
            assertEquals(1, model.getRowCount());
            assertSame(cc, model.getMetricInstance(0));
            assertEquals(0, model.rowOf(cc));
            assertEquals(-1, model.rowOf(loc));

            model.setFilter("LOC");
            assertEquals(1, model.getRowCount());
            assertSame(loc, model.getMetricInstance(0));

            model.setFilter("  ");
            assertEquals(2, model.getRowCount());
            return null;
        });
    }
}
