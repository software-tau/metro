package stau.metro.baseline;

import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jdom.Element;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.PluginVersion;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/// The acceptances of a project: changed in the EDT, saved as the state of the component, read again when the file
/// changes on disk, and told on the topic.
public class ProjectBaselineTest extends BasePlatformTestCase {

    private static final Metric CC = MethodMetrics.CYCLOMATIC_COMPLEXITY;

    private ProjectBaseline baseline;
    private final AtomicInteger told = new AtomicInteger();

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        baseline = ProjectBaseline.getInstance(getProject());
        getProject().getMessageBus().connect(getTestRootDisposable())
                .subscribe(BaselineListener.TOPIC, told::incrementAndGet);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            // the light project is shared by the tests
            baseline.loadState(new Element("state"));
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    public void testAcceptAndRemove() {
        assertTrue(ProjectBaseline.isAvailable(getProject()));
        assertTrue(baseline.getAcceptances().isEmpty());

        baseline.accept(List.of(new Acceptance(CC, "A.m()", 25, "known")));
        assertEquals(1, told.get());
        assertEquals(25.0, ProjectBaseline.acceptancesOf(getProject()).get(CC, "A.m()").value());

        baseline.accept(List.of(new Acceptance(CC, "A.m()", 25, "known")));
        assertEquals("nothing changed, nothing told", 1, told.get());

        baseline.remove(List.of(Acceptance.Key.of(CC, "A.m()")));
        assertEquals(2, told.get());
        assertTrue(baseline.getAcceptances().isEmpty());
    }

    public void testTheStateIsTheFile() {
        baseline.accept(List.of(new Acceptance(CC, "A.m()", 25, null)));

        assertEquals("""
                        <state formatVersion="1" pluginVersion="%s">
                          <accepted element="A.m()" metric="method.cc" value="25" />
                        </state>""".formatted(PluginVersion.get()),
                JDOMUtil.write(baseline.getState()));
    }

    // Accepting one more value leaves the others as another version gave them, so the file keeps saying so; a baseline
    // of a run brings the version up to date, and tells the views, although it changes no value
    public void testOnlyABaselineBringsTheVersionOfTheFileUpToDate() throws Exception {
        baseline.loadState(JDOMUtil.load("""
                <state formatVersion="1" pluginVersion="0.0.1">
                  <accepted element="A.bad()" metric="method.cc" value="25" />
                </state>"""));
        baseline.accept(List.of(new Acceptance(CC, "B.m()", 30, null)));
        assertEquals("0.0.1", baseline.getState().getAttributeValue("pluginVersion"));
        assertTrue(baseline.getAcceptances().isOfOtherVersion());
        final MetricsRun run = new MetricsRun();
        run.getResults(CC.getLevel()).postValue(CC, "A.bad()", 25);
        final List<Acceptance> before = baseline.getAcceptances().all();
        told.set(0);

        baseline.createFrom(run, new MetricsProfile("p", List.of(new MetricInstance(CC))));

        assertEquals(before, baseline.getAcceptances().all());
        assertEquals(PluginVersion.get(), baseline.getState().getAttributeValue("pluginVersion"));
        assertFalse(baseline.getAcceptances().isOfOtherVersion());
        assertEquals(1, told.get());
    }

    // A pull or a checkout changes the file: the platform loads it again, and the views are told
    public void testAChangeOnDiskIsTold() throws Exception {
        baseline.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <accepted element="A.m()" metric="method.cc" value="30" />
                </state>"""));

        assertEquals(1, told.get());
        assertEquals(30.0, baseline.getAcceptances().get(CC, "A.m()").value());

        baseline.noStateLoaded();   // the file was deleted
        assertEquals(2, told.get());
        assertTrue(baseline.getAcceptances().isEmpty());
    }

    // The first reading is part of the creation of the service, which the first to ask for it starts: a listener told
    // then, in the EDT, asked for the service inside its own creation and the IDE waited for itself forever, so only
    // the readings after it are told
    public void testTheFirstReadingIsNotTold() throws Exception {
        final ProjectBaseline created = new ProjectBaseline(getProject());

        created.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <accepted element="A.m()" metric="method.cc" value="30" />
                </state>"""));

        assertEquals(0, told.get());
        assertEquals(30.0, created.getAcceptances().get(CC, "A.m()").value());

        created.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <accepted element="A.m()" metric="method.cc" value="31" />
                </state>"""));
        assertEquals(1, told.get());
    }

    // What cannot be read stays in the file when the acceptances change
    public void testWhatIsNotReadIsWrittenBack() throws Exception {
        final Element state = JDOMUtil.load("""
                <state formatVersion="1">
                  <accepted element="A.o()" metric="method.cc" value="many" />
                  <accepted element="A.m()" metric="method.cc" value="30" />
                  <group name="parsers" />
                </state>""");
        baseline.loadState(state);
        assertEquals("as it was read until they change", JDOMUtil.write(state), JDOMUtil.write(baseline.getState()));

        baseline.accept(List.of(new Acceptance(CC, "A.n()", 25, null)));
        assertEquals("""
                        <state formatVersion="1">
                          <accepted element="A.m()" metric="method.cc" value="30" />
                          <accepted element="A.n()" metric="method.cc" value="25" />
                          <accepted element="A.o()" metric="method.cc" value="many" />
                          <group name="parsers" />
                        </state>""",
                JDOMUtil.write(baseline.getState()));
    }

    // Writing a newer format in this one would lose what this version does not know
    public void testANewerFormatIsNeverWritten() throws Exception {
        final Element state = JDOMUtil.load("""
                <state formatVersion="2">
                  <accepted element="A.m()" metric="method.cc" value="30" since="2027" />
                </state>""");
        baseline.loadState(state);
        assertTrue(baseline.isReadOnly());
        assertFalse(ProjectBaseline.isWritable(getProject()));
        assertEquals(30.0, baseline.getAcceptances().get(CC, "A.m()").value());

        baseline.accept(List.of(new Acceptance(CC, "A.n()", 25, null)));
        baseline.remove(List.of(Acceptance.Key.of(CC, "A.m()")));

        assertEquals(1, baseline.getAcceptances().size());
        assertEquals(JDOMUtil.write(state), JDOMUtil.write(baseline.getState()));

        baseline.noStateLoaded();   // the file was deleted
        assertTrue(ProjectBaseline.isWritable(getProject()));
    }

    public void testCreateFromARun() {
        final MetricsRun run = new MetricsRun();
        run.getResults(CC.getLevel()).postValue(CC, "A.bad()", 25);
        run.getResults(CC.getLevel()).postValue(CC, "A.ok()", 1);

        final int accepted = baseline.createFrom(run, new MetricsProfile("p", List.of(new MetricInstance(CC))));

        assertEquals(1, accepted);
        assertEquals(List.of(new Acceptance(CC, "A.bad()", 25, null)), baseline.getAcceptances().all());
        assertEquals(1, told.get());
    }

    // ONB-08: undoing a baseline gives the file the content it had, in one change, with the entries it could not read
    public void testUndoingABaselineGivesTheFileItsContentBack() throws Exception {
        baseline.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <accepted element="A.bad()" metric="method.cc" value="21" reason="parser" />
                  <accepted element="A.ok()" metric="method.cc" value="15" />
                  <accepted element="A.unread()" metric="method.cc" value="many" />
                </state>"""));
        final String file = JDOMUtil.write(baseline.getState());
        final Acceptances before = baseline.getAcceptances();
        final MetricsRun run = new MetricsRun();
        run.getResults(CC.getLevel()).postValue(CC, "A.bad()", 25);
        run.getResults(CC.getLevel()).postValue(CC, "A.ok()", 1);
        baseline.createFrom(run, new MetricsProfile("p", List.of(new MetricInstance(CC))));
        assertFalse(file.equals(JDOMUtil.write(baseline.getState())));
        told.set(0);

        baseline.undo(before, baseline.getAcceptances());

        assertEquals(before, baseline.getAcceptances());
        assertEquals(file, JDOMUtil.write(baseline.getState()));
        assertEquals(1, told.get());
    }

    // MTR-185: the acceptances of the elements a run of the whole project no longer finds are removed in one change,
    // and restoring them gives back those that nothing replaced since
    public void testRemoveMissingAndRestore() {
        final Acceptance kept = new Acceptance(CC, "A.m()", 25, null);
        final Acceptance gone = new Acceptance(CC, "Gone.m()", 30, "old");
        final Acceptance renamed = new Acceptance(CC, "Renamed.m()", 40, null);
        baseline.accept(List.of(kept, gone, renamed));
        final MetricsRun run = wholeRun();
        told.set(0);

        final List<Acceptance> removed = baseline.removeMissing(run);

        assertEquals(List.of(gone, renamed), removed);
        assertEquals(List.of(kept), baseline.getAcceptances().all());
        assertEquals(1, told.get());
        assertEquals("nothing left to remove", List.of(), baseline.removeMissing(run));
        assertEquals("nothing changed, nothing told", 1, told.get());

        final Acceptance acceptedAgain = new Acceptance(CC, "Renamed.m()", 45, "new");
        baseline.accept(List.of(acceptedAgain));
        baseline.restore(removed);
        assertEquals(List.of(kept, gone, acceptedAgain), baseline.getAcceptances().all());

        final MetricsRun module = wholeRun();
        module.setScopeKey("module:app");
        assertEquals("not a run of the whole project", List.of(), baseline.removeMissing(module));
        assertEquals(3, baseline.getAcceptances().size());
    }

    // MTR-185: a run of the whole project that measured A.m() only, as the IDE leaves it, begun now
    private static MetricsRun wholeRun() {
        final MetricsRun run = new MetricsRun();
        run.setScopeKey("project");
        run.setCalculatedMetrics(List.of(CC));
        run.setSourceFiles(1);
        run.setUnmeasuredLanguage(false);
        run.setStartedAt(System.nanoTime());
        run.getResults(CC.getLevel()).postValue(CC, "A.m()", 25);
        return run;
    }

    // MTR-185: an acceptance added or changed after the run began, here or in the file on disk, may be of an element
    // created since, so it is never missing for that run; those changed before it began are. A run that does not know
    // when it began removes only acceptances of the first reading of the file, which a light project, read long before
    // the test, no longer has
    public void testAnAcceptanceAddedAfterTheRunBeganIsNeverMissing() throws Exception {
        baseline.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <accepted element="Read.m()" metric="method.cc" value="30" />
                </state>"""));
        final Acceptance before = new Acceptance(CC, "Before.m()", 30, null);
        baseline.accept(List.of(before));
        final MetricsRun run = wholeRun();
        final Acceptance created = new Acceptance(CC, "New.m()", 22, null);
        baseline.accept(List.of(created));
        // accepted again, at another value, after the run began
        final Acceptance changed = new Acceptance(CC, "Before.m()", 35, null);

        assertEquals(List.of(before, new Acceptance(CC, "Read.m()", 30, null)), baseline.missingIn(run));

        baseline.accept(List.of(changed));
        // a pull brings an acceptance of another element after the run began
        baseline.loadState(JDOMUtil.load("""
                <state formatVersion="1">
                  <accepted element="Before.m()" metric="method.cc" value="35" />
                  <accepted element="New.m()" metric="method.cc" value="22" />
                  <accepted element="Pulled.m()" metric="method.cc" value="9" />
                  <accepted element="Read.m()" metric="method.cc" value="30" />
                </state>"""));
        assertEquals(List.of(new Acceptance(CC, "Read.m()", 30, null)), baseline.missingIn(run));

        final MetricsRun notKnown = wholeRun();
        notKnown.setStartedAt(null);
        assertEquals(List.of(), baseline.missingIn(notKnown));
    }
}
