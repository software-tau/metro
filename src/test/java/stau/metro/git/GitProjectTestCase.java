package stau.metro.git;

import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.VcsDirectoryMapping;
import com.intellij.openapi.vcs.changes.ChangeListManagerImpl;
import com.intellij.openapi.vcs.changes.VcsDirtyScopeManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.JavaCodeInsightFixtureTestCase;
import git4idea.repo.GitRepository;
import git4idea.repo.GitRepositoryManager;
import org.jetbrains.annotations.NotNull;
import stau.metro.changes.ChangesFixture;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.Profiles;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/// A project on disk whose sources are the working tree of a Git repository, made with the `git` command and judged with
/// the Quick health check.
public abstract class GitProjectTestCase extends JavaCodeInsightFixtureTestCase {

    private MetricsProfile previous;
    private File dir;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        previous = repository.getSelectedProfile();
        repository.setSelectedProfile(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK));
        dir = new File(myFixture.getTempDirPath());
        git("init", "-q", "-b", "main");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MetricsProfileRepository.getInstance().setSelectedProfile(previous);
            ProjectLevelVcsManager.getInstance(getProject()).setDirectoryMappings(List.of());
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    /// Puts the project under the control of Git, and waits until the IDE knows its changes.
    ///
    /// @param others the directories of the other repositories that the project has inside the first one
    protected void useGit(String... others) {
        final List<VcsDirectoryMapping> mappings = new ArrayList<>();
        mappings.add(new VcsDirectoryMapping(dir.getPath(), "Git"));
        for (final String other : others) {
            mappings.add(new VcsDirectoryMapping(new File(dir, other).getPath(), "Git"));
        }
        ProjectLevelVcsManager.getInstance(getProject()).setDirectoryMappings(mappings);
        waitUntil("The Git repositories were not registered", () -> GitRepositoryManager.getInstance(getProject())
                .getRepositories().size() == mappings.size());
        refresh();
    }

    /// Makes the IDE see what the `git` command, or this test, did to the files.
    protected void refresh() {
        final VirtualFile root = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(dir);
        assertNotNull(root);
        VfsUtil.markDirtyAndRefresh(false, true, true, root);
        ChangesFixture.inBackground(() -> {
            GitRepositoryManager.getInstance(getProject()).getRepositories().forEach(GitRepository::update);
            return null;
        });
        VcsDirtyScopeManager.getInstance(getProject()).markEverythingDirty();
        waitForChanges();
    }

    protected void waitForChanges() {
        ChangeListManagerImpl.getInstanceImpl(getProject()).waitUntilRefreshed();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
    }

    protected static void waitUntil(String failure, BooleanSupplier condition) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!condition.getAsBoolean()) {
            assertTrue(failure, System.nanoTime() < deadline);
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
    }

    protected @NotNull VirtualFile file(String path) {
        final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(new File(dir, path));
        assertNotNull(path, file);
        return file;
    }

    /// Changes the text in the editor, without saving it.
    protected void edit(VirtualFile file, String text) {
        WriteAction.run(() -> FileDocumentManager.getInstance().getDocument(file).setText(text));
        PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
    }

    /// Writes a file as another program does; [#refresh] makes the IDE see it, if it knew it.
    protected @NotNull VirtualFile write(String path, String text) {
        try {
            final Path file = dir.toPath().resolve(path);
            Files.createDirectories(file.getParent());
            Files.writeString(file, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return file(path);
    }

    protected void delete(String path) {
        assertTrue(path, FileUtil.delete(new File(dir, path)));
    }

    protected void commitAll(String message) throws Exception {
        git("add", ".");
        git("commit", "-q", "-m", message);
    }

    protected String git(String... arguments) throws Exception {
        final String output = gitOrFail(0, arguments);
        assertNotNull(output);
        return output;
    }

    protected String gitOrFail(int exit, String... arguments) throws Exception {
        final List<String> command = new ArrayList<>(List.of("git", "-c", "user.name=Test", "-c",
                "user.email=test@example.com", "-c", "commit.gpgsign=false", "-c", "core.autocrlf=false"));
        command.addAll(List.of(arguments));
        final ProcessBuilder builder = new ProcessBuilder(command).directory(dir).redirectErrorStream(true);
        final Map<String, String> environment = builder.environment();
        environment.put("GIT_CONFIG_NOSYSTEM", "1");
        environment.put("GIT_CONFIG_GLOBAL", "/dev/null");
        final Process process = builder.start();
        final String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue("git " + command + " timed out", process.waitFor(60, TimeUnit.SECONDS));
        assertEquals("git " + command + ": " + output, exit, process.exitValue());
        return output;
    }
}
