package stau.metro.ui.results;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Change;
import stau.metro.hotspots.DesignSmell;
import stau.metro.hotspots.HotSpot;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.HotSpotFixture;
import stau.metro.ui.results.HotSpotFilter.SeverityChoice;

import java.util.ArrayList;
import java.util.List;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// Which hot spots each filter of the Summary leaves.
public class HotSpotFilterTest extends BasePlatformTestCase {

    private static List<String> left(HotSpotFilter filter, List<HotSpot> hotSpots) {
        return filter.apply(hotSpots).stream().map(HotSpot::element).toList();
    }

    public void testNoneLeavesThemAll() {
        assertFalse(HotSpotFilter.NONE.isActive());
        assertEquals(HotSpotFixture.nested(), HotSpotFilter.NONE.apply(HotSpotFixture.nested()));
    }

    // As in the tables: any part of the name in any case, or the initials of its words
    public void testTheNameIsThatOfTheWholeElement() {
        final List<HotSpot> nested = HotSpotFixture.nested();
        assertEquals(List.of("p.Big", "p.Big.sign()", "p.Big.verify()"),
                left(HotSpotFilter.NONE.withName("big"), nested));
        assertEquals(List.of("p.Util.format()"), left(HotSpotFilter.NONE.withName("format"), nested));
        assertEquals(List.of("p.KKt.top()"), left(HotSpotFilter.NONE.withName("KK"), nested));
        assertEquals(List.of(), left(HotSpotFilter.NONE.withName("nothing"), nested));
    }

    // The project is shown in the language of the plugin, and the default package has a name only there
    public void testTheNameIsAlsoTheOneThatTheRowShows() {
        final List<HotSpot> hotSpots = List.of(HotSpotFixture.type(MetricLevel.PROJECT, "project", 30),
                HotSpotFixture.type(MetricLevel.PACKAGE, "", 30), HotSpotFixture.type(MetricLevel.PACKAGE, "p", 30));
        spanish(() -> {
            assertEquals(List.of("project"), left(HotSpotFilter.NONE.withName("proyecto"), hotSpots));
            assertEquals("its key", List.of("project"), left(HotSpotFilter.NONE.withName("project"), hotSpots));
            assertEquals(List.of(""), left(HotSpotFilter.NONE.withName("por defecto"), hotSpots));
        });
        english(() -> assertEquals(List.of(""), left(HotSpotFilter.NONE.withName("(default"), hotSpots)));
    }

    public void testTheSeverity() {
        final List<HotSpot> nested = HotSpotFixture.nested();
        assertEquals(List.of("p.Util.parse()", "p.Big", "p.Big.sign()"),
                left(HotSpotFilter.NONE.withSeverity(SeverityChoice.ERRORS), nested));
        assertEquals(List.of("p.Big.verify()", "p.KKt.top()", "p.Util.format()"),
                left(HotSpotFilter.NONE.withSeverity(SeverityChoice.WARNINGS), nested));
    }

    public void testTheMetricAndTheSmell() {
        final List<HotSpot> smelly = HotSpotFixture.smelly();
        assertEquals(6, left(HotSpotFilter.NONE.withMetric(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId()), smelly)
                .size());
        assertEquals(List.of(), left(HotSpotFilter.NONE.withMetric(MethodMetrics.LINES_OF_CODE.getId()), smelly));
        assertEquals(List.of("p.Util.parse()", "p.Big.sign()"),
                left(HotSpotFilter.NONE.withSmell(DesignSmell.FEATURE_ENVY), smelly));
        assertEquals(List.of("p.Big.sign()"),
                left(HotSpotFilter.NONE.withSmell(DesignSmell.FEATURE_ENVY).withName("big"), smelly));
    }

    // The worst of those that pass the others, so that "10 worst" of a package are ten
    public void testTheWorstAreCountedAfterTheOtherFilters() {
        final List<HotSpot> hotSpots = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            hotSpots.add(HotSpotFixture.method("p.A.m" + i + "()", 100 - i, Change.NONE));
            hotSpots.add(HotSpotFixture.type(MetricLevel.CLASS, "p.C" + i, 100 - i));
        }
        final HotSpotFilter worst = HotSpotFilter.NONE.withSeverity(SeverityChoice.WORST);
        assertEquals(hotSpots.subList(0, 10), worst.apply(hotSpots));
        final List<String> ofA = left(worst.withName("p.A."), hotSpots);
        assertEquals(HotSpotFilter.WORST_COUNT, ofA.size());
        assertEquals("p.A.m0()", ofA.get(0));
        assertEquals("p.A.m9()", ofA.get(9));
    }
}
