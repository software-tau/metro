package stau.metro.ui.charts;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Severity;
import stau.metro.thresholds.Source;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

public class ChartTextsTest extends BasePlatformTestCase {

    public void testElementsOfEveryLevel() {
        for (MetricLevel level : MetricLevel.values()) {
            assertFalse(level.exportName(), english(() -> ChartTexts.elements(level)).isEmpty());
        }
        assertEquals("Methods", english(() -> ChartTexts.elements(MetricLevel.METHOD)));
        assertEquals("Métodos", spanish(() -> ChartTexts.elements(MetricLevel.METHOD)));
    }

    public void testAxisTitleKeepsTheAbbreviation() {
        assertEquals("Cyclomatic Complexity (v(G))",
                english(() -> ChartTexts.axisTitle(MethodMetrics.CYCLOMATIC_COMPLEXITY)));
        assertEquals("Complejidad ciclomática (v(G))",
                spanish(() -> ChartTexts.axisTitle(MethodMetrics.CYCLOMATIC_COMPLEXITY)));
    }

    public void testLimitLabels() {
        final Limit warning = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10, Source.REFERENCE);
        final Limit ratio = new Limit(Side.BELOW, ThresholdLevel.ERROR, 0.2, Source.PROFILE);

        assertEquals("Warning > 10 (reference)", english(() -> ChartTexts.limit(warning, false)));
        assertEquals("Aviso > 10 (referencia)", spanish(() -> ChartTexts.limit(warning, false)));
        assertEquals("Error < 20% (profile)", english(() -> ChartTexts.limit(ratio, true)));
    }

    // G-10: a custom limit of 12.25 % is not labelled 12.2 %
    public void testLimitLabelsKeepTheDecimalsOfTheLimit() {
        final Limit percent = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 0.1225, Source.PROFILE);
        final Limit count = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10.125, Source.PROFILE);

        assertEquals("Warning > 12.25% (profile)", english(() -> ChartTexts.limit(percent, true)));
        assertEquals("Warning > 10.125 (profile)", english(() -> ChartTexts.limit(count, false)));
        assertEquals("Aviso > 10,125 (perfil)", spanish(() -> ChartTexts.limit(count, false)));
    }

    public void testZones() {
        assertEquals("OK → Warning", english(() -> ChartTexts.zoneChange(Severity.OK, Severity.WARNING)));
        assertEquals("Dentro", spanish(() -> ChartTexts.zone(Severity.OK)));
        assertEquals("", english(() -> ChartTexts.zone(Severity.NONE)));
    }
}
