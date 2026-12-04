package stau.metro.ui.results;

import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.openapi.application.ApplicationInfo;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import kotlin.Unit;
import stau.metro.catalog.Direction;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;
import stau.metro.metrics.packages.PackageMetrics;

import javax.swing.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ChartsProviderTest extends BasePlatformTestCase {

    // The charts module of the IDE of the tests: a platform module in 2026.2, a module of the Charts plugin later
    private static String chartsModuleOfThisLine() {
        return ApplicationInfo.getInstance().getBuild().getBaselineVersion() >= 263
                ? "stau.metro.charts.plugin" : "stau.metro.charts.platform";
    }

    public void testOnlyTheChartsModuleOfThePlatformLineLoads() {
        final List<String> loaded = new ArrayList<>();
        ChartsProvider.EP_NAME.processWithPluginDescriptor((provider, descriptor) -> {
            loaded.add(((IdeaPluginDescriptor) descriptor).getDescriptorPath() + ": " + provider.getClass().getName());
            return Unit.INSTANCE;
        });

        assertEquals(List.of(chartsModuleOfThisLine() + ".xml: stau.metro.ui.charts.ChartsDialogProvider"), loaded);
        assertNotNull(ChartsProvider.getInstance());
    }

    public void testTheProviderKnowsWhichMetricsHaveCharts() {
        final ChartsProvider charts = ChartsProvider.getInstance();
        assertNotNull(charts);

        assertTrue(charts.hasCharts(MethodMetrics.CYCLOMATIC_COMPLEXITY, false));
        // A recursive metric of packages only has the changes since a snapshot
        assertFalse(charts.hasCharts(PackageMetrics.LINES_OF_CODE_RECURSIVE, false));
        assertTrue(charts.hasCharts(PackageMetrics.LINES_OF_CODE_RECURSIVE, true));
    }

    // MTR-92: the small histogram of the threshold editor comes from the provider, as a component or a text
    public void testTheProviderBuildsTheSmallHistogramOfTheThresholdEditor() {
        final ChartsProvider charts = ChartsProvider.getInstance();
        assertNotNull(charts);
        final List<Limit> limits = List.of(new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.PROFILE));

        final JComponent histogram = charts.createHistogram(ChartData.ofValues(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                limits, Map.of("A.a()", 3.0, "A.b()", 12.0, "A.c()", 40.0)), getTestRootDisposable());
        final JComponent empty = charts.createHistogram(
                ChartData.ofValues(MethodMetrics.CYCLOMATIC_COMPLEXITY, limits, Map.of()), getTestRootDisposable());

        assertFalse(histogram instanceof JLabel);
        assertTrue(empty instanceof JLabel);
    }

    public void testTheDataOfAWholeRunHasTheZonesOfItsLimitsAndLeavesOutWhatHasNoScale() {
        final List<Limit> limits = List.of(new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.PROFILE),
                new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.PROFILE));
        final Map<String, Double> values = new LinkedHashMap<>();
        values.put("A.a()", 3.0);
        values.put("A.b()", 12.0);
        values.put("A.c()", 40.0);
        values.put("A.d()", Double.POSITIVE_INFINITY);

        final ChartData data = ChartData.ofValues(MethodMetrics.CYCLOMATIC_COMPLEXITY, limits, values);

        assertEquals(Direction.HIGHER_IS_WORSE, data.direction());
        assertEquals(4, data.elements().size());
        assertEquals(3, data.valued().size());
        assertEquals(1, data.outOfScale());
        assertEquals(0, data.missingCount());
        assertEquals(List.of(Severity.OK, Severity.WARNING, Severity.ERROR),
                data.valued().stream().map(ChartElement::currentZone).toList());
        assertFalse(data.hasSnapshot());
    }
}
