package stau.metro.baseline;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.run.PluginVersion;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/// The acceptances end up in `.idea/stau-metro-baseline.xml` of a real, directory-based project, which the platform
/// deletes when there are none.
public class ProjectBaselineFileTest extends HeavyPlatformTestCase {

    @Override
    protected boolean isCreateDirectoryBasedProject() {
        return true;
    }

    private Path baselineFile() {
        final String projectFile = getProject().getProjectFilePath();
        assertNotNull(projectFile);
        final Path ideaDirectory = Path.of(projectFile).getParent();
        assertEquals(".idea", ideaDirectory.getFileName().toString());
        return ideaDirectory.resolve(ProjectBaseline.FILE_NAME);
    }

    public void testTheAcceptancesAreSavedInTheIdeaDirectory() throws Exception {
        final ProjectBaseline baseline = ProjectBaseline.getInstance(getProject());
        baseline.accept(List.of(
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.A.parse(String)", 23, "Generated grammar"),
                new Acceptance(MethodMetrics.NESTING_DEPTH, "p.A.parse(String)", 4, null)));

        PlatformTestUtil.saveProject(getProject(), true);

        final Path file = baselineFile();
        assertTrue(file.toString(), Files.exists(file));
        final String text = Files.readString(file);
        assertTrue(text, text.contains("<component name=\"StauMetroBaseline\" formatVersion=\"1\" pluginVersion=\""
                + PluginVersion.get() + "\">"));
        assertTrue(text, text.contains("<accepted element=\"p.A.parse(String)\" metric=\"method.cc\" value=\"23\" "
                + "reason=\"Generated grammar\" />"));
        assertTrue(text, text.indexOf("metric=\"method.cc\"") < text.indexOf("metric=\"method.nbd\""));

        baseline.remove(baseline.getAcceptances().all().stream().map(Acceptance::key).toList());
        PlatformTestUtil.saveProject(getProject(), true);

        assertFalse(Files.exists(file));
    }

    // A project opened with acceptances in its file: the first to ask for the service has the platform create it and
    // read the file, and nobody is told meanwhile. A view told then asked for the service again inside its creation,
    // and the IDE froze at the end of the first metrics run of such a project.
    public void testTheFileIsReadWithoutTellingWhenTheServiceIsCreated() throws Exception {
        final Path directory = FileUtil.createTempDirectory("stau-metro-baseline", null, true).toPath();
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
        final Disposable lifetime = Disposer.newDisposable();
        try {
            final Project opened = PlatformTestUtil.loadAndOpenProject(directory, lifetime);
            assertNull(opened.getServiceIfCreated(ProjectBaseline.class));
            // it only counts: one that asked for the service here would hang the test instead of failing it
            final AtomicInteger told = new AtomicInteger();
            opened.getMessageBus().connect(lifetime).subscribe(BaselineListener.TOPIC, told::incrementAndGet);

            final Acceptances read = ProjectBaseline.acceptancesOf(opened);

            assertEquals(List.of(new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.A.parse(String)", 23, null)),
                    read.all());
            assertEquals(0, told.get());
        } finally {
            Disposer.dispose(lifetime);
        }
    }
}
