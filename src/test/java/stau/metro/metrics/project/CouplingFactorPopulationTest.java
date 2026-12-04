package stau.metro.metrics.project;

import stau.metro.testutil.MetricTestCase;

/// The classes Coupling factor counts are those of the dependency map (found on the benchmark corpus, where four
/// classes declared inside anonymous classes were missing from the denominator while the map had them): a class
/// declared inside an anonymous class has no row, and it is part of the class that holds the anonymous class.
public class CouplingFactorPopulationTest extends MetricTestCase {

    public void testAClassInsideAnAnonymousClassIsPartOfTheClassThatHoldsIt() {
        final double cf = calculate(ProjectMetrics.COUPLING_FACTOR, """
                public class A {
                    Object o = new Object() {
                        class Member { B b; }
                    };
                }
                """, "public class B {}").get("project");

        // A and B: 2 possible couplings; A uses B through Member
        assertEquals(1.0 / 2.0, cf, 1e-9);
    }

    // guard: anonymous and local classes are still part of the class that holds them
    public void testAnonymousAndLocalClassesAreNotCounted() {
        final double cf = calculate(ProjectMetrics.COUPLING_FACTOR, """
                public class A {
                    Object o = new Object() { B b; };
                    void m() { class Local { B b; } }
                }
                """, "public class B {}").get("project");

        // A and B: 2 possible couplings; A uses B
        assertEquals(1.0 / 2.0, cf, 1e-9);
    }
}
