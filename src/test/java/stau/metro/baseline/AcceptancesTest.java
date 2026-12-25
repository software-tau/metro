package stau.metro.baseline;

import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;
import stau.metro.run.RowKeys;
import stau.metro.testutil.Languages;
import stau.metro.testutil.PlainTestCase;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;

import java.util.List;

/// The rule of an acceptance: matched by metric and key of the row, covering a value up to the accepted one in the
/// direction of the threshold, and a baseline taken from a run.
public class AcceptancesTest extends PlainTestCase {

    // Catalog thresholds (above): v(G) warning 10 / error 20; NBD warning 3 / error 5; LOC has none
    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;
    private static final Metric NESTING = MethodMetrics.NESTING_DEPTH;
    private static final Metric LOC = MethodMetrics.LINES_OF_CODE;
    private static final Metric WMC = ClassMetrics.WEIGHTED_METHOD_COMPLEXITY;

    private static final Limit ERROR_ABOVE_20 = new Limit(Side.ABOVE, ThresholdLevel.ERROR, 20, Source.REFERENCE);
    private static final Limit WARNING_BELOW_HALF = new Limit(Side.BELOW, ThresholdLevel.WARNING, 0.5, Source.PROFILE);

    private static Acceptances accepted(Acceptance... acceptances) {
        return Acceptances.of(List.of(acceptances));
    }

    public void testAValueUpToTheAcceptedOneIsCovered() {
        final Acceptances acceptances = accepted(new Acceptance(CC, "A.m()", 25, null));

        assertTrue(acceptances.covers(CC, "A.m()", 25, ERROR_ABOVE_20));
        assertTrue("better", acceptances.covers(CC, "A.m()", 22, ERROR_ABOVE_20));
        assertFalse("worse", acceptances.covers(CC, "A.m()", 26, ERROR_ABOVE_20));
        assertFalse(acceptances.covers(CC, "A.m()", Double.NaN, ERROR_ABOVE_20));
    }

    public void testBelowAThresholdALowerValueIsWorse() {
        final Acceptance acceptance = new Acceptance("class.tcc", "A", 0.3, null);

        assertTrue(Acceptances.covers(acceptance, 0.3, WARNING_BELOW_HALF));
        assertTrue("better", Acceptances.covers(acceptance, 0.4, WARNING_BELOW_HALF));
        assertFalse("worse", Acceptances.covers(acceptance, 0.2, WARNING_BELOW_HALF));
    }

    public void testOnlyTheSameMetricAndElementMatch() {
        final Acceptances acceptances = accepted(new Acceptance(CC, "A.m()", 25, "known"));

        assertNotNull(acceptances.get(CC, "A.m()"));
        assertEquals("known", acceptances.get(CC, "A.m()").reason());
        assertNull(acceptances.get(NESTING, "A.m()"));
        assertNull(acceptances.get(CC, "A.n()"));
        assertFalse(acceptances.covers(NESTING, "A.m()", 4, ERROR_ABOVE_20));
    }

    // A renamed or moved element has another key, and so does one that another module now shares a name with
    // (MTR-26): neither matches the acceptance of the old key, which stays in the file unused
    public void testARenamedOrNewlyQualifiedElementNoLongerMatches() {
        final Acceptances acceptances = accepted(new Acceptance(CC, "com.acme.Util.parse(String)", 25, null));

        assertFalse(acceptances.covers(CC, "com.acme.Util.read(String)", 25, ERROR_ABOVE_20));
        assertFalse(acceptances.covers(CC, "com.acme.io.Util.parse(String)", 25, ERROR_ABOVE_20));
        assertFalse(acceptances.covers(CC, "com.acme.Util.parse(String, int)", 25, ERROR_ABOVE_20));
        assertFalse(acceptances.covers(CC, RowKeys.qualified("com.acme.Util.parse(String)", "app"), 25,
                ERROR_ABOVE_20));

        // a qualified key is matched as it is
        final String qualified = RowKeys.qualified("com.acme.Util.parse(String)", "app");
        assertTrue(accepted(new Acceptance(CC, qualified, 25, null)).covers(CC, qualified, 25, ERROR_ABOVE_20));
    }

    public void testWithReplacesAndWithoutRemoves() {
        final Acceptances first = accepted(new Acceptance(CC, "A.m()", 25, "old"), new Acceptance(CC, "B.m()", 30, null));

        final Acceptances replaced = first.with(List.of(new Acceptance(CC, "A.m()", 27, "new")));
        assertEquals(2, replaced.size());
        assertEquals(27.0, replaced.get(CC, "A.m()").value());
        assertEquals("new", replaced.get(CC, "A.m()").reason());
        assertEquals(25.0, first.get(CC, "A.m()").value());   // immutable

        final Acceptances removed = replaced.without(List.of(Acceptance.Key.of(CC, "A.m()")));
        assertEquals(List.of(new Acceptance(CC, "B.m()", 30, null)), removed.all());
        assertSame(Acceptances.NONE, removed.without(List.of(Acceptance.Key.of(CC, "B.m()"))));
        assertSame(removed, removed.without(List.of(Acceptance.Key.of(CC, "C.m()"))));
    }

    public void testABlankReasonIsNone() {
        assertNull(new Acceptance(CC, "A.m()", 25, "  ").reason());
        assertEquals("why", new Acceptance(CC, "A.m()", 25, " why ").reason());
    }

    public void testTheOrderIsByElementThenMetric() {
        final Acceptances acceptances = accepted(new Acceptance(NESTING, "B.m()", 4, null),
                new Acceptance(CC, "B.m()", 25, null), new Acceptance(CC, "A.m()", 25, null));

        assertEquals(List.of("A.m() method.cc", "B.m() method.cc", "B.m() method.nbd"), acceptances.all().stream()
                .map(acceptance -> acceptance.element() + " " + acceptance.metricId()).toList());
    }

    public void testABaselineAcceptsEveryValueBeyondAThreshold() {
        final MetricsRun run = new MetricsRun();
        run.getResults(CC.getLevel()).postValue(CC, "A.error()", 25);
        run.getResults(CC.getLevel()).postValue(CC, "A.warning()", 12);
        run.getResults(CC.getLevel()).postValue(CC, "A.fixed()", 3);
        run.getResults(CC.getLevel()).postValue(CC, "A.reasoned()", 40);
        run.getResults(NESTING.getLevel()).postValue(NESTING, "A.error()", 2);
        run.getResults(LOC.getLevel()).postValue(LOC, "A.error()", 500);
        final MetricsProfile profile = new MetricsProfile("p",
                List.of(new MetricInstance(CC), new MetricInstance(NESTING), new MetricInstance(LOC)));
        final Acceptances before = accepted(
                new Acceptance(CC, "A.fixed()", 15, null),        // within the thresholds now: removed
                new Acceptance(CC, "A.reasoned()", 35, "parser"), // worse now: accepted again, with its reason
                new Acceptance(CC, "Other.m()", 50, "elsewhere")); // not measured by the run: kept

        final Acceptances.Baseline baseline = before.withBaselineOf(run, profile);

        assertEquals(3, baseline.accepted());
        assertEquals("A.error() and A.warning(), new, and A.reasoned(), at another value", 3, baseline.changed());
        assertEquals("A.reasoned()", 1, baseline.worsened());
        assertEquals("A.fixed()", 1, baseline.removed());
        assertEquals(List.of(
                new Acceptance(CC, "A.error()", 25, null),
                new Acceptance(CC, "A.reasoned()", 40, "parser"),
                new Acceptance(CC, "A.warning()", 12, null),
                new Acceptance(CC, "Other.m()", 50, "elsewhere")), baseline.acceptances().all());
    }

    // What a value was accepted at, and what it is now: only a worse one is a hot spot that a baseline hides
    public void testABaselineCountsWhatGotWorse() {
        final MetricsRun run = new MetricsRun();
        run.getResults(CC.getLevel()).postValue(CC, "A.better()", 21);
        run.getResults(CC.getLevel()).postValue(CC, "A.same()", 25);
        run.getResults(CC.getLevel()).postValue(CC, "A.worse()", 31);
        final MetricsProfile profile = new MetricsProfile("p", List.of(new MetricInstance(CC)));
        final Acceptances before = accepted(new Acceptance(CC, "A.better()", 25, null),
                new Acceptance(CC, "A.same()", 25, null), new Acceptance(CC, "A.worse()", 25, null));

        final Acceptances.Baseline baseline = before.withBaselineOf(run, profile);

        assertEquals(new Acceptances.Baseline(accepted(new Acceptance(CC, "A.better()", 21, null),
                new Acceptance(CC, "A.same()", 25, null), new Acceptance(CC, "A.worse()", 31, null)), 3, 2, 1, 0),
                baseline);
        assertEquals("and again, nothing is new", new Acceptances.Baseline(baseline.acceptances(), 3, 0, 0, 0),
                baseline.acceptances().withBaselineOf(run, profile));
    }

    public void testUndoingAChange() {
        final Acceptance replaced = new Acceptance(CC, "A.replaced()", 21, "parser");
        final Acceptance removed = new Acceptance(CC, "A.removed()", 15, null);
        final Acceptance other = new Acceptance(CC, "Other.m()", 50, null);
        final Acceptance added = new Acceptance(CC, "A.added()", 12, null);
        final Acceptance replacing = new Acceptance(CC, "A.replaced()", 25, "parser");
        final Acceptances before = accepted(replaced, removed, other);
        final Acceptances after = accepted(replacing, added, other);

        assertEquals(before, after.undoing(before, after));
        assertSame(Acceptances.NONE, after.undoing(Acceptances.NONE, after));

        // changed again since: the reason of one, another one accepted and one removed
        final Acceptance reasoned = new Acceptance(CC, "A.added()", 12, "why");
        final Acceptance since = new Acceptance(CC, "B.m()", 30, null);
        assertEquals(accepted(replaced, removed, reasoned, since),
                accepted(replacing, reasoned, since).undoing(before, after));
        // accepted again since the change removed it
        final Acceptance again = new Acceptance(CC, "A.removed()", 18, null);
        assertEquals(accepted(replaced, again, other), after.with(List.of(again)).undoing(before, after));
    }

    // Another version of the plugin may give other values to the same code. The version is that of the last baseline,
    // whose acceptances are all brought up to date by it; accepting one value leaves the others as they were
    public void testTheVersionIsTheOneOfTheLastBaseline() {
        final MetricsRun run = new MetricsRun();
        run.getResults(CC.getLevel()).postValue(CC, "A.m()", 25);
        final MetricsProfile profile = new MetricsProfile("p", List.of(new MetricInstance(CC)));
        final Acceptance same = new Acceptance(CC, "A.m()", 25, null);
        final Acceptance other = new Acceptance(CC, "B.m()", 30, null);
        final String current = PluginVersion.get();

        assertFalse(Acceptances.NONE.isOfOtherVersion());
        assertEquals("the first one accepted", current,
                Acceptances.NONE.with(List.of(same)).getPluginVersion());
        assertFalse(accepted(same).isOfOtherVersion());
        for (String version : new String[]{"0.0.1", null}) {
            final Acceptances old = Acceptances.of(List.of(same), version);
            assertTrue(old.isOfOtherVersion());
            assertEquals(version, old.with(List.of(other)).getPluginVersion());
            assertEquals(version, old.with(List.of(other)).without(List.of(same.key())).getPluginVersion());
            assertNull("none is of no version", old.without(List.of(same.key())).getPluginVersion());

            final Acceptances.Baseline baseline = old.withBaselineOf(run, profile);
            assertEquals("no value changed", 0, baseline.changed());
            assertEquals(current, baseline.acceptances().getPluginVersion());
            assertFalse("the version is a change to save", old.equals(baseline.acceptances()));

            assertEquals(old, baseline.acceptances().undoing(old, baseline.acceptances()));
            assertEquals("a value accepted since stays, and the version is again the one of the others",
                    Acceptances.of(List.of(same, other), version),
                    baseline.acceptances().with(List.of(other)).undoing(old, baseline.acceptances()));
        }
        Languages.english(() -> {
            assertEquals("Stau Metro 0.0.1", Acceptances.of(List.of(same), "0.0.1").versionText());
            assertEquals("an earlier version of Stau Metro", Acceptances.of(List.of(same), null).versionText());
        });
    }

    // A run read from a file has the values of the version that measured it, and one where nothing is accepted says
    // nothing of the acceptances that stay
    public void testTheVersionOfABaselineIsTheOneOfItsRun() {
        final MetricsRun run = new MetricsRun();
        run.setPluginVersion("0.0.2");
        run.getResults(CC.getLevel()).postValue(CC, "A.m()", 25);
        final MetricsRun healthy = new MetricsRun();
        healthy.getResults(CC.getLevel()).postValue(CC, "A.m()", 1);
        final MetricsProfile profile = new MetricsProfile("p", List.of(new MetricInstance(CC)));
        final Acceptances old = Acceptances.of(List.of(new Acceptance(CC, "B.m()", 30, null)), "0.0.1");

        assertEquals("0.0.2", old.withBaselineOf(run, profile).acceptances().getPluginVersion());
        assertEquals(old, old.withBaselineOf(healthy, profile).acceptances());
    }

    public void testABaselineOfAHealthyRunIsEmpty() {
        final MetricsRun run = new MetricsRun();
        run.getResults(CC.getLevel()).postValue(CC, "A.m()", 3);
        final MetricsProfile profile = new MetricsProfile("p", List.of(new MetricInstance(CC)));

        final Acceptances.Baseline baseline =
                accepted(new Acceptance(CC, "A.m()", 25, null)).withBaselineOf(run, profile);

        assertEquals(0, baseline.accepted());
        assertSame(Acceptances.NONE, baseline.acceptances());
    }

    // MTR-185: a run of the whole project, as the IDE and the CI command leave it, that calculated v(G) and NBD of the
    // methods and WMC of the classes, but not LOC: A.m() has both method values, B.n() only NBD, and class A has WMC
    private static MetricsRun wholeRun() {
        final MetricsRun run = new MetricsRun();
        run.setScopeKey("project");
        run.setCalculatedMetrics(List.of(CC, NESTING, WMC));
        run.setSourceFiles(2);
        run.setUnmeasuredLanguage(false);
        run.getResults(CC.getLevel()).postValue(CC, "A.m()", 25);
        run.getResults(NESTING.getLevel()).postValue(NESTING, "A.m()", 1);
        run.getResults(NESTING.getLevel()).postValue(NESTING, "B.n()", 4);
        run.getResults(WMC.getLevel()).postValue(WMC, "A", 60);
        return run;
    }

    // Every way an acceptance can be of something measured, or of something the run did not look at
    private static final Acceptances MIXED = accepted(
            new Acceptance(CC, "A.m()", 25, null),          // measured: kept
            new Acceptance(CC, "B.n()", 12, null),          // measured by another metric of its level: kept
            new Acceptance(CC, "Gone.m()", 30, "old"),      // not found: removed
            new Acceptance(NESTING, "Gone.m()", 5, null),   // not found: removed
            new Acceptance(LOC, "Gone.m()", 900, null),     // a metric the run did not calculate: kept
            new Acceptance("no.such.metric", "Gone.m()", 1, null), // a metric this version does not know: kept
            new Acceptance(WMC, "A", 60, null),             // measured: kept
            new Acceptance(WMC, "A.m()", 60, null),         // a method, but WMC is a class metric: not found, removed
            new Acceptance(WMC, "Gone", 70, null));         // not found: removed

    public void testARunOfTheWholeProjectFindsTheAcceptancesOfMissingElements() {
        final MetricsRun run = wholeRun();
        assertTrue(Acceptances.findsMissingElements(run));
        assertNull(Acceptances.undecidable(run));

        assertEquals(List.of(
                new Acceptance(WMC, "A.m()", 60, null),
                new Acceptance(WMC, "Gone", 70, null),
                new Acceptance(CC, "Gone.m()", 30, "old"),
                new Acceptance(NESTING, "Gone.m()", 5, null)), MIXED.missingIn(run));
        assertEquals(List.of(), accepted(new Acceptance(CC, "A.m()", 25, null)).missingIn(run));
        assertEquals(List.of(), Acceptances.NONE.missingIn(run));
    }

    // A run of part of the project does not measure elements that still exist: one of changed files, of a module, of a
    // directory, without the test sources, of a scope without a key; a snapshot or a run from the history, which do
    // not know what they calculated; and a run that measured no source file
    public void testOnlyARunOfTheWholeProjectFindsMissingElements() {
        for (String scope : new String[]{"changed:origin/main:project", "module:app", "directory:app/src",
                "project;no-tests", "custom:Production", null}) {
            final MetricsRun run = wholeRun();
            run.setScopeKey(scope);
            assertFalse(scope, Acceptances.findsMissingElements(run));
            assertEquals(scope, Acceptances.Undecidable.PART_OF_THE_PROJECT, Acceptances.undecidable(run));
            assertEquals(scope, List.of(), MIXED.missingIn(run));
        }
        final MetricsRun unknown = new MetricsRun();
        unknown.setScopeKey("project");
        unknown.setSourceFiles(2);
        unknown.getResults(CC.getLevel()).postValue(CC, "A.m()", 25);
        assertFalse(Acceptances.findsMissingElements(unknown));
        assertEquals(Acceptances.Undecidable.METRICS_NOT_KNOWN, Acceptances.undecidable(unknown));
        assertEquals(List.of(), MIXED.missingIn(unknown));

        final MetricsRun noFiles = wholeRun();
        noFiles.setSourceFiles(0);
        assertFalse(Acceptances.findsMissingElements(noFiles));
        assertEquals(Acceptances.Undecidable.NO_SOURCE_FILES, Acceptances.undecidable(noFiles));
        assertEquals(List.of(), MIXED.missingIn(noFiles));
        final MetricsRun filesNotKnown = wholeRun();
        filesNotKnown.setSourceFiles(-1);
        assertFalse(Acceptances.findsMissingElements(filesNotKnown));
    }

    // A metric that failed on a file may lack the elements of that file, and one that failed in the whole run has no
    // values: every acceptance of their level stays, those of the other levels are still looked at
    public void testALevelWithAFailedOrPartialMetricKeepsItsAcceptances() {
        final MetricsRun partial = wholeRun();
        partial.setPartialMetrics(List.of(NESTING));
        assertEquals(List.of(new Acceptance(WMC, "A.m()", 60, null), new Acceptance(WMC, "Gone", 70, null)),
                MIXED.missingIn(partial));

        final MetricsRun failed = wholeRun();
        failed.setFailedMetrics(List.of(WMC));
        assertEquals(List.of(new Acceptance(CC, "Gone.m()", 30, "old"), new Acceptance(NESTING, "Gone.m()", 5, null)),
                MIXED.missingIn(failed));
    }

    // A level whose metrics measured no element at all says nothing about which of its elements are gone
    public void testALevelWithoutElementsKeepsItsAcceptances() {
        final MetricsRun run = new MetricsRun();
        run.setScopeKey("project");
        run.setCalculatedMetrics(List.of(CC, WMC));
        run.setSourceFiles(1);
        run.setUnmeasuredLanguage(false);
        run.getResults(CC.getLevel()).postValue(CC, "A.m()", 3);
        run.getResults(CC.getLevel()).postValue(CC, "B.n()", 3);

        assertEquals(List.of(new Acceptance(CC, "Gone.m()", 30, "old")), MIXED.missingIn(run));
    }

    // The key of a row is matched as it is: an acceptance of a key qualified with its module, now that the clash is
    // gone and the row has its plain key, matches no row and is of a missing element
    public void testAnAcceptanceOfAKeyNoRowHasIsOfAMissingElement() {
        final String qualified = RowKeys.qualified("A.m()", "app");
        final Acceptance old = new Acceptance(CC, qualified, 25, null);

        assertEquals(List.of(old), accepted(old, new Acceptance(CC, "A.m()", 25, null)).missingIn(wholeRun()));
    }

    // MTR-185: a run of the whole project that could not measure every element that exists decides nothing: files of a
    // language without its support (Kotlin with the Kotlin plugin disabled), unloaded modules, shared measurement
    // settings this version did not read exactly. Settings of the IDE, or shared ones read exactly, do not stop it here
    // (the CI command asks for shared ones, the IDE says which applied)
    public void testARunThatCouldNotMeasureEveryElementFindsNoMissingElements() {
        final MetricsRun kotlinOff = wholeRun();
        kotlinOff.setUnmeasuredLanguage(true);
        // not looked for, as in a run of part of the project: never taken as all measured
        final MetricsRun notLookedFor = new MetricsRun();
        notLookedFor.setScopeKey("project");
        notLookedFor.setCalculatedMetrics(List.of(CC));
        notLookedFor.setSourceFiles(1);
        notLookedFor.getResults(CC.getLevel()).postValue(CC, "A.m()", 25);
        assertTrue(notLookedFor.hasUnmeasuredLanguage());
        assertEquals(Acceptances.Undecidable.UNMEASURED_LANGUAGE, Acceptances.undecidable(notLookedFor));
        final MetricsRun unloaded = wholeRun();
        unloaded.setUnloadedModules(true);
        final MetricsRun inexact = wholeRun();
        inexact.setSettingsSource(MetricsRun.SettingsSource.SHARED_INEXACT);
        for (var expected : java.util.Map.of(kotlinOff, Acceptances.Undecidable.UNMEASURED_LANGUAGE,
                unloaded, Acceptances.Undecidable.UNLOADED_MODULES,
                inexact, Acceptances.Undecidable.INEXACT_SETTINGS).entrySet()) {
            final MetricsRun run = expected.getKey();
            assertEquals(expected.getValue(), Acceptances.undecidable(run));
            assertFalse(Acceptances.findsMissingElements(run));
            assertEquals(List.of(), MIXED.missingIn(run));
            // a copy, as the view makes when the profile changes, keeps what the run recorded
            assertEquals(expected.getValue(), Acceptances.undecidable(run.withMetrics(metric -> true)));
        }
        for (MetricsRun.SettingsSource source : List.of(MetricsRun.SettingsSource.SHARED,
                MetricsRun.SettingsSource.IDE)) {
            final MetricsRun run = wholeRun();
            run.setSettingsSource(source);
            assertNull(Acceptances.undecidable(run));
            assertEquals(4, MIXED.missingIn(run).size());
        }
        // the scope goes first
        final MetricsRun partial = wholeRun();
        partial.setScopeKey("module:app");
        partial.setUnmeasuredLanguage(true);
        assertEquals(Acceptances.Undecidable.PART_OF_THE_PROJECT, Acceptances.undecidable(partial));
        for (Acceptances.Undecidable undecidable : Acceptances.Undecidable.values()) {
            assertFalse(undecidable.text().isBlank());
        }
    }

    // The reason that Accept... and the quick fix of the editor offer again
    public void testTheReasonThatSeveralAcceptancesShare() {
        final Acceptance.Key complexity = Acceptance.Key.of(CC, "A.a()");
        final Acceptance.Key nesting = Acceptance.Key.of(NESTING, "A.a()");
        final Acceptance.Key lines = Acceptance.Key.of(LOC, "A.a()");
        final Acceptances acceptances = accepted(new Acceptance(CC, "A.a()", 23, "Known"),
                new Acceptance(NESTING, "A.a()", 6, "Known"), new Acceptance(LOC, "A.a()", 90, "Generated"));
        assertEquals("Known", AcceptanceReason.sharedBy(acceptances, List.of(complexity)));
        assertEquals("Known", AcceptanceReason.sharedBy(acceptances, List.of(complexity, nesting)));
        assertNull("they differ", AcceptanceReason.sharedBy(acceptances, List.of(complexity, lines)));
        assertNull("one is not accepted", AcceptanceReason.sharedBy(acceptances,
                List.of(complexity, Acceptance.Key.of(CC, "A.b()"))));
        assertNull("without a reason", AcceptanceReason.sharedBy(accepted(new Acceptance(CC, "A.a()", 23, null)),
                List.of(complexity)));
    }
}
