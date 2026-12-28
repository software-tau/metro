package stau.metro.run;

import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.testutil.PlainTestCase;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;

import java.util.List;
import java.util.Map;
import java.util.Set;

/// The acceptances of a project and a run of one of its modules, which names a method without the module, as it does
/// not know that another one has a method of that name.
public class AcceptancesOfPartialRunTest extends PlainTestCase {

    // v(G): warning above 10, error above 20
    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Limit ERROR_ABOVE_20 = new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE);

    private static final RowOrigin APP = new RowOrigin("temp:///app/A.java", "app", "src", "A.java");

    private static Acceptances accepted(Acceptance... acceptances) {
        return Acceptances.of(List.of(acceptances));
    }

    // A run of the module app, where A.m() has a v(G) of 25, and lib may have another A.m()
    private static MetricsRun runOfApp(double complexity) {
        final MetricsRun run = new MetricsRun();
        run.setScopeKey("module:app");
        final MetricsResult methods = run.getResults(MetricLevel.METHOD);
        methods.postValue(CC, methods.keyFor("A.m()", APP), complexity);
        methods.postValue(CC, methods.keyFor("B.m()", APP), 30);
        return run;
    }

    // What a run of part of the project reads is what the project accepted of the same elements, under their keys in it
    public void testTheAcceptancesOfTheProjectWithTheKeysOfARunOfAModule() {
        final MetricsProfile profile = new MetricsProfile("p", List.of(new MetricInstance(CC)));
        final Acceptances acceptances = accepted(new Acceptance(CC, "A.m() [app]", 25, "known"),
                new Acceptance(CC, "B.m() [lib]", 40, null));

        final Acceptances read = acceptances.withKeysOf(runOfApp(25), profile);

        assertTrue(read.covers(CC, "A.m()", 25, ERROR_ABOVE_20));
        assertEquals("known", read.get(CC, "A.m()").reason());
        assertFalse("worse", read.covers(CC, "A.m()", 26, ERROR_ABOVE_20));
        assertNull("that of the other module", read.get(CC, "B.m()"));
        assertNull("the project keeps its own", acceptances.get(CC, "A.m()"));

        final MetricsRun whole = runOfApp(25);
        whole.setScopeKey("project");
        assertSame("a run of the project has the keys of the project", acceptances,
                acceptances.withKeysOf(whole, profile));
    }

    // Accepted under its name before the other module had one, and again later: as in the editor, either covers it
    public void testOfSeveralAcceptancesOfAnElementTheOneThatCoversItsValueCounts() {
        final MetricsProfile profile = new MetricsProfile("p", List.of(new MetricInstance(CC)));
        for (Acceptances acceptances : List.of(
                accepted(new Acceptance(CC, "A.m()", 22, "old"), new Acceptance(CC, "A.m() [app]", 25, "new")),
                accepted(new Acceptance(CC, "A.m()", 25, "new"), new Acceptance(CC, "A.m() [app]", 22, "old")))) {
            assertEquals("new", acceptances.withKeysOf(runOfApp(25), profile).get(CC, "A.m()").reason());
            // none covers it: that of its own key
            assertEquals(acceptances.get(CC, "A.m()"),
                    acceptances.withKeysOf(runOfApp(27), profile).get(CC, "A.m()"));
        }
    }

    public void testABaselineOfARunOfAModuleIsWrittenWithTheKeysOfTheProject() {
        final MetricsProfile profile = new MetricsProfile("p", List.of(new MetricInstance(CC)));
        final Acceptances before = accepted(new Acceptance(CC, "A.m()", 21, "parser"),
                new Acceptance(CC, "A.m() [lib]", 50, "elsewhere"));
        final MetricsRun run = runOfApp(25);
        assertEquals(Set.of("A.m()", "B.m()"),
                Acceptances.beyondThresholds(run, profile).get(MetricLevel.METHOD));

        final Acceptances.Baseline baseline = before.withBaselineOf(run, profile,
                Map.of(MetricLevel.METHOD, Map.of("A.m()", "A.m() [app]")));

        assertEquals(2, baseline.accepted());
        assertEquals(List.of(
                new Acceptance(CC, "A.m() [app]", 25, "parser"),   // with its reason, in place of the one of the name
                new Acceptance(CC, "A.m() [lib]", 50, "elsewhere"),
                new Acceptance(CC, "B.m()", 30, null)), baseline.acceptances().all());

        // within the thresholds again: it is no longer accepted, under whichever key it was
        assertEquals(List.of("A.m() [lib]", "B.m()"),
                baseline.acceptances().withBaselineOf(runOfApp(5), profile).acceptances().all().stream()
                        .map(Acceptance::element).toList());
    }

    // A module has only some of the classes of the package, so its value of the package says nothing of the rest
    public void testABaselineOfARunOfAModuleKeepsWhatTheProjectAcceptsOfAPackage() {
        final Metric cycles = PackageMetrics.NUM_CYCLIC_DEPENDENCIES;
        final MetricsProfile profile = new MetricsProfile("p", List.of(new MetricInstance(cycles)));
        final Acceptances before = accepted(new Acceptance(cycles, "healthy", 3, "known"),
                new Acceptance(cycles, "better", 5, null), new Acceptance(cycles, "worse", 1, "old"));
        final MetricsRun run = new MetricsRun();
        run.setScopeKey("module:app");
        final MetricsResult packages = run.getResults(MetricLevel.PACKAGE);
        packages.postValue(cycles, "healthy", 0);
        packages.postValue(cycles, "better", 2);
        packages.postValue(cycles, "worse", 4);
        packages.postValue(cycles, "new", 1);

        final Acceptances.Baseline ofModule = before.withBaselineOf(run, profile);

        assertEquals(List.of(new Acceptance(cycles, "better", 5, null), new Acceptance(cycles, "healthy", 3, "known"),
                new Acceptance(cycles, "new", 1, null), new Acceptance(cycles, "worse", 4, "old")),
                ofModule.acceptances().all());
        assertEquals("accepted", 3, ofModule.accepted());
        assertEquals("changed", 2, ofModule.changed());
        assertEquals("removed", 0, ofModule.removed());

        run.setScopeKey("project");
        assertEquals("a run of the project has their whole values",
                List.of(new Acceptance(cycles, "better", 2, null), new Acceptance(cycles, "new", 1, null),
                        new Acceptance(cycles, "worse", 4, "old")),
                before.withBaselineOf(run, profile).acceptances().all());
    }
}
