package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricDefinition;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.StauLocale;

import java.util.List;
import java.util.Locale;

import static stau.metro.ui.charts.ChartKind.*;

public class ChartKindTest extends BasePlatformTestCase {

    private static Metric metric(Aggregation aggregation, boolean recursive) {
        final MetricDefinition definition = MetricDefinition.define("Id", MetricLevel.PACKAGE, aggregation, m -> null);
        return recursive ? definition.recursive() : definition;
    }

    public void testTabsByAggregationWithoutSnapshot() {
        assertEquals(List.of(DISTRIBUTION, CUMULATIVE, CONCENTRATION),
                ChartKind.available(metric(Aggregation.SUM, false), false));
        assertEquals(List.of(DISTRIBUTION, CUMULATIVE), ChartKind.available(metric(Aggregation.NONE, false), false));
        assertEquals(List.of(DISTRIBUTION, CUMULATIVE), ChartKind.available(metric(Aggregation.AVERAGE, false), false));
        assertEquals(List.of(DISTRIBUTION, CUMULATIVE), ChartKind.available(metric(Aggregation.RATIO, false), false));
        assertEquals(List.of(), ChartKind.available(metric(Aggregation.SUM, true), false));
        assertEquals(List.of(), ChartKind.available(metric(Aggregation.RATIO, true), false));
    }

    public void testRecursiveMetricsHaveNoDistribution() {
        final List<ChartKind> recursive = ChartKind.available(metric(Aggregation.SUM, true), false);
        assertFalse(recursive.contains(DISTRIBUTION));
        assertFalse(recursive.contains(CUMULATIVE));
        assertFalse(recursive.contains(CONCENTRATION));
        final List<ChartKind> plain = ChartKind.available(metric(Aggregation.SUM, false), false);
        assertTrue(plain.contains(DISTRIBUTION));
        assertTrue(plain.contains(CUMULATIVE));
        assertTrue(plain.contains(CONCENTRATION));
    }

    public void testSnapshotAddsChanges() {
        assertEquals(List.of(DISTRIBUTION, CUMULATIVE, CONCENTRATION, CHANGES),
                ChartKind.available(metric(Aggregation.SUM, false), true));
        assertEquals(List.of(CHANGES), ChartKind.available(metric(Aggregation.SUM, true), true));
    }

    public void testInitialTabIsChangesWhenThereIsASnapshot() {
        assertEquals(CHANGES, ChartKind.initial(ChartKind.available(metric(Aggregation.SUM, false), true)));
        assertEquals(DISTRIBUTION, ChartKind.initial(ChartKind.available(metric(Aggregation.SUM, false), false)));
    }

    public void testTitlesAreTranslated() {
        assertEquals("Distribution", StauLocale.withOverride(Locale.ENGLISH, DISTRIBUTION::title));
        assertEquals("Distribución", StauLocale.withOverride(StauLocale.SPANISH, DISTRIBUTION::title));
        assertEquals("Cambios", StauLocale.withOverride(StauLocale.SPANISH, CHANGES::title));
    }
}
