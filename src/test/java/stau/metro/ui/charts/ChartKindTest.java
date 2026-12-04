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

    private static Metric metric(MetricLevel level, Aggregation aggregation) {
        return MetricDefinition.define("Id", level, aggregation, m -> null);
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
        assertEquals("Map", StauLocale.withOverride(Locale.ENGLISH, MAP::title));
        assertEquals("Mapa", StauLocale.withOverride(StauLocale.SPANISH, MAP::title));
    }

    public void testTheMapIsForTheLevelsWithCode() {
        for (MetricLevel level : List.of(MetricLevel.METHOD, MetricLevel.CLASS, MetricLevel.INTERFACE)) {
            assertEquals(List.of(DISTRIBUTION, CUMULATIVE, CONCENTRATION, MAP),
                    ChartKind.available(metric(level, Aggregation.SUM), false));
            assertEquals(List.of(DISTRIBUTION, CUMULATIVE, MAP),
                    ChartKind.available(metric(level, Aggregation.RATIO), false));
        }
        for (MetricLevel level : List.of(MetricLevel.PACKAGE, MetricLevel.MODULE, MetricLevel.FILE_TYPE,
                MetricLevel.PROJECT)) {
            assertFalse(ChartKind.available(metric(level, Aggregation.SUM), true).contains(MAP));
        }
    }

    public void testTheMapIsLastAndNeverTheInitialTab() {
        final List<ChartKind> plain = ChartKind.available(metric(MetricLevel.METHOD, Aggregation.SUM), false);
        final List<ChartKind> snapshot = ChartKind.available(metric(MetricLevel.METHOD, Aggregation.SUM), true);
        assertEquals(List.of(DISTRIBUTION, CUMULATIVE, CONCENTRATION, CHANGES, MAP), snapshot);
        assertEquals(DISTRIBUTION, ChartKind.initial(plain));
        assertEquals(CHANGES, ChartKind.initial(snapshot));
    }
}
