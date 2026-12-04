package stau.metro.baseline;

import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.metrics.methods.MethodMetrics;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
        assertTrue(text, text.contains("<component name=\"StauMetroBaseline\" formatVersion=\"1\">"));
        assertTrue(text, text.contains("<accepted element=\"p.A.parse(String)\" metric=\"method.cc\" value=\"23\" "
                + "reason=\"Generated grammar\" />"));
        assertTrue(text, text.indexOf("metric=\"method.cc\"") < text.indexOf("metric=\"method.nbd\""));

        baseline.remove(baseline.getAcceptances().all().stream().map(Acceptance::key).toList());
        PlatformTestUtil.saveProject(getProject(), true);

        assertFalse(Files.exists(file));
    }
}
