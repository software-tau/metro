package stau.metro.metrics.classes;

import junit.framework.TestCase;
import stau.metro.core.Measurement;

import java.util.function.BiConsumer;

/// TCC, LCC and LCOM-HS of [AttributeUses], on relations given by hand, with the values worked out by hand.
public class AttributeUsesTest extends TestCase {

    private static final double DELTA = 1e-12;

    // What the metric reports: a value, a ratio as {numerator, denominator}, or null for none
    private static Object measure(AttributeUses uses, BiConsumer<AttributeUses, Measurement> metric) {
        final Object[] reported = {null};
        metric.accept(uses, new Measurement() {
            @Override
            public void value(double value) {
                assertNull("reported twice", reported[0]);
                reported[0] = value;
            }

            @Override
            public void ratio(double numerator, double denominator) {
                assertNull("reported twice", reported[0]);
                reported[0] = new double[]{numerator, denominator};
            }
        });
        return reported[0];
    }

    private static void assertRatio(double numerator, double denominator, Object reported) {
        assertTrue(String.valueOf(reported), reported instanceof double[]);
        final double[] ratio = (double[]) reported;
        assertEquals(numerator, ratio[0], DELTA);
        assertEquals(denominator, ratio[1], DELTA);
    }

    private static void assertValue(double expected, Object reported) {
        assertTrue(String.valueOf(reported), reported instanceof Double);
        assertEquals(expected, (Double) reported, DELTA);
    }

    private static AttributeUses allVisible(int methods, int attributes) {
        final AttributeUses uses = new AttributeUses(methods, attributes);
        for (int i = 0; i < methods; i++) {
            uses.visible(i);
        }
        return uses;
    }

    // The case of the card: two attributes and three methods, two use the first and one the second. Pairs: (0,1)
    // share a, (0,2) and (1,2) share nothing, so TCC = LCC = 1/3; LCOM-HS: mean (2 + 1) / 2 = 1.5, (3 - 1.5) / 2
    public void testTwoAttributesAndThreeMethods() {
        final AttributeUses uses = allVisible(3, 2);
        uses.access(0, 0);
        uses.access(1, 0);
        uses.access(2, 1);
        assertRatio(1, 3, measure(uses, AttributeUses::tightClassCohesion));
        assertRatio(1, 3, measure(uses, AttributeUses::looseClassCohesion));
        assertValue(0.75, measure(uses, AttributeUses::lackOfCohesionHendersonSellers));
    }

    // p-a, q-a,b, r-b, s-c: direct pairs (p,q) and (q,r), 2 of 6; the chain p-q-r joins (p,r) too, 3 of 6. LCOM-HS:
    // mean (2 + 2 + 1) / 3 = 5/3, (4 - 5/3) / 3 = 7/9
    public void testAChainJoinsMorePairsInLccThanInTcc() {
        final AttributeUses uses = allVisible(4, 3);
        uses.access(0, 0);
        uses.access(1, 0);
        uses.access(1, 1);
        uses.access(2, 1);
        uses.access(3, 2);
        assertRatio(2, 6, measure(uses, AttributeUses::tightClassCohesion));
        assertRatio(3, 6, measure(uses, AttributeUses::looseClassCohesion));
        assertValue(7.0 / 9, measure(uses, AttributeUses::lackOfCohesionHendersonSellers));
    }

    // 0 calls 1, which calls 2, which accesses a: 0 and 1 use a as well, through the calls. A cycle of calls ends
    public void testACallUsesWhatTheCalledMethodUses() {
        final AttributeUses uses = allVisible(4, 2);
        uses.call(0, 1);
        uses.call(1, 2);
        uses.call(2, 0);
        uses.access(2, 0);
        uses.access(3, 1);
        // (0,1), (0,2), (1,2) share a, out of 6 pairs
        assertRatio(3, 6, measure(uses, AttributeUses::tightClassCohesion));
        assertRatio(3, 6, measure(uses, AttributeUses::looseClassCohesion));
        // mean (3 + 1) / 2 = 2, (4 - 2) / 3
        assertValue(2.0 / 3, measure(uses, AttributeUses::lackOfCohesionHendersonSellers));
    }

    // A private method (1) is no member of the pairs, but what it uses counts for the methods that call it; LCOM-HS
    // counts it as a method
    public void testAPrivateMethodCountsOnlyThroughItsCallers() {
        final AttributeUses uses = new AttributeUses(3, 1);
        uses.visible(0);
        uses.visible(2);
        uses.call(0, 1);
        uses.access(1, 0);
        uses.access(2, 0);
        assertRatio(1, 1, measure(uses, AttributeUses::tightClassCohesion));
        assertRatio(1, 1, measure(uses, AttributeUses::looseClassCohesion));
        // every method uses the attribute: 0, not -0
        final Object lcomHs = measure(uses, AttributeUses::lackOfCohesionHendersonSellers);
        assertEquals(0.0, lcomHs);
    }

    // An attribute that no method uses lifts LCOM-HS above 1: mean (2 + 0 + 0) / 3, (2 - 2/3) / 1 = 4/3
    public void testUnusedAttributesLiftLcomHsAboveOne() {
        final AttributeUses uses = allVisible(2, 3);
        uses.access(0, 0);
        uses.access(1, 0);
        assertRatio(1, 1, measure(uses, AttributeUses::tightClassCohesion));
        assertValue(4.0 / 3, measure(uses, AttributeUses::lackOfCohesionHendersonSellers));
    }

    public void testNoValueWithFewerThanTwoMethodsOrWithoutAttributes() {
        final AttributeUses one = allVisible(1, 1);
        one.access(0, 0);
        final AttributeUses noAttributes = allVisible(3, 0);
        final AttributeUses oneVisible = new AttributeUses(2, 1);
        oneVisible.visible(0);
        oneVisible.access(0, 0);
        oneVisible.access(1, 0);
        for (final AttributeUses uses : new AttributeUses[]{one, noAttributes, oneVisible}) {
            assertNull(measure(uses, AttributeUses::tightClassCohesion));
            assertNull(measure(uses, AttributeUses::looseClassCohesion));
        }
        assertNull(measure(one, AttributeUses::lackOfCohesionHendersonSellers));
        assertNull(measure(noAttributes, AttributeUses::lackOfCohesionHendersonSellers));
        // two methods, one of them private: LCOM-HS has a value, every method uses the attribute
        assertValue(0, measure(oneVisible, AttributeUses::lackOfCohesionHendersonSellers));
    }

    // LCOM4: the clusters of methods linked by a shared attribute or a direct call

    public void testLinkedClustersWithoutMethodsIsZero() {
        assertEquals(0, new AttributeUses(0, 0).linkedClusters());
        assertEquals(0, new AttributeUses(0, 3).linkedClusters());
    }

    public void testALoneMethodIsOneCluster() {
        final AttributeUses uses = new AttributeUses(1, 1);
        assertEquals(1, uses.linkedClusters());
        uses.access(0, 0);
        assertEquals(1, uses.linkedClusters());
    }

    public void testARecursiveCallLinksNothingNew() {
        final AttributeUses uses = new AttributeUses(2, 1);
        uses.call(0, 0);
        assertEquals(2, uses.linkedClusters());
    }

    // a call links the two methods even if the callee accesses nothing
    public void testACallLinksMethodsThatAccessNothing() {
        final AttributeUses uses = new AttributeUses(2, 1);
        uses.call(0, 1);
        assertEquals(1, uses.linkedClusters());
    }

    public void testAnAttributeSharedByThreeMethodsMakesOneCluster() {
        final AttributeUses uses = new AttributeUses(4, 2);
        uses.access(0, 0);
        uses.access(1, 0);
        uses.access(3, 0);
        // method 2 uses another attribute that nobody else does
        uses.access(2, 1);
        assertEquals(2, uses.linkedClusters());
    }

    // {0, 1} share a and {2, 3} share b: two clusters until 1 calls 2
    public void testTwoGroupsJoinedOnlyByACall() {
        final AttributeUses uses = new AttributeUses(4, 2);
        uses.access(0, 0);
        uses.access(1, 0);
        uses.access(2, 1);
        uses.access(3, 1);
        assertEquals(2, uses.linkedClusters());
        uses.call(1, 2);
        assertEquals(1, uses.linkedClusters());
    }

    // 0 calls 1, which calls 2, which accesses a; 3 is alone
    public void testAChainOfCallsIsOneCluster() {
        final AttributeUses uses = new AttributeUses(4, 1);
        uses.call(0, 1);
        uses.call(1, 2);
        uses.access(2, 0);
        assertEquals(2, uses.linkedClusters());
    }

    public void testWithoutAttributesOnlyCallsLink() {
        final AttributeUses uses = new AttributeUses(3, 0);
        assertEquals(3, uses.linkedClusters());
        uses.call(2, 0);
        assertEquals(2, uses.linkedClusters());
    }

    // Methods that use nothing: TCC and LCC are 0; LCOM-HS is (m - 0) / (m - 1)
    public void testMethodsThatUseNoAttribute() {
        final AttributeUses uses = allVisible(3, 1);
        assertRatio(0, 3, measure(uses, AttributeUses::tightClassCohesion));
        assertRatio(0, 3, measure(uses, AttributeUses::looseClassCohesion));
        assertValue(1.5, measure(uses, AttributeUses::lackOfCohesionHendersonSellers));
    }
}
