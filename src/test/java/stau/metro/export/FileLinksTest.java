package stau.metro.export;

import junit.framework.TestCase;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/// The address of a file in a repository: the path of the project in it, found from the Git directory above it.
public class FileLinksTest extends TestCase {

    private static final String BASE = "https://github.com/acme/shop/blob/0123abc";

    private Path temp;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        temp = Files.createTempDirectory("stau-metro-links").toRealPath();
    }

    @Override
    protected void tearDown() throws Exception {
        try (Stream<Path> files = Files.walk(temp)) {
            files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } finally {
            super.tearDown();
        }
    }

    private static SourceLocation at(String path) {
        return new SourceLocation(path, 3, 4);
    }

    public void testTheProjectIsTheRootOfTheRepository() throws IOException {
        Files.createDirectory(temp.resolve(".git"));

        assertEquals(BASE + "/src/A.java#L3", FileLinks.of(BASE, temp).url(at("src/A.java")));
    }

    public void testTheProjectIsInASubdirectoryOfTheRepository() throws IOException {
        Files.createDirectory(temp.resolve(".git"));
        final Path project = Files.createDirectories(temp.resolve("services").resolve("my shop"));

        assertEquals(BASE + "/services/my%20shop/src/A.java#L3", FileLinks.of(BASE, project).url(at("src/A.java")));
    }

    // In a linked worktree or a submodule .git is a file
    public void testAGitFileMarksTheRootToo() throws IOException {
        Files.writeString(temp.resolve(".git"), "gitdir: elsewhere\n");
        final Path project = Files.createDirectories(temp.resolve("app"));

        assertEquals(BASE + "/app/src/A.java#L3", FileLinks.of(BASE, project).url(at("src/A.java")));
    }

    // The nearest repository is the one the files are in
    public void testTheNearestRepositoryWins() throws IOException {
        Files.createDirectory(temp.resolve(".git"));
        final Path project = Files.createDirectories(temp.resolve("vendor").resolve("lib"));
        Files.createDirectory(project.resolve(".git"));

        assertEquals(BASE + "/src/A.java#L3", FileLinks.of(BASE, project).url(at("src/A.java")));
    }

    public void testNoRepositoryNoLinks() {
        assertNull(FileLinks.of(BASE, temp));
    }

    public void testNoBaseNoLinks() throws IOException {
        Files.createDirectory(temp.resolve(".git"));

        assertNull(FileLinks.of(null, temp));
    }
}
