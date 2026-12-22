package stau.metro.editor;

import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.Source;

import java.nio.file.Files;
import java.nio.file.Path;

/// MTR-196: in a project just opened, a pass over an editor does not wait for the file of the accepted hot spots
/// inside its read action, and has them once they are read; Inspect Code, which has no second pass, waits.
public class BaselineFirstReadingTest extends HeavyPlatformTestCase {

    private static final Limit CROSSED = new Limit(Side.ABOVE, ThresholdLevel.WARNING, 10,
            Source.PROFILE);

    private Disposable lifetime;
    private Project opened;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final Path directory = FileUtil.createTempDirectory("stau-metro-editor-baseline", null, true).toPath();
        final Path file = directory.resolve(Project.DIRECTORY_STORE_FOLDER).resolve(ProjectBaseline.FILE_NAME);
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                <?xml version="1.0" encoding="UTF-8"?>
                <project version="4">
                  <component name="StauMetroBaseline" formatVersion="1">
                    <accepted element="p.A.parse(String)" metric="method.cc" value="23" />
                  </component>
                </project>
                """);
        lifetime = Disposer.newDisposable();
        opened = PlatformTestUtil.loadAndOpenProject(directory, lifetime);
        assertFalse(ProjectBaseline.isRead(opened));
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            Disposer.dispose(lifetime);
            opened = null;
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    // Whether the value accepted in the file is so for a pass that may wait or not
    private boolean isAccepted(boolean mayWait) {
        return ReadAction.computeBlocking(() -> {
            final PsiFile file = PsiFileFactory.getInstance(opened).createFileFromText("A.java",
                    JavaLanguage.INSTANCE, "package p; class A { void parse(String text) { } }");
            final PsiMethod method = ((PsiJavaFile) file).getClasses()[0].getMethods()[0];
            return EditorAcceptances.of(file, mayWait).covers(MethodMetrics.CYCLOMATIC_COMPLEXITY, method, 23, CROSSED);
        });
    }

    public void testAPassOverAnEditorDoesNotWaitForTheFile() {
        assertFalse(isAccepted(false));
        PlatformTestUtil.waitWithEventsDispatching("the acceptances are not read", () -> ProjectBaseline.isRead(opened),
                30);
        assertTrue(isAccepted(false));
    }

    public void testInspectCodeWaitsForTheFile() {
        assertTrue(isAccepted(true));
    }
}
