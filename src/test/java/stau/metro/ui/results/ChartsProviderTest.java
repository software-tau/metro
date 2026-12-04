package stau.metro.ui.results;

import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.openapi.application.ApplicationInfo;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import kotlin.Unit;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;

import java.util.ArrayList;
import java.util.List;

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
}
