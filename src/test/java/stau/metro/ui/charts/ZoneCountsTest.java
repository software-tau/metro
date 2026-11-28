package stau.metro.ui.charts;

import junit.framework.TestCase;
import stau.metro.thresholds.Severity;

import java.util.List;

public class ZoneCountsTest extends TestCase {

    public void testCountsEachZoneAndIgnoresNone() {
        final ZoneCounts counts = ZoneCounts.of(List.of(Severity.OK, Severity.OK, Severity.WARNING, Severity.ERROR,
                Severity.NONE));

        assertEquals(new ZoneCounts(2, 1, 1), counts);
        assertEquals(2, counts.get(Severity.OK));
        assertEquals(1, counts.get(Severity.WARNING));
        assertEquals(1, counts.get(Severity.ERROR));
        assertEquals(0, counts.get(Severity.NONE));
    }
}
