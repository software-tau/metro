package stau.metro.hotspots;

import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.HotSpotFixture;
import stau.metro.testutil.PlainTestCase;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static stau.metro.hotspots.HotSpotGroups.group;
import static stau.metro.hotspots.HotSpotGroups.nameIn;
import static stau.metro.hotspots.HotSpotGroups.ownerOf;
import static stau.metro.testutil.HotSpotFixture.method;
import static stau.metro.testutil.HotSpotFixture.type;

public class HotSpotGroupsTest extends PlainTestCase {

    private static List<String> elements(List<HotSpot> hotSpots) {
        return hotSpots.stream().map(HotSpot::element).toList();
    }

    private static void post(MetricsRun run, Metric metric, String element, double value) {
        run.getResults(metric.getLevel()).postValue(metric, element, value);
    }

    public void testAJavaMethodBelongsToItsClass() {
        assertEquals("com.acme.Esign", ownerOf("com.acme.Esign.sign(Request)", Set.of("com.acme.Esign")));
        assertEquals("A", ownerOf("A.m()", Set.of("A")));          // default package
        assertNull(ownerOf("p.Ab.m()", Set.of("p.A")));            // "p.A" is not followed by '.' or '$'
    }

    public void testTheLongestClassWins() {
        assertEquals("p.Outer.Inner", ownerOf("p.Outer.Inner.m()", Set.of("p.Outer", "p.Outer.Inner")));
        assertEquals("p.Outer", ownerOf("p.Outer.Inner.m()", Set.of("p.Outer")));   // Inner has no row
    }

    public void testAnonymousAndLocalClassesGoUnderTheClassThatHasARow() {
        assertEquals("p.A", ownerOf("p.A$1.m()", Set.of("p.A")));
        assertEquals("p.A", ownerOf("p.A$1Local.run()", Set.of("p.A")));
        assertEquals("p.Outer.Inner", ownerOf("p.Outer.Inner$2.m()", Set.of("p.Outer", "p.Outer.Inner")));
    }

    public void testKotlinKeys() {
        final Set<String> types = Set.of("p.C", "p.C.Companion");
        assertEquals("p.C", ownerOf("p.C.twice.get()", types));          // an accessor
        assertEquals("p.C", ownerOf("p.C.String.ext(Int)", types));      // an extension declared in the class
        assertEquals("p.C", ownerOf("p.C.constructor(Int)", types));
        assertEquals("p.C", ownerOf("p.C.f(Int)#2", types));
        assertEquals("p.C.Companion", ownerOf("p.C.Companion.create()", types));
        assertNull(ownerOf("p.KKt.f()", types));                         // top level: the file class has no row
        assertNull(ownerOf("p.KKt.String.ext(Int)", types));
    }

    public void testAQualifiedMethodBelongsToTheClassWithItsQualifier() {
        final Set<String> types = Set.of("p.A [app]", "p.A [lib]", "p.B");
        assertEquals("p.A [lib]", ownerOf("p.A.m() [lib]", types));
        assertEquals("p.A [app, src]", ownerOf("p.A.m() [app, src]", Set.of("p.A [app, src]")));
        assertEquals("p.B", ownerOf("p.B.m()", types));
        // a method without a clash does not tell which of the two classes it is in
        assertNull(ownerOf("p.A.n()", types));
        assertNull(ownerOf("p.B.m() [lib]", types));
        assertEquals("m()", nameIn("p.A.m() [lib]", "p.A [lib]"));
    }

    public void testTheOwnerIsLookedForBeforeTheFirstParenthesis() {
        final Set<String> types = Set.of("p.C", "p.C.m(a", "p.C.(Int) -> Unit");
        assertEquals("p.C", ownerOf("p.C.m(a.B)", types));
        assertEquals("p.C", ownerOf("p.C.(Int) -> Unit.ext()", types));  // a function type as the receiver
        assertEquals("p.CTest", ownerOf("p.CTest.returns 1.5 (rounded)()", Set.of("p.CTest")));   // backticks
    }

    public void testWithoutClassRowsNoMethodHasAnOwner() {
        assertNull(ownerOf("p.C.m()", Set.of()));
        assertNull(ownerOf("m()", Set.of("p.C")));
    }

    public void testTheNameInsideTheClass() {
        assertEquals("sign(Request)", nameIn("com.acme.Esign.sign(Request)", "com.acme.Esign"));
        assertEquals("$1.m()", nameIn("p.A$1.m()", "p.A"));
        assertEquals("Inner.m()", nameIn("p.Outer.Inner.m()", "p.Outer"));
        assertEquals("twice.get()", nameIn("p.C.twice.get()", "p.C"));
        assertEquals("f(Int)#2", nameIn("p.C.f(Int)#2", "p.C"));
    }

    public void testMethodsGoUnderTheirClassWorstGroupFirst() {
        final List<HotSpotGroup> groups = group(HotSpotFixture.nested(), HotSpotFixture.TYPES);
        assertEquals(List.of("p.Util", "p.Big", "p.KKt.top()"), groups.stream().map(HotSpotGroup::element).toList());
        assertEquals(MetricLevel.CLASS, groups.get(0).level());
        assertNull(groups.get(0).hotSpot());                                        // a context row
        assertEquals(List.of("p.Util.parse()", "p.Util.format()"), elements(groups.get(0).methods()));
        assertEquals("p.Big", groups.get(1).hotSpot().element());
        assertEquals(List.of("p.Big.sign()", "p.Big.verify()"), elements(groups.get(1).methods()));
        assertEquals(MetricLevel.METHOD, groups.get(2).level());
        assertEquals("p.KKt.top()", groups.get(2).hotSpot().element());
        assertEquals(List.of(), groups.get(2).methods());
    }

    public void testAClassThatFollowsItsMethodJoinsTheSameGroup() {
        final List<HotSpotGroup> groups = group(List.of(method("p.C.m()", 60, Change.NONE),
                type(MetricLevel.CLASS, "p.C", 12)), Map.of("p.C", MetricLevel.CLASS));
        assertEquals(1, groups.size());
        assertEquals("p.C", groups.get(0).hotSpot().element());
        assertEquals(List.of("p.C.m()"), elements(groups.get(0).methods()));
    }

    public void testAClassWithoutMethodsBeyondAThresholdHasNone() {
        final List<HotSpotGroup> groups = group(List.of(type(MetricLevel.CLASS, "p.C", 40)),
                Map.of("p.C", MetricLevel.CLASS));
        assertEquals(1, groups.size());
        assertNotNull(groups.get(0).hotSpot());
        assertEquals(List.of(), groups.get(0).methods());
    }

    public void testAnInterfaceGroupsItsMethods() {
        final List<HotSpotGroup> groups = group(List.of(method("p.I.m()", 30, Change.NONE)),
                Map.of("p.I", MetricLevel.INTERFACE));
        assertEquals(1, groups.size());
        assertEquals(MetricLevel.INTERFACE, groups.get(0).level());
        assertEquals("p.I", groups.get(0).element());
        assertNull(groups.get(0).hotSpot());
        assertEquals(List.of("p.I.m()"), elements(groups.get(0).methods()));
    }

    public void testANestedClassIsItsOwnGroup() {
        final List<HotSpotGroup> groups = group(List.of(type(MetricLevel.CLASS, "p.Outer", 40),
                        type(MetricLevel.CLASS, "p.Outer.Inner", 30)),
                Map.of("p.Outer", MetricLevel.CLASS, "p.Outer.Inner", MetricLevel.CLASS));
        assertEquals(List.of("p.Outer", "p.Outer.Inner"), groups.stream().map(HotSpotGroup::element).toList());
        assertEquals(List.of(), groups.get(0).methods());
        assertEquals(List.of(), groups.get(1).methods());
    }

    public void testWithoutClassRowsTheListIsFlat() {
        final List<HotSpotGroup> groups = group(HotSpotFixture.nested(), Map.of());
        assertEquals(elements(HotSpotFixture.nested()), groups.stream().map(HotSpotGroup::element).toList());
        for (HotSpotGroup group : groups) {
            assertNotNull(group.hotSpot());
            assertEquals(List.of(), group.methods());
        }
    }

    public void testTypesOfARun() {
        final MetricsRun run = new MetricsRun();
        post(run, ClassMetrics.WEIGHTED_METHOD_COMPLEXITY, "p.C", 5);
        post(run, InterfaceMetrics.NUM_IMPLEMENTATIONS, "p.I", 2);
        post(run, MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.C.m()", 3);
        assertEquals(Map.of("p.C", MetricLevel.CLASS, "p.I", MetricLevel.INTERFACE), HotSpotGroups.typesOf(run));
    }
}
