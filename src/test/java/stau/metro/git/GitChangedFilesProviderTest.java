package stau.metro.git;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vcs.ProjectLevelVcsManager;
import com.intellij.openapi.vcs.VcsDirectoryMapping;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.i18n.StauLocale;
import stau.metro.scope.ChangedFilesException;
import stau.metro.scope.ChangedFilesProvider;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/// The list of the files changed with respect to a reference, over repositories created with the `git` command.
public class GitChangedFilesProviderTest extends BasePlatformTestCase {

    private final GitChangedFilesProvider provider = new GitChangedFilesProvider();
    private File dir;
    private VirtualFile root;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        dir = FileUtil.createTempDirectory("stau-metro-changed", null, true);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ProjectLevelVcsManager.getInstance(getProject()).setDirectoryMappings(List.of());
            // the project is shared by the tests and Git drops the repository in the background: the next test must
            // not find the one of this test still registered
            waitUntil(() -> !provider.isAvailable(getProject()), "The Git repository was not unregistered");
            FileUtil.delete(dir);
        } finally {
            super.tearDown();
        }
    }

    // main has A, B, C; feature forks from it and changes B (committed), adds D (committed), deletes C (committed),
    // changes A (not staged), adds G (staged), adds E and two files with unusual names (not tracked), adds an ignored
    // file; main then gets H, which feature does not have
    private void repositoryWithAFeatureBranch() throws Exception {
        git("init", "-q", "-b", "main");
        write(".gitignore", "ignored/\n");
        write("src/A.java", "class A {}\n");
        write("src/B.java", "class B {}\n");
        write("src/C.java", "class C {}\n");
        git("add", ".");
        git("commit", "-q", "-m", "first");
        git("checkout", "-q", "-b", "feature");
        write("src/B.java", "class B { int b; }\n");
        write("src/D.java", "class D {}\n");
        git("rm", "-q", "src/C.java");
        git("add", ".");
        git("commit", "-q", "-m", "work on the branch");
        git("checkout", "-q", "main");
        write("src/H.java", "class H {}\n");
        git("add", ".");
        git("commit", "-q", "-m", "work on main");
        git("checkout", "-q", "feature");
        write("src/A.java", "class A { int a; }\n");
        write("src/G.java", "class G {}\n");
        git("add", "src/G.java");
        write("src/E.java", "class E {}\n");
        write("src/my file.java", "class MyFile {}\n");
        write("src/señal.java", "class Senal {}\n");
        write("ignored/F.java", "class F {}\n");
        root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(dir.toPath());
        assertNotNull(root);
    }

    public void testListsWhatChangedOnTheBranchAndWhatIsNotCommitted() throws Exception {
        repositoryWithAFeatureBranch();

        assertEquals(List.of("src/A.java", "src/B.java", "src/D.java", "src/E.java", "src/G.java",
                        "src/my file.java", "src/señal.java"),
                changedSince("main"));
    }

    public void testWhatChangedOnTheReferenceAfterTheForkIsNotListed() throws Exception {
        repositoryWithAFeatureBranch();

        assertFalse(changedSince("main").contains("src/H.java"));
    }

    public void testDeletedAndIgnoredFilesAreNotListed() throws Exception {
        repositoryWithAFeatureBranch();

        final List<String> changed = changedSince("main");

        assertFalse(changed.toString(), changed.contains("src/C.java"));
        assertFalse(changed.toString(), changed.contains("ignored/F.java"));
    }

    public void testAnyRevisionIsAReference() throws Exception {
        repositoryWithAFeatureBranch();
        // main has the commit of the fork and one more: main~1 is the fork, and so is feature~1
        final String fork = git("rev-parse", "main~1").trim();

        assertEquals(changedSince("main"), changedSince(fork));
        assertEquals(changedSince("main"), changedSince("feature~1"));
    }

    public void testReferenceAheadOfTheBranchListsOnlyUncommittedFiles() throws Exception {
        repositoryWithAFeatureBranch();

        // the tip of feature: everything committed there is not new
        assertEquals(List.of("src/A.java", "src/E.java", "src/G.java", "src/my file.java", "src/señal.java"),
                changedSince("feature"));
    }

    public void testAReferenceThatDoesNotExistIsReportedToTheUser() throws Exception {
        repositoryWithAFeatureBranch();

        assertEquals("'no-such-branch' is not a branch, tag or commit of the repository. Check the name."
                        + " A branch that you do not have locally is written with its remote, such as origin/main.",
                expectFailure(Locale.ENGLISH, "no-such-branch").getMessage());
    }

    public void testTheFailureIsReportedInThePluginLanguage() throws Exception {
        repositoryWithAFeatureBranch();

        assertEquals("\u00abno-such-branch\u00bb no es una rama, una etiqueta ni un commit del repositorio."
                        + " Revisa el nombre. Una rama que no tienes en local se escribe con su remoto, como"
                        + " origin/main.",
                expectFailure(StauLocale.SPANISH, "no-such-branch").getMessage());
    }

    public void testAReferenceThatLooksLikeAnOptionIsRefused() throws Exception {
        repositoryWithAFeatureBranch();
        final String option = "--output=" + new File(dir, "leak.txt");

        final ChangedFilesException failure = expectFailure(Locale.ENGLISH, option);

        assertEquals("'" + option + "' is not a valid branch, tag or commit", failure.getMessage());
        assertFalse(new File(dir, "leak.txt").exists());
    }

    // main has A; gh-pages starts its own history, as a branch of published pages does; the current branch is main
    private void repositoryWithAnUnrelatedBranch() throws Exception {
        git("init", "-q", "-b", "main");
        write("src/A.java", "class A {}\n");
        git("add", ".");
        git("commit", "-q", "-m", "first");
        git("checkout", "-q", "--orphan", "gh-pages");
        git("rm", "-q", "-rf", ".");
        write("index.html", "<html></html>\n");
        git("add", ".");
        git("commit", "-q", "-m", "pages");
        git("checkout", "-q", "main");
        write("src/B.java", "class B {}\n");
        root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(dir.toPath());
        assertNotNull(root);
    }

    // The clone has the tip of every branch and nothing before it: main (two commits in the origin) and feature (one
    // commit after the first of main) have no commit in common that the clone knows. feature is checked out.
    private void shallowCloneOfARepositoryWithTwoBranches() throws Exception {
        shallowCloneOfARepositoryWithTwoBranches(true);
    }

    // As above; with allBranches false, the clone has feature only, as a CI service checks out a single ref
    private void shallowCloneOfARepositoryWithTwoBranches(boolean allBranches) throws Exception {
        final File origin = FileUtil.createTempDirectory("stau-metro-origin", null, true);
        try {
            run(origin, "init", "-q", "-b", "main");
            Files.writeString(origin.toPath().resolve("A.java"), "class A {}\n", StandardCharsets.UTF_8);
            run(origin, "add", ".");
            run(origin, "commit", "-q", "-m", "first");
            run(origin, "checkout", "-q", "-b", "feature");
            Files.writeString(origin.toPath().resolve("F.java"), "class F {}\n", StandardCharsets.UTF_8);
            run(origin, "add", ".");
            run(origin, "commit", "-q", "-m", "work on the branch");
            run(origin, "checkout", "-q", "main");
            Files.writeString(origin.toPath().resolve("M.java"), "class M {}\n", StandardCharsets.UTF_8);
            run(origin, "add", ".");
            run(origin, "commit", "-q", "-m", "second");
            // file://: a clone of a plain path ignores --depth
            if (allBranches) {
                git("clone", "-q", "--depth", "1", "--no-single-branch", "file://" + origin.getAbsolutePath(), ".");
            } else {
                git("clone", "-q", "--depth", "1", "--single-branch", "-b", "feature",
                        "file://" + origin.getAbsolutePath(), ".");
            }
        } finally {
            FileUtil.delete(origin);
        }
        git("checkout", "-q", "feature");
        assertEquals("true", git("rev-parse", "--is-shallow-repository").trim());
        root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(dir.toPath());
        assertNotNull(root);
    }

    public void testABranchThatSharesNoHistoryIsReportedToTheUser() throws Exception {
        repositoryWithAnUnrelatedBranch();

        final ChangedFilesException failure = expectFailure(Locale.ENGLISH, "gh-pages");

        assertEquals("'gh-pages' has no history in common with the current commit in " + root.getPath()
                + ", so the files changed since it cannot be listed. Choose another branch, tag or commit.",
                failure.getMessage());
        assertEquals(ChangedFilesException.Reason.NO_COMMON_HISTORY, failure.getReason());
    }

    public void testABranchThatSharesNoHistoryIsReportedInThePluginLanguage() throws Exception {
        repositoryWithAnUnrelatedBranch();

        final ChangedFilesException failure = expectFailure(StauLocale.SPANISH, "gh-pages");

        assertEquals("\u00abgh-pages\u00bb no tiene historia en com\u00fan con el commit actual en " + root.getPath()
                + ", as\u00ed que no se pueden listar los ficheros cambiados desde \u00e9l."
                + " Elige otra rama, otra etiqueta u otro commit.", failure.getMessage());
    }

    public void testAShallowCloneWithoutTheForkPointAsksForTheFullHistory() throws Exception {
        shallowCloneOfARepositoryWithTwoBranches();

        final ChangedFilesException failure = expectFailure(Locale.ENGLISH, "main");

        assertEquals("'main' has no commit in common with the current commit in " + root.getPath()
                + ", because this repository is a shallow clone and does not have enough history."
                + " Run 'git fetch --unshallow' and try again.", failure.getMessage());
        assertEquals(ChangedFilesException.Reason.SHALLOW_CLONE, failure.getReason());
    }

    public void testAShallowCloneWithoutTheForkPointIsReportedInThePluginLanguage() throws Exception {
        shallowCloneOfARepositoryWithTwoBranches();

        final ChangedFilesException failure = expectFailure(StauLocale.SPANISH, "main");

        assertEquals("\u00abmain\u00bb no tiene ning\u00fan commit en com\u00fan con el commit actual en "
                + root.getPath() + ", porque este repositorio es un clon superficial y no tiene historia suficiente."
                + " Ejecuta \u00abgit fetch --unshallow\u00bb y vuelve a intentarlo.", failure.getMessage());
    }

    // MTR-162: the default checkout of a CI service has one branch, so the one to compare with is not there at all
    public void testABranchMissingFromAShallowCloneAsksToFetchIt() throws Exception {
        shallowCloneOfARepositoryWithTwoBranches(false);

        final ChangedFilesException failure = expectFailure(Locale.ENGLISH, "origin/main");

        assertEquals("'origin/main' is not a branch, tag or commit of the repository in " + root.getPath()
                + ", which is a shallow clone and may not have it. Fetch it, for example with"
                + " 'git fetch origin <branch>', or the whole history with 'git fetch --unshallow', and try again.",
                failure.getMessage());
        assertEquals(ChangedFilesException.Reason.SHALLOW_CLONE, failure.getReason());
    }

    public void testABranchMissingFromAShallowCloneIsReportedInThePluginLanguage() throws Exception {
        shallowCloneOfARepositoryWithTwoBranches(false);

        final ChangedFilesException failure = expectFailure(StauLocale.SPANISH, "origin/main");

        assertTrue(failure.getMessage(), failure.getMessage().startsWith(
                "\u00aborigin/main\u00bb no es una rama, una etiqueta ni un commit del repositorio en " + root.getPath()
                        + ", que es un clon superficial"));
    }

    public void testAShallowCloneStillListsTheChangesSinceAReferenceItHasTheForkPointOf() throws Exception {
        shallowCloneOfARepositoryWithTwoBranches();
        write("E.java", "class E {}\n");

        // HEAD itself is the fork point
        assertEquals(List.of("E.java"), changedSince("HEAD"));
    }

    public void testTheReasonOfAFailureThatIsNotAMissingBaseIsNotOneOfThem() throws Exception {
        repositoryWithAFeatureBranch();

        assertEquals(ChangedFilesException.Reason.OTHER, expectFailure(Locale.ENGLISH, "no-such-branch").getReason());
    }

    public void testARepositoryWithoutCommitsListsItsFiles() throws Exception {
        git("init", "-q", "-b", "main");
        write("A.java", "class A {}\n");
        root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(dir.toPath());

        final var paths = inBackground(() -> GitChangedFiles.changedPaths(getProject(), root, null));

        assertEquals(List.of("A.java"), List.copyOf(paths));
    }

    public void testAReferenceKnownToOneRepositoryOnlyIsEnough() throws Exception {
        repositoryWithAFeatureBranch();
        final File other = FileUtil.createTempDirectory("stau-metro-other", null, true);
        try {
            final VirtualFile otherRoot = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(other.toPath());
            run(other, "init", "-q", "-b", "trunk");
            Files.writeString(other.toPath().resolve("O.java"), "class O {}\n", StandardCharsets.UTF_8);
            assertNotNull(otherRoot);

            final List<VirtualFile> files = inBackground(
                    () -> GitChangedFilesProvider.changedFiles(getProject(), List.of(root, otherRoot), "main"));

            final var relative = new TreeSet<String>();
            for (VirtualFile file : files) {
                relative.add(file.getName());
            }
            // the second repository has no main: only what it has not committed
            assertTrue(relative.toString(), relative.containsAll(List.of("B.java", "D.java", "O.java")));
        } finally {
            FileUtil.delete(other);
        }
    }

    // The optional descriptor of the Git plugin registers the provider, in both platform lines
    public void testTheGitPluginRegistersTheProvider() {
        assertTrue(ChangedFilesProvider.EP_NAME.getExtensionList().stream()
                .anyMatch(registered -> registered instanceof GitChangedFilesProvider));
    }

    public void testAProjectWithoutGitOffersNothing() {
        assertFalse(provider.isAvailable(getProject()));
        assertEquals(List.of(), provider.suggestedReferences(getProject()));
    }

    public void testAProjectWithAGitRepositoryOffersItsBranchesWithTheMainOneFirst() throws Exception {
        repositoryWithAFeatureBranch();
        git("add", ".");
        git("commit", "-q", "-m", "everything");
        git("branch", "zeta");
        ProjectLevelVcsManager.getInstance(getProject()).setDirectoryMappings(
                List.of(new VcsDirectoryMapping(root.getPath(), "Git")));
        waitForRepositories();

        assertTrue(provider.isAvailable(getProject()));
        assertEquals(List.of("main", "feature", "zeta"), provider.suggestedReferences(getProject()));
    }

    public void testTheProviderListsTheFilesOfTheRepositoriesOfTheProject() throws Exception {
        repositoryWithAFeatureBranch();
        ProjectLevelVcsManager.getInstance(getProject()).setDirectoryMappings(
                List.of(new VcsDirectoryMapping(root.getPath(), "Git")));
        waitForRepositories();

        final List<VirtualFile> files = inBackground(() -> provider.changedFiles(getProject(), "main"));

        final var names = new TreeSet<String>();
        files.forEach(file -> names.add(file.getName()));
        assertEquals(new TreeSet<>(List.of("A.java", "B.java", "D.java", "E.java", "G.java", "my file.java",
                "señal.java")), names);
    }

    // MTR-162: the command line counts the repository of the project directory, which the IDE may not have registered;
    // a directory below the root of the working tree is in it too
    public void testTheRepositoryOfADirectoryCountsWithoutBeingRegistered() throws Exception {
        repositoryWithAFeatureBranch();
        final VirtualFile src = root.findChild("src");
        assertNotNull(src);

        assertFalse(provider.isAvailable(getProject()));
        assertTrue(inBackground(() -> provider.isAvailable(getProject(), src)));
        final List<VirtualFile> files = inBackground(() -> provider.changedFiles(getProject(), "main", src));

        final var names = new TreeSet<String>();
        files.forEach(file -> names.add(file.getName()));
        assertEquals(new TreeSet<>(List.of("A.java", "B.java", "D.java", "E.java", "G.java", "my file.java",
                "señal.java")), names);
    }

    // The content roots that a build tool gives have no symbolic link; the repository may, as the project was opened
    // by one
    public void testTheFilesOfARepositoryThroughALinkAreThoseOfTheContentOfTheProject() throws Exception {
        repositoryWithAFeatureBranch();
        final Path link = Files.createSymbolicLink(dir.toPath().resolveSibling(dir.getName() + "-link"), dir.toPath());
        try {
            final VirtualFile linked = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(link);
            assertNotNull(linked);
            final Callable<List<VirtualFile>> changed =
                    () -> GitChangedFilesProvider.changedFiles(getProject(), List.of(linked), "main");
            // neither path is in the project: as Git has them
            assertTrue(inBackground(changed).stream().allMatch(file -> VfsUtilCore.isAncestor(linked, file, true)));

            PsiTestUtil.addContentRoot(getModule(), root);
            try {
                final List<VirtualFile> files = inBackground(changed);
                assertEquals(7, files.size());
                assertTrue(files.toString(), files.stream().allMatch(file -> VfsUtilCore.isAncestor(root, file, true)));
            } finally {
                PsiTestUtil.removeContentEntry(getModule(), root);
            }
        } finally {
            Files.delete(link);
        }
    }

    public void testADirectoryOutsideAnyRepositoryOffersNothing() throws Exception {
        root = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(dir.toPath());
        assertNotNull(root);

        assertFalse(inBackground(() -> provider.isAvailable(getProject(), root)));
    }

    private void waitForRepositories() throws Exception {
        waitUntil(() -> provider.isAvailable(getProject()), "The Git repository was not registered");
    }

    private static void waitUntil(BooleanSupplier condition, String failure) throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            com.intellij.testFramework.PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            Thread.sleep(50);
        }
        assertTrue(failure, condition.getAsBoolean());
    }

    private List<String> changedSince(String reference) throws Exception {
        final List<VirtualFile> files = inBackground(
                () -> GitChangedFilesProvider.changedFiles(getProject(), List.of(root), reference));
        final var paths = new TreeSet<String>();
        for (VirtualFile file : files) {
            paths.add(VfsUtilCore.getRelativePath(file, root));
        }
        return List.copyOf(paths);
    }

    private ChangedFilesException expectFailure(Locale locale, String reference) {
        return StauLocale.withOverride(locale, () -> {
            try {
                changedSince(reference);
            } catch (ChangedFilesException expected) {
                return expected;
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            throw new AssertionError("Expected a failure for " + reference);
        });
    }

    // Git runs in a pooled thread, as the run of the metrics does: not in the EDT of the test. A failure comes back
    // as the result: a pooled thread that fails has the platform log the error, which fails the test in its own way
    private static <T> T inBackground(Callable<T> job) throws Exception {
        final Callable<Object[]> outcome = () -> {
            try {
                return new Object[]{job.call(), null};
            } catch (Throwable failure) {
                return new Object[]{null, failure};
            }
        };
        final Object[] result = ApplicationManager.getApplication().executeOnPooledThread(outcome)
                .get(60, TimeUnit.SECONDS);
        if (result[1] instanceof Exception failure) {
            throw failure;
        }
        if (result[1] instanceof Error failure) {
            throw failure;
        }
        @SuppressWarnings("unchecked") final T value = (T) result[0];
        return value;
    }

    private void write(String relativePath, String text) throws IOException {
        final Path file = dir.toPath().resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private String git(String... arguments) throws Exception {
        return run(dir, arguments);
    }

    private static String run(File directory, String... arguments) throws Exception {
        final var command = new java.util.ArrayList<String>(List.of("git", "-c", "user.name=Test", "-c",
                "user.email=test@example.com", "-c", "commit.gpgsign=false", "-c", "core.autocrlf=false"));
        command.addAll(List.of(arguments));
        final ProcessBuilder builder = new ProcessBuilder(command).directory(directory).redirectErrorStream(true);
        final Map<String, String> environment = builder.environment();
        environment.put("GIT_CONFIG_NOSYSTEM", "1");
        environment.put("GIT_CONFIG_GLOBAL", "/dev/null");
        final Process process = builder.start();
        final String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue("git " + List.of(arguments) + " timed out", process.waitFor(60, TimeUnit.SECONDS));
        assertEquals("git " + List.of(arguments) + ": " + output, 0, process.exitValue());
        return output;
    }
}
