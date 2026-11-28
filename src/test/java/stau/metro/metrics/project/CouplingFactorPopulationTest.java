package stau.metro.metrics.project;

import stau.metro.testutil.MetricTestCase;

/// The classes Coupling factor counts are those of the dependency map: a class declared inside an anonymous class is
/// one of its own (found on the benchmark corpus, where four such classes were missing from the denominator).
public class CouplingFactorPopulationTest extends MetricTestCase {

    public void testAClassInsideAnAnonymousClassIsCounted() {
        final double cf = calculate(ProjectMetrics.COUPLING_FACTOR, """
                public class A {
                    Object o = new Object() {
                        class Member { B b; }
                    };
                }
                """, "public class B {}").get("project");

        // A, Member and B: 3 * 2 possible couplings; Member uses B
        assertEquals(1.0 / 6.0, cf, 1e-9);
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
