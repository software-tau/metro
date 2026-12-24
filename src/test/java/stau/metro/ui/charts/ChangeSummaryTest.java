package stau.metro.ui.charts;

import junit.framework.TestCase;
import stau.metro.catalog.Direction;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartElement;

import java.util.ArrayList;
import java.util.List;

import static stau.metro.thresholds.Severity.*;

public class ChangeSummaryTest extends TestCase {

    private static ChartElement element(String name, Double before, Double after, Severity zoneBefore,
                                        Severity zoneAfter) {
        return new ChartElement(name, after, before, zoneAfter, zoneBefore);
    }

    private static List<ChartElement> elements() {
        return List.of(
                element("same", 5.0, 5.0, OK, OK),
                element("up", 5.0, 12.0, OK, WARNING),
                element("down", 12.0, 4.0, WARNING, OK),
                element("big", 10.0, 30.0, OK, ERROR),
                element("new", null, 25.0, NONE, ERROR),
                element("newOk", null, 3.0, NONE, OK),
                element("gone", 7.0, null, OK, NONE));
    }

    private static List<String> names(ChangeSummary summary) {
        return summary.ranking().stream().map(ChangeSummary.Row::name).toList();
    }

    public void testCountsAndZones() {
        final ChangeSummary summary = ChangeSummary.of(elements(), Direction.HIGHER_IS_WORSE);

        assertEquals(7, summary.total());
        assertEquals(0, summary.notCompared());
        assertEquals(2, summary.added());
        assertEquals(1, summary.removed());
        assertEquals(new ZoneCounts(4, 1, 0), summary.before());
        assertEquals(new ZoneCounts(3, 1, 2), summary.after());
        assertEquals(new ZoneCounts(1, 0, 1), summary.addedZones());
    }

    public void testWorseningDependsOnTheDirection() {
        assertEquals(List.of("big", "up"), names(ChangeSummary.of(elements(), Direction.HIGHER_IS_WORSE)));
        assertEquals(List.of("down"), names(ChangeSummary.of(elements(), Direction.HIGHER_IS_BETTER)));
        final ChangeSummary neutral = ChangeSummary.of(elements(), Direction.NEUTRAL);
        assertEquals(List.of("big", "down", "up"), names(neutral));
        assertTrue(neutral.neutral());
    }

    public void testRowsKeepValuesAndZones() {
        final ChangeSummary.Row big = ChangeSummary.of(elements(), Direction.HIGHER_IS_WORSE).ranking().get(0);

        assertEquals(new ChangeSummary.Row("big", 10.0, 30.0, 20.0, OK, ERROR), big);
    }

    public void testStatistics() {
        final ChangeSummary summary = ChangeSummary.of(elements(), Direction.HIGHER_IS_WORSE);

        assertEquals(7.8, summary.statsBefore().mean(), 1e-9);
        assertEquals(7.0, summary.statsBefore().median(), 1e-9);
        assertEquals(12.0, summary.statsBefore().max(), 1e-9);
        assertEquals(79.0 / 6, summary.statsAfter().mean(), 1e-9);
        assertEquals(5.0, summary.statsAfter().median(), 1e-9);
        assertEquals(30.0, summary.statsAfter().max(), 1e-9);
    }

    public void testNothingToCompare() {
        final ChangeSummary summary = ChangeSummary.of(List.of(element("new", null, 1.0, NONE, OK)),
                Direction.HIGHER_IS_WORSE);

        assertTrue(summary.ranking().isEmpty());
        assertNull(summary.statsBefore());
        assertEquals(1, summary.added());
        assertFalse(summary.noneCompared());
    }

    private static ChartElement notCompared(String name, Double now, Severity zone) {
        return new ChartElement(name, now, null, zone, NONE, null, true);
    }

    // MTR-192: an element that a snapshot of the files changed since a reference did not measure is not new, only not
    // compared. Its value now has none to compare with, so it is on neither side: the snapshot and now are the same
    // elements, but for those added and removed
    public void testAnElementNotComparedIsOnNeitherSide() {
        final List<ChartElement> compared = List.of(element("new", null, 25.0, NONE, ERROR),
                element("same", 21.0, 21.0, ERROR, ERROR), element("up", 5.0, 12.0, OK, WARNING));
        final List<ChartElement> elements = new ArrayList<>(compared);
        elements.add(1, notCompared("untouched", 30.0, ERROR));
        elements.add(notCompared("withoutValue", null, NONE));

        final ChangeSummary summary = ChangeSummary.of(elements, Direction.HIGHER_IS_WORSE);

        assertEquals(3, summary.total());
        assertEquals(2, summary.notCompared());
        assertFalse(summary.noneCompared());
        assertEquals(1, summary.added());
        assertEquals(new ZoneCounts(0, 0, 1), summary.addedZones());
        assertEquals(new ZoneCounts(1, 0, 1), summary.before());
        assertEquals(new ZoneCounts(0, 1, 2), summary.after());
        assertEquals(25.0, summary.statsAfter().max(), 1e-9);
        assertEquals(ChangeSummary.of(compared, Direction.HIGHER_IS_WORSE).statsAfter(), summary.statsAfter());
        assertEquals(List.of("up"), names(summary));
    }

    public void testNoElementCompared() {
        final ChangeSummary summary = ChangeSummary.of(List.of(notCompared("a", 30.0, ERROR),
                notCompared("b", 3.0, OK)), Direction.HIGHER_IS_WORSE);

        assertEquals(0, summary.total());
        assertEquals(2, summary.notCompared());
        assertTrue(summary.noneCompared());
        assertEquals(0, summary.added());
        assertEquals(new ZoneCounts(0, 0, 0), summary.after());
        assertNull(summary.statsAfter());
        assertTrue(summary.ranking().isEmpty());
    }
}
