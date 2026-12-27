package stau.metro.ui.file;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PlatformTestUtil;
import org.jdom.Element;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.editor.FileMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;

/// Files with values to show: the selected profile is the Quick health check, and the project accepts nothing.
abstract class FileFixture extends MetricTestCase {

    /// A class with a method within its thresholds, one beyond that of a warning and one beyond that of an error.
    static final String SHOP = "package p;\n\npublic class Shop {\n" + branches("fine", 1) + branches("branchy", 11)
            + branches("tangled", 21) + "}\n";

    private MetricsProfile previous;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        previous = repository.getSelectedProfile();
        repository.setSelectedProfile(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK));
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MetricsProfileRepository.getInstance().setSelectedProfile(previous);
            // the light project is shared by the tests
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    static String branches(String name, int ifs) {
        final StringBuilder method = new StringBuilder("    int ").append(name).append("(int a) {\n");
        for (int i = 0; i < ifs; i++) {
            method.append("        if (a == ").append(i).append(") a++;\n");
        }
        return method.append("        return a;\n    }\n").toString();
    }

    /// The state of the file, read as [LiveFile] does: in the background.
    static FileState stateOf(PsiFile file, boolean everyMetric) {
        final Future<FileState> read = ApplicationManager.getApplication().executeOnPooledThread(
                () -> ReadAction.nonBlocking(() -> FileState.measured(file.getVirtualFile(),
                        FileMetrics.of(file, everyMetric), true)).executeSynchronously());
        PlatformTestUtil.waitWithEventsDispatching("the values of the file", read::isDone, 30);
        try {
            return read.get();
        } catch (InterruptedException | ExecutionException e) {
            throw new AssertionError(e);
        }
    }
}
