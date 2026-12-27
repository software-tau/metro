package stau.metro.ui.results;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.settings.ProjectRunSettings;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/// What the results say of the files of the project that cannot be read, as with a merge conflict.
public class DamagedFilesNoticeTest extends HeavyPlatformTestCase {

    private static final String CONFLICT =
            "<project version=\"4\">\n<<<<<<< HEAD\n=======\n>>>>>>> other\n</project>\n";

    private Disposable opened;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        opened = Disposer.newDisposable();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            Disposer.dispose(opened);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private Project open(String... broken) throws Exception {
        final Path directory = FileUtil.createTempDirectory("stau-metro-damaged", null, true).toPath();
        final Path idea = Files.createDirectories(directory.resolve(Project.DIRECTORY_STORE_FOLDER));
        for (final String name : broken) {
            Files.writeString(idea.resolve(name), CONFLICT);
        }
        final Project project = PlatformTestUtil.loadAndOpenProject(directory, opened);
        ProjectRunSettings.getInstance(project);
        ProjectBaseline.getInstance(project);
        return project;
    }

    public void testEachFileHasItsLineWithALinkThatOpensIt() throws Exception {
        final Project project = open(ProjectRunSettings.FILE_NAME, ProjectBaseline.FILE_NAME);
        final DamagedFilesNotice notice = new DamagedFilesNotice();

        notice.refresh(project);

        assertTrue(notice.strips().stream().allMatch(NoticeStrip::isVisible));
        assertEquals(List.of(".idea/stau-metro-run.xml cannot be read, because it has a merge conflict that is not "
                        + "resolved. Resolve the conflict in the file. Until then, the code that the project excludes "
                        + "is measured, and the measurement options of the IDE apply.",
                ".idea/stau-metro-baseline.xml cannot be read, because it has a merge conflict that is not resolved. "
                        + "Resolve the conflict in the file. Until then, no value counts as accepted."),
                notice.texts());
        assertEquals(List.of("Open the File", "Open the File"),
                notice.strips().stream().map(strip -> strip.links().getFirst().getText()).toList());
        assertTrue(DamagedFilesNotice.isListDamaged(project));
    }

    public void testThereIsNoneWhenTheFilesCanBeRead() throws Exception {
        final Project project = open();
        final DamagedFilesNotice notice = new DamagedFilesNotice();

        notice.refresh(project);

        assertFalse(notice.strips().stream().anyMatch(NoticeStrip::isVisible));
        assertEquals(List.of(), notice.texts());
        assertFalse(DamagedFilesNotice.isListDamaged(project));
    }
}
