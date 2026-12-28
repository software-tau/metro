package stau.metro.git;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.frequency.CommitCountProvider;
import stau.metro.frequency.CommitCounts;
import stau.metro.i18n.StauLocale;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

/// The commits that changed each file, over repositories created with the `git` command.
public class GitCommitCountProviderTest extends BasePlatformTestCase {

    // The commits are of June 2026 unless a test says otherwise, and are counted from the first of January
    private static final LocalDate SINCE = LocalDate.of(2026, 1, 1);
    private static final String IN_PERIOD = "2026-06-01T12:00:00+00:00";
    private static final String BEFORE_PERIOD = "2025-06-01T12:00:00+00:00";

    private final List<File> created = new ArrayList<>();
    private File dir;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        dir = directory("commits");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            created.forEach(FileUtil::delete);
        } finally {
            super.tearDown();
        }
    }

    private File directory(String name) throws IOException {
        final File directory = FileUtil.createTempDirectory("stau-metro-" + name, null, true);
        created.add(directory);
        return directory;
    }

    // A.java has 3 commits, B.java 1
    private void repository() throws Exception {
        git("init", "-q", "-b", "main");
        write("src/A.java", "class A {}\n");
        write("src/B.java", "class B {}\n");
        commit("first");
        write("src/A.java", "class A { int a; }\n");
        commit("second");
        write("src/A.java", "class A { int a; int b; }\n");
        commit("third");
    }

    public void testCountsTheCommitsThatChangedEachFile() throws Exception {
        repository();

        assertEquals(Map.of("src/A.java", 3, "src/B.java", 1), counts("src/A.java", "src/B.java"));
    }

    public void testAFileThatIsNotCommittedHasNone() throws Exception {
        repository();
        write("src/New.java", "class New {}\n");

        assertEquals(Map.of("src/New.java", 0), counts("src/New.java"));
    }

    public void testTheChangesNotCommittedDoNotCount() throws Exception {
        repository();
        write("src/B.java", "class B { int b; }\n");

        assertEquals(Map.of("src/B.java", 1), counts("src/B.java"));
    }

    public void testTheCommitsBeforeThePeriodDoNotCount() throws Exception {
        git("init", "-q", "-b", "main");
        write("Old.java", "class Old {}\n");
        write("A.java", "class A {}\n");
        commit("old", BEFORE_PERIOD);
        write("A.java", "class A { int a; }\n");
        commit("new", IN_PERIOD);

        assertEquals(Map.of("A.java", 1, "Old.java", 0), counts("A.java", "Old.java"));
    }

    // The first day counts from its start, whatever time it is now
    public void testThePeriodStartsWithItsFirstDay() throws Exception {
        git("init", "-q", "-b", "main");
        final String zone = java.time.ZoneId.systemDefault().getRules()
                .getOffset(SINCE.atStartOfDay()).getId().replace("Z", "+00:00");
        write("A.java", "class A {}\n");
        commit("the day before", "2025-12-31T23:59:00" + zone);
        write("A.java", "class A { int a; }\n");
        commit("first minute", "2026-01-01T00:01:00" + zone);

        assertEquals(Map.of("A.java", 1), counts("A.java"));
    }

    // The two commits of the branch count, and the merge that brings them does not
    public void testAMergeIsNotAChange() throws Exception {
        repository();
        git("checkout", "-q", "-b", "feature");
        write("src/B.java", "class B { int b; }\n");
        commit("one on the branch");
        write("src/B.java", "class B { int b; int c; }\n");
        commit("two on the branch");
        git("checkout", "-q", "main");
        write("src/A.java", "class A { }\n");
        commit("on main");
        merge("feature");

        assertEquals(Map.of("src/A.java", 4, "src/B.java", 3), counts("src/A.java", "src/B.java"));
    }

    // With paths, Git leaves out by itself a branch that did not change the result
    public void testABranchWhoseChangesTheMergeDiscardedCounts() throws Exception {
        repository();
        git("checkout", "-q", "-b", "discarded");
        write("src/B.java", "class B { int discarded; }\n");
        commit("discarded");
        git("checkout", "-q", "main");
        write("src/A.java", "class A { }\n");
        commit("on main");
        merge("discarded", "-s", "ours");

        assertEquals(Map.of("src/B.java", 2), counts("src/B.java"));
    }

    public void testTheCommitsBeforeARenameCount() throws Exception {
        repository();
        git("mv", "src/A.java", "src/Renamed.java");
        commit("rename");
        write("src/Renamed.java", "class Renamed { int a; int b; }\n");
        commit("after the rename");

        assertEquals(Map.of("src/Renamed.java", 5), counts("src/Renamed.java"));
    }

    public void testAChainOfRenamesIsFollowed() throws Exception {
        repository();
        git("mv", "src/A.java", "src/Second.java");
        commit("rename");
        write("other/keep.txt", "");
        git("mv", "src/Second.java", "other/Third.java");
        commit("move");

        assertEquals(Map.of("other/Third.java", 5), counts("other/Third.java"));
    }

    // The old commits of A are of Renamed, and only those of the new A are its own
    public void testANameUsedAgainStartsAgain() throws Exception {
        repository();
        git("mv", "src/A.java", "src/Renamed.java");
        commit("rename");
        write("src/A.java", "interface A { void somethingElse(); }\n");
        commit("another A");

        assertEquals(Map.of("src/A.java", 1, "src/Renamed.java", 4), counts("src/A.java", "src/Renamed.java"));
    }

    // The branch changes the file under its old name, and is merged once the other one renamed it
    public void testTheCommitsOfABranchWithoutTheRenameCount() throws Exception {
        repository();
        git("checkout", "-q", "-b", "feature");
        write("src/A.java", "class A { int a; int b; int c; }\n");
        commit("on the branch");
        git("checkout", "-q", "main");
        git("mv", "src/A.java", "src/Renamed.java");
        commit("rename");
        merge("feature");

        assertEquals(Map.of("src/Renamed.java", 5), counts("src/Renamed.java"));
    }

    public void testNamesWithSpacesAndAccentsAreCounted() throws Exception {
        git("init", "-q", "-b", "main");
        write("src/my file.java", "class MyFile {}\n");
        write("src/señal.kt", "class Senal\n");
        commit("first");
        write("src/señal.kt", "class Senal { val a = 1 }\n");
        commit("second");

        assertEquals(Map.of("src/my file.java", 1, "src/señal.kt", 2), counts("src/my file.java", "src/señal.kt"));
    }

    // The languages of other plugins
    public void testAFileOfAnotherExtensionIsCounted() throws Exception {
        git("init", "-q", "-b", "main");
        write("A.groovy", "class A {}\n");
        write("NoExtension", "x\n");
        commit("first");

        assertEquals(Map.of("A.groovy", 1), counts("A.groovy"));
    }

    public void testARepositoryWithoutCommitsHasNone() throws Exception {
        git("init", "-q", "-b", "main");
        write("A.java", "class A {}\n");

        assertEquals(Map.of("A.java", 0), counts("A.java"));
    }

    public void testAFileOutsideTheRepositoriesHasNoCount() throws Exception {
        repository();
        final File outside = directory("outside");
        Files.writeString(outside.toPath().resolve("O.java"), "class O {}\n");

        final CommitCounts counts = count(List.of(file(dir)), List.of(file(new File(outside, "O.java"))));

        assertEquals(Map.of(), counts.commits());
        assertEquals(List.of(), counts.problems());
    }

    // The file is in both folders, and in the history of the inner one
    public void testAFileBelongsToTheInnermostRepository() throws Exception {
        repository();
        final File inner = new File(dir, "inner");
        assertTrue(inner.mkdir());
        run(inner, IN_PERIOD, "init", "-q", "-b", "main");
        for (int i = 0; i < 2; i++) {
            write("inner/I.java", "class I { int i" + i + "; }\n");
            run(inner, IN_PERIOD, "add", ".");
            run(inner, IN_PERIOD, "commit", "-q", "-m", "commit " + i);
        }
        final VirtualFile file = file(new File(inner, "I.java"));

        final CommitCounts counts = count(List.of(file(dir), file(inner)), List.of(file));

        assertEquals(Map.of(file, 2), counts.commits());
    }

    public void testAShallowCloneHasNoCountsAndSaysWhy() throws Exception {
        repository();
        final File clone = clone("--depth", "2");
        final VirtualFile file = file(new File(clone, "src/A.java"));

        final CommitCounts counts = english(() -> count(List.of(file(clone)), List.of(file)));

        assertEquals(Map.of(), counts.commits());
        assertEquals(List.of("The commits of the files in " + file(clone).getPath() + " are not counted, because this"
                + " repository is a shallow clone and does not have its whole history. Run 'git fetch --unshallow' and"
                + " calculate again."), counts.problems());
    }

    // One repository that cannot be counted does not leave the others without their counts
    public void testTheOtherRepositoriesAreCountedWithAShallowOne() throws Exception {
        repository();
        final File clone = clone("--depth", "1");
        final VirtualFile whole = file(new File(dir, "src/A.java"));
        final VirtualFile shallow = file(new File(clone, "src/A.java"));

        final CommitCounts counts = count(List.of(file(clone), file(dir)), List.of(shallow, whole));

        assertEquals(Map.of(whole, 3), counts.commits());
        assertEquals(1, counts.problems().size());
    }

    // A clone without the old contents is counted, and counting downloads none of them
    public void testAPartialCloneWithoutOldContentsIsCountedWithoutDownloading() throws Exception {
        repository();
        git("mv", "src/A.java", "src/Renamed.java");
        commit("rename");
        write("src/Renamed.java", "class Renamed { int a; int b; }\n");
        commit("after the rename");
        git("config", "uploadpack.allowFilter", "true");
        final File clone = clone("--filter=blob:none");
        final VirtualFile file = file(new File(clone, "src/Renamed.java"));
        final long missing = missingObjects(clone);
        assertTrue("The clone has everything", missing > 0);

        final CommitCounts counts = count(List.of(file(clone)), List.of(file));

        assertEquals(Map.of(file, 5), counts.commits());
        assertEquals(missing, missingObjects(clone));
    }

    public void testAPartialCloneWithoutOldFoldersHasNoCountsAndDownloadsNothing() throws Exception {
        repository();
        git("config", "uploadpack.allowFilter", "true");
        final File clone = clone("--filter=tree:0");
        final VirtualFile file = file(new File(clone, "src/A.java"));
        final long missing = missingObjects(clone);

        final CommitCounts counts = english(() -> count(List.of(file(clone)), List.of(file)));

        assertEquals(Map.of(), counts.commits());
        assertEquals(1, counts.problems().size());
        assertTrue(counts.problems().get(0), counts.problems().get(0).contains("is a partial clone"));
        assertEquals(missing, missingObjects(clone));
    }

    public void testTheHistoryIsReadAgainOnlyForAnotherCommitOrPeriod() throws Exception {
        repository();
        final GitCommitCache cache = GitCommitCache.getInstance(getProject());
        final int before = cache.logsRead();

        assertEquals(Map.of("src/A.java", 3), counts("src/A.java"));
        assertEquals(Map.of("src/B.java", 1), counts("src/B.java"));
        assertEquals(before + 1, cache.logsRead());

        write("src/B.java", "class B { int b; }\n");
        commit("fourth");
        assertEquals(Map.of("src/B.java", 2), counts("src/B.java"));
        assertEquals(before + 2, cache.logsRead());

        final VirtualFile file = file(new File(dir, "src/B.java"));
        final CommitCounts later = inBackground(() -> GitCommitCountProvider.count(getProject(), List.of(file(dir)),
                List.of(file), LocalDate.of(2026, 7, 1)));
        assertEquals(Map.of(file, 0), later.commits());
        assertEquals(before + 3, cache.logsRead());
    }

    // The content of the project by its real path, and its repository by a symbolic link
    public void testTheCommitsOfTheFilesOfARepositoryThroughALink() throws Exception {
        repository();
        final Path link = Files.createSymbolicLink(dir.toPath().resolveSibling(dir.getName() + "-link"), dir.toPath());
        try {
            final VirtualFile a = file(new File(dir, "src/A.java"));
            assertEquals(Map.of(a, 3), count(List.of(file(link.toFile())), List.of(a)).commits());
        } finally {
            Files.delete(link);
        }
    }

    // The optional descriptor of the Git plugin registers the provider, in both platform lines
    public void testTheGitPluginRegistersTheProvider() {
        assertTrue(CommitCountProvider.EP_NAME.getExtensionList().stream()
                .anyMatch(registered -> registered instanceof GitCommitCountProvider));
    }

    public void testAProjectWithoutGitIsNotAvailable() {
        assertFalse(new GitCommitCountProvider().isAvailable(getProject()));
    }

    // By path, of files of the repository at `dir`
    private Map<String, Integer> counts(String... paths) throws Exception {
        final VirtualFile root = file(dir);
        final List<VirtualFile> files = new ArrayList<>();
        for (String path : paths) {
            files.add(file(new File(dir, path)));
        }
        final CommitCounts counts = count(List.of(root), files);
        assertEquals(List.of(), counts.problems());
        final Map<String, Integer> byPath = new TreeMap<>();
        counts.commits().forEach((file, count) -> byPath.put(VfsUtilCore.getRelativePath(file, root), count));
        return byPath;
    }

    private CommitCounts count(List<VirtualFile> roots, List<VirtualFile> files) throws Exception {
        return inBackground(() -> GitCommitCountProvider.count(getProject(), roots, files, SINCE));
    }

    private static CommitCounts english(Callable<CommitCounts> job) {
        return StauLocale.withOverride(Locale.ENGLISH, () -> {
            try {
                return job.call();
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    private static VirtualFile file(File file) {
        final VirtualFile found = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(file.toPath());
        assertNotNull(file.getPath(), found);
        return found;
    }

    // Off the EDT, as the Summary does; a failure comes back as the result (see GitChangedFilesProviderTest)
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
        if (result[1] != null) {
            throw new AssertionError((Throwable) result[1]);
        }
        @SuppressWarnings("unchecked") final T value = (T) result[0];
        return value;
    }

    private void write(String relativePath, String text) throws IOException {
        final Path file = dir.toPath().resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private void commit(String message) throws Exception {
        commit(message, IN_PERIOD);
    }

    private void commit(String message, String date) throws Exception {
        run(dir, date, "add", ".");
        run(dir, date, "commit", "-q", "-m", message);
    }

    private void merge(String branch, String... options) throws Exception {
        final List<String> arguments = new ArrayList<>(List.of("merge", "-q", "--no-ff", "-m", "merge"));
        arguments.addAll(List.of(options));
        arguments.add(branch);
        git(arguments.toArray(String[]::new));
    }

    // file://: a clone of a plain path ignores --depth and --filter
    private File clone(String... options) throws Exception {
        final File clone = directory("clone");
        final List<String> arguments = new ArrayList<>(List.of("clone", "-q"));
        arguments.addAll(List.of(options));
        arguments.addAll(List.of("file://" + dir.getAbsolutePath(), "."));
        run(clone, IN_PERIOD, arguments.toArray(String[]::new));
        return clone;
    }

    // Asked in a way that does not download them
    private static long missingObjects(File clone) throws Exception {
        return run(clone, IN_PERIOD, "rev-list", "--objects", "--all", "--missing=print").lines()
                .filter(line -> line.startsWith("?")).count();
    }

    private void git(String... arguments) throws Exception {
        run(dir, IN_PERIOD, arguments);
    }

    private static String run(File directory, String date, String... arguments) throws Exception {
        final List<String> command = new ArrayList<>(List.of("git", "-c", "user.name=Test", "-c",
                "user.email=test@example.com", "-c", "commit.gpgsign=false", "-c", "core.autocrlf=false"));
        command.addAll(List.of(arguments));
        final ProcessBuilder builder = new ProcessBuilder(command).directory(directory).redirectErrorStream(true);
        final Map<String, String> environment = builder.environment();
        environment.put("GIT_CONFIG_NOSYSTEM", "1");
        environment.put("GIT_CONFIG_GLOBAL", "/dev/null");
        environment.put("GIT_AUTHOR_DATE", date);
        environment.put("GIT_COMMITTER_DATE", date);
        final Process process = builder.start();
        final String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue("git " + List.of(arguments) + " timed out", process.waitFor(60, TimeUnit.SECONDS));
        assertEquals("git " + List.of(arguments) + ": " + output, 0, process.exitValue());
        return output;
    }
}
