package stau.metro.baseline;

import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jdom.Element;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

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
                        <state formatVersion="1">
                          <accepted element="A.m()" metric="method.cc" value="25" />
                        </state>""",
                JDOMUtil.write(baseline.getState()));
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

    public void testCreateFromARun() {
        final MetricsRun run = new MetricsRun();
        run.getResults(CC.getLevel()).postValue(CC, "A.bad()", 25);
        run.getResults(CC.getLevel()).postValue(CC, "A.ok()", 1);

        final int accepted = baseline.createFrom(run, new MetricsProfile("p", List.of(new MetricInstance(CC))));

        assertEquals(1, accepted);
        assertEquals(List.of(new Acceptance(CC, "A.bad()", 25, null)), baseline.getAcceptances().all());
        assertEquals(1, told.get());
    }
}
