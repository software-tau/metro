package stau.metro.ci;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.io.NioFiles;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.profile.ProjectProfiles;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.sharing.SharedFilesCheck.Ignored;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Future;

import static stau.metro.ci.CiProvider.GITHUB;
import static stau.metro.ci.CiProvider.GITLAB;
import static stau.metro.testutil.GitCommands.git;
import static stau.metro.testutil.GitCommands.write;

/// What the dialog knows of a project, in real repositories.
public class CiProjectTest extends HeavyPlatformTestCase {

    private Path dir;

    @Override
    protected boolean isCreateDirectoryBasedProject() {
        return true;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        dir = Path.of(Objects.requireNonNull(getProject().getProjectFilePath())).getParent().getParent();
        Files.createDirectories(dir);
    }

    // Out of the EDT, which Git needs free for a moment the first time
    private @NotNull CiProject read() throws Exception {
        final Future<CiProject> facts = ApplicationManager.getApplication()
                .executeOnPooledThread(() -> CiProject.read(getProject()));
        PlatformTestUtil.waitWithEventsDispatching("Not read", facts::isDone, 60);
        return Objects.requireNonNull(facts.get());
    }

    public void testAProjectWithoutARepository() throws Exception {
        final CiProject facts = read();

        assertEquals(dir, facts.root());
        assertEquals("", facts.directory());
        assertNull(facts.provider());
        assertNull(facts.buildTool());
        assertEquals(Map.of(), facts.files());
        assertEquals(List.of(), facts.ignored());
    }

    public void testTheFilesOfTheServicesAreReadFromTheRootOfTheRepository() throws Exception {
        final Path repository = dir.getParent();
        git(repository, "init", "-q", "-b", "main");
        try {
            write(repository, ".gitlab-ci.yml", "a:\r\n  script: b\r\n");
            write(repository, ".gitlab/one.yml", "one");
            write(repository, ".gitlab/readme.md", "no");
            write(repository, ".github/workflows/two.yaml", "two");
            write(dir, ".github/workflows/not-read.yml", "three");

            final CiProject facts = read();

            assertEquals(repository, facts.root());
            assertEquals(dir.getFileName().toString(), facts.directory());
            assertEquals(Map.of(".gitlab-ci.yml", "a:\n  script: b\n", ".gitlab/one.yml", "one",
                    ".github/workflows/two.yaml", "two"), facts.files());
            assertEquals(GITLAB, facts.provider());
        } finally {
            for (final String made : List.of(".git", ".gitlab-ci.yml", ".gitlab", ".github")) {
                NioFiles.deleteRecursively(repository.resolve(made));
            }
        }
    }

    public void testTheFilesOfTheIdeaDirectoryThatGitIgnores() throws Exception {
        git(dir, "init", "-q", "-b", "main");
        write(dir, ".gitignore", ".idea/*\n!.idea/stau-metro-profiles.xml\n");

        assertEquals(List.of(ProjectBaseline.FILE_NAME, ProjectRunSettings.FILE_NAME),
                read().ignored().stream().map(Ignored::fileName).toList());
        assertFalse(read().ignored().contains(ProjectProfiles.FILE_NAME));
    }

    // With both, the import has to know which one
    public void testTheBuildOnlyMattersWhenThereAreTwo() throws Exception {
        write(dir, "build.gradle.kts", "");
        assertNull(read().buildTool());
        write(dir, "pom.xml", "");
        assertEquals("Maven", read().buildTool());
        write(dir, ".idea/gradle.xml", "<project/>");
        assertEquals("Gradle", read().buildTool());
    }

    public void testTheServiceComesFromTheHostOfTheRemotes() {
        assertEquals(GITHUB, of("git@github.com:gitlab/tools.git"));
        assertEquals(GITLAB, of("https://user:pass@gitlab.example.com:8443/github/tools.git"));
        assertEquals(GITLAB, of("ssh://git@GitLab.example.com:22/a/b.git"));
        assertEquals(GITHUB, of("https://git.example.com/github/tools.git", "https://github.example.com/a.git"));
        assertNull(of("https://git.example.com/github/tools.git", "/srv/gitlab/tools.git", ""));
    }

    private CiProvider of(String... remotes) {
        return CiProject.providerOf(List.of(remotes), dir, Map.of());
    }

    public void testWithoutAKnownHostItComesFromTheFiles() throws Exception {
        assertNull(CiProject.providerOf(List.of(), dir, Map.of()));
        Files.createDirectories(dir.resolve(".gitlab"));
        assertEquals(GITLAB, CiProject.providerOf(List.of(), dir, Map.of()));
        Files.createDirectories(dir.resolve(".github"));
        assertEquals(GITHUB, CiProject.providerOf(List.of(), dir, Map.of()));
        assertEquals(GITLAB, CiProject.providerOf(List.of("git@git.example.com:a/b.git"), dir,
                Map.of(".gitlab-ci.yml", "")));
        assertEquals(GITHUB, CiProject.providerOf(List.of("git@github.com:a/b.git"), dir,
                Map.of(".gitlab-ci.yml", "")));
    }

    public void testTheHostOfEachFormOfAddress() {
        assertEquals("github.com", CiProject.hostOf("git@github.com:a/b.git"));
        assertEquals("github.com", CiProject.hostOf("https://github.com/a/b"));
        assertEquals("gitlab.example.com", CiProject.hostOf("https://user:p@ss@gitlab.example.com:8443/a/b"));
        assertEquals("host", CiProject.hostOf("ssh://git@host:22/a/b@c.git"));
        assertEquals("", CiProject.hostOf("/srv/gitlab/b.git"));
        assertEquals("", CiProject.hostOf("file:///srv/gitlab/b.git"));
        assertEquals("", CiProject.hostOf(""));
    }
}
