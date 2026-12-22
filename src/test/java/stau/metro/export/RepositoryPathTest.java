package stau.metro.export;

import com.intellij.openapi.util.io.NioFiles;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.run.MetricsRun;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/// MTR-197: the path of a project in its repository, which the locator of the project gives.
/// [FileLinksTest] has the same cases in the links of the summary in Markdown.
public class RepositoryPathTest extends BasePlatformTestCase {

    private Path temp;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        temp = Files.createTempDirectory("stau-metro-repository").toRealPath();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            NioFiles.deleteRecursively(temp);
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    // What the locator of the project that is opened there gives
    private static String directoryOf(Path project) {
        final VirtualFile root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(project);
        assertNotNull(root);
        return new PsiSourceLocator(new MetricsRun(), root).directoryInRepository();
    }

    public void testAProjectThatIsTheRepository() throws IOException {
        Files.createDirectory(temp.resolve(".git"));

        assertEquals("", RepositoryPath.of(temp));
        assertEquals("", directoryOf(temp));
    }

    public void testAProjectInASubdirectoryOfTheRepository() throws IOException {
        Files.createDirectory(temp.resolve(".git"));
        final Path project = Files.createDirectories(temp.resolve("services").resolve("my shop"));

        assertEquals("services/my shop", RepositoryPath.of(project));
        assertEquals("services/my shop", directoryOf(project));
    }

    // In a linked worktree or a submodule .git is a file
    public void testAGitFileMarksTheRootToo() throws IOException {
        Files.writeString(temp.resolve(".git"), "gitdir: elsewhere\n");
        final Path project = Files.createDirectories(temp.resolve("app"));

        assertEquals("app", directoryOf(project));
    }

    // The path is that of the project itself, not of the link it was opened by
    public void testAProjectOpenedByALink() throws IOException {
        final Path repository = Files.createDirectory(temp.resolve("repository"));
        Files.createDirectory(repository.resolve(".git"));
        final Path project = Files.createDirectories(repository.resolve("app"));
        final Path link = temp.resolve("link");
        try {
            Files.createSymbolicLink(link, project);
        } catch (IOException | UnsupportedOperationException e) {
            return;   // Windows without the permission to create links
        }

        assertEquals("app", directoryOf(link));
    }

    public void testAProjectInNoRepository() throws IOException {
        final Path project = Files.createDirectories(temp.resolve("app"));

        assertNull(RepositoryPath.of(project));
        assertNull(RepositoryPath.of(temp.resolve("missing")));
        assertEquals("", directoryOf(project));
    }

    // A project whose directory is not on the disk (that of the light tests is in memory), or that has none
    public void testAProjectWithoutADirectoryOnTheDisk() {
        final VirtualFile notLocal = myFixture.addFileToProject("p/A.java", "package p; class A { }").getVirtualFile()
                .getParent();
        assertNull(notLocal.getFileSystem().getNioPath(notLocal));

        assertEquals("", new PsiSourceLocator(new MetricsRun(), notLocal).directoryInRepository());
        assertEquals("", new PsiSourceLocator(new MetricsRun(), null).directoryInRepository());
        assertEquals("", SourceLocator.NONE.directoryInRepository());
    }
}
