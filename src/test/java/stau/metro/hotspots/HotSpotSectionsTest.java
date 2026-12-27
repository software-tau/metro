package stau.metro.hotspots;

import junit.framework.TestCase;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.run.ElementPlace;
import stau.metro.run.ElementPlaces;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.HotSpotFixture;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// The hot spots of the Summary under their package and their module, by where the run found each element.
public class HotSpotSectionsTest extends TestCase {

    private static final Map<String, MetricLevel> TYPES = Map.of("a.One", MetricLevel.CLASS, "a.b.Two",
            MetricLevel.CLASS, "a.Same [app]", MetricLevel.CLASS, "a.Same [lib]", MetricLevel.CLASS);

    private final MetricsRun run = new MetricsRun();

    private void place(MetricLevel level, String element, @Nullable String module, String packageName) {
        run.getResults(level).setPlaceForMeasuredObject(element, new ElementPlace(module, packageName));
    }

    private List<HotSpotEntry> sections(List<HotSpot> shown, List<HotSpot> all) {
        return HotSpotSections.of(HotSpotGroups.group(shown, TYPES), HotSpotGroups.group(all, TYPES),
                ElementPlaces.of(run));
    }

    // "PACKAGE a (2)" with the hot spots inside counted, one level in for each row it is inside of
    private static List<String> outline(List<? extends HotSpotEntry> entries) {
        final List<String> lines = new ArrayList<>();
        outline(entries, "", lines);
        return lines;
    }

    private static void outline(List<? extends HotSpotEntry> entries, String indent, List<String> lines) {
        for (HotSpotEntry entry : entries) {
            lines.add(indent + entry.level() + " " + entry.element() + " (" + entry.inside().size() + ")"
                    + (entry.hotSpot() == null ? "" : " hot"));
            if (entry instanceof HotSpotSection section) {
                outline(section.entries(), indent + "  ", lines);
            }
        }
    }

    public void testTheClassesAreUnderTheirPackageInTheOrderOfTheWorst() {
        place(MetricLevel.CLASS, "a.One", "app", "a");
        place(MetricLevel.CLASS, "a.b.Two", "app", "a.b");
        final List<HotSpot> hotSpots = List.of(HotSpotFixture.method("a.b.Two.m()", 60, Change.NONE),
                HotSpotFixture.type(MetricLevel.CLASS, "a.One", 40),
                HotSpotFixture.type(MetricLevel.PACKAGE, "a", 30),
                HotSpotFixture.type(MetricLevel.CLASS, "a.b.Two", 12),
                HotSpotFixture.type(MetricLevel.PROJECT, "demo", 11));

        assertEquals(List.of("PACKAGE a.b (2)", "  CLASS a.b.Two (1) hot", "PACKAGE a (1) hot",
                "  CLASS a.One (0) hot", "PROJECT demo (0) hot"), outline(sections(hotSpots, hotSpots)));
    }

    // The name says a.Outer.Inner: only the run knows that a.Outer is a package and not a class
    public void testThePackageIsTheOneOfTheRunNotOfTheName() {
        place(MetricLevel.METHOD, "a.Outer.Inner.m()", "app", "a.Outer");
        place(MetricLevel.METHOD, "a.Other.Inner.m()", "app", "a");
        final List<HotSpot> hotSpots = List.of(HotSpotFixture.method("a.Outer.Inner.m()", 60, Change.NONE),
                HotSpotFixture.method("a.Other.Inner.m()", 50, Change.NONE),
                HotSpotFixture.method("unknown.C.m()", 40, Change.NONE));

        assertEquals(List.of("PACKAGE a.Outer (1)", "  METHOD a.Outer.Inner.m() (0) hot", "PACKAGE a (1)",
                "  METHOD a.Other.Inner.m() (0) hot", "METHOD unknown.C.m() (0) hot"),
                outline(sections(hotSpots, hotSpots)));
    }

    public void testWithSeveralModulesThePackagesAreUnderTheirModule() {
        place(MetricLevel.CLASS, "a.Same [app]", "app", "a");
        place(MetricLevel.CLASS, "a.Same [lib]", "lib", "a");
        place(MetricLevel.CLASS, "a.b.Two", "lib", "a.b");
        final List<HotSpot> hotSpots = List.of(HotSpotFixture.type(MetricLevel.CLASS, "a.Same [lib]", 60),
                HotSpotFixture.type(MetricLevel.PACKAGE, "a", 50),
                HotSpotFixture.type(MetricLevel.PACKAGE, "a.b", 45),
                HotSpotFixture.type(MetricLevel.MODULE, "app", 40),
                HotSpotFixture.type(MetricLevel.CLASS, "a.Same [app]", 30));

        final List<HotSpotEntry> sections = sections(hotSpots, hotSpots);

        // the package a is in both modules, and its value is that of both: it has a row of its own
        assertEquals(List.of("MODULE lib (2)", "  PACKAGE a (1)", "    CLASS a.Same [lib] (0) hot",
                "  PACKAGE a.b (0) hot", "PACKAGE a (0) hot", "MODULE app (1) hot", "  PACKAGE a (1)",
                "    CLASS a.Same [app] (0) hot"), outline(sections));
        assertEquals(List.of("app", "lib"), ((HotSpotSection) sections.get(1)).modules());
        assertEquals(List.of(), ((HotSpotSection) sections.get(0)).modules());
    }

    // The module row says the same as its packages, so with one module there is none, unless it is a hot spot itself
    public void testWithOneModuleThereIsNoRowForIt() {
        place(MetricLevel.CLASS, "a.One", "app", "a");
        final List<HotSpot> hotSpots = List.of(HotSpotFixture.type(MetricLevel.CLASS, "a.One", 60),
                HotSpotFixture.type(MetricLevel.MODULE, "app", 40));

        assertEquals(List.of("PACKAGE a (1)", "  CLASS a.One (0) hot", "MODULE app (0) hot"),
                outline(sections(hotSpots, hotSpots)));
    }

    public void testASectionSaysHowManyHotSpotsAreHidden() {
        place(MetricLevel.CLASS, "a.One", "app", "a");
        place(MetricLevel.CLASS, "a.b.Two", "lib", "a.b");
        final HotSpot one = HotSpotFixture.type(MetricLevel.CLASS, "a.One", 60);
        final HotSpot method = HotSpotFixture.method("a.One.m()", 50, Change.NONE);
        final HotSpot two = HotSpotFixture.type(MetricLevel.CLASS, "a.b.Two", 40);

        final List<HotSpotEntry> sections = sections(List.of(one), List.of(one, method, two));

        final HotSpotSection app = (HotSpotSection) sections.get(0);
        assertEquals(1, sections.size());
        assertEquals("app", app.element());
        assertEquals(1, app.hidden());
        assertEquals(1, ((HotSpotSection) app.entries().get(0)).hidden());
    }

    // A filter that leaves a method takes the values of its class away, not its row, and the order follows what is left
    public void testAFilterKeepsTheClassOfAMethodThatItLeaves() {
        final HotSpot one = HotSpotFixture.type(MetricLevel.CLASS, "a.One", 60);
        final HotSpot two = HotSpotFixture.type(MetricLevel.CLASS, "a.b.Two", 50);
        final HotSpot first = HotSpotFixture.method("a.One.first()", 40, Change.NONE);
        final HotSpot second = HotSpotFixture.method("a.One.second()", 30, Change.NONE);
        final List<HotSpotGroup> groups = HotSpotGroups.group(List.of(one, two, first, second), TYPES);

        assertEquals(List.of(new HotSpotGroup(MetricLevel.CLASS, "a.b.Two", two, List.of()),
                new HotSpotGroup(MetricLevel.CLASS, "a.One", null, List.of(second), 1, true)),
                HotSpotGroups.keep(groups, List.of(two, second)));
        assertEquals(List.of(new HotSpotGroup(MetricLevel.CLASS, "a.One", one, List.of(), 2, false)),
                HotSpotGroups.keep(groups, List.of(one)));
        assertEquals(groups, HotSpotGroups.keep(groups, List.of(one, two, first, second)));
        assertEquals(List.of(), HotSpotGroups.keep(groups, List.of()));
    }
}
