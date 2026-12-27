package stau.metro.git;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.ChangeListManager;
import com.intellij.openapi.vcs.checkin.CommitProblem;
import com.intellij.openapi.vcs.ex.LineStatusTracker;
import com.intellij.openapi.vcs.ex.PartialLocalLineStatusTracker;
import com.intellij.openapi.vcs.impl.LineStatusTrackerManager;
import com.intellij.openapi.vfs.VirtualFile;
import stau.metro.changes.ChangedText;
import stau.metro.changes.ChangesFixture;
import stau.metro.changes.MergeState;
import stau.metro.vcs.CommitChecks;
import stau.metro.vcs.VcsLocalChanges;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/// The changes of the working copy ([VcsLocalChanges]) and what a commit takes of them, in a Git repository.
public class GitMyChangesTest extends GitProjectTestCase {

    private static final String PACKAGE = "package p;\n\n";

    private final VcsLocalChanges provider = new VcsLocalChanges();

    private List<ChangedText> changes() {
        return ChangesFixture.inBackground(() -> provider.changes(getProject()));
    }

    private List<String> lines() {
        return changes().stream().map(each -> each.name() + (each.file() == null ? " deleted" : " in " + each.file()
                .getName()) + ": " + (each.before() == null ? "new" : each.before().strip())).sorted().toList();
    }

    public void testAProjectWithoutVersionControlHasNoChangesToTell() {
        assertFalse(provider.isAvailable(getProject()));
    }

    public void testEveryChangeOfTheWorkingCopyComesWithItsTextBefore() throws Exception {
        write(".gitignore", "ignored/\n");
        write("p/Edited.java", "class Edited { }\r\n// before\r\n");
        write("p/Moved.java", "package p;\nclass Moved { int a; int b; int c; int d; }\n");
        write("p/Gone.kt", "class Gone\n");
        write("p/Same.java", "class Same { }\n");
        write("p/notes.txt", "before\n");
        commitAll("first");
        useGit();
        assertTrue(provider.isAvailable(getProject()));
        assertEquals(List.of(), lines());

        write("p/Edited.java", "class Edited { int a; }\r\n");
        git("mv", "p/Moved.java", "Renamed.java");
        delete("p/Gone.kt");
        write("p/notes.txt", "after\n");
        write("p/Staged.java", "class Staged { }\n");
        git("add", "p/Staged.java");
        write("fresh/deep/Fresh.kts", "val a = 1\n");
        write("fresh/readme.txt", "text\n");
        write("ignored/Ignored.java", "class Ignored { }\n");
        refresh();
        assertEquals(List.of("Edited.java in Edited.java: class Edited { }\n// before",
                "Fresh.kts in Fresh.kts: new", "Gone.kt deleted: class Gone",
                "Moved.java in Renamed.java: package p;\nclass Moved { int a; int b; int c; int d; }",
                "Staged.java in Staged.java: new"), lines());
    }

    // The base of a file with conflicts is none of the two sides, but its change is not hidden
    public void testAFileWithConflictsIsToldAsOne() throws Exception {
        write("p/Shop.java", "class Shop { }\n");
        commitAll("first");
        git("checkout", "-q", "-b", "feature");
        write("p/Shop.java", "class Shop { int a; }\n");
        commitAll("on the branch");
        git("checkout", "-q", "main");
        write("p/Shop.java", "class Shop { int b; }\n");
        commitAll("on main");
        // another repository of the project, inside the first one
        write(".gitignore", "other/\n");
        write("other/p/Till.java", "class Till { }\n");
        git("init", "-q", "-b", "main", "other");
        git("-C", "other", "add", ".");
        git("-C", "other", "commit", "-q", "-m", "first");
        useGit("other");
        final List<String> shop = List.of(file("p/Shop.java").getPath());
        final List<String> till = List.of(file("other/p/Till.java").getPath());
        assertFalse(MergeState.of(getProject(), shop));
        gitOrFail(1, "merge", "feature");
        refresh();
        final List<ChangedText> changes = changes().stream().filter(each -> each.name().endsWith(".java")).toList();
        assertEquals(List.of("Shop.java"), changes.stream().map(ChangedText::name).toList());
        assertTrue(changes.getFirst().inConflict());
        assertTrue("its next commit concludes a merge", MergeState.of(getProject(), shop));
        assertFalse("one of the other repository does not", MergeState.of(getProject(), till));
    }

    // As an assistant does in a terminal: the IDE has not looked at the disk since
    public void testWhatAnotherProgramHasJustWrittenIsThere() throws Exception {
        write("p/Shop.java", "class Shop { }\n");
        commitAll("first");
        useGit();
        assertEquals(List.of(), lines());
        final Path directory = Path.of(myFixture.getTempDirPath());
        Files.writeString(directory.resolve("p/Shop.java"), "class Shop { int another; }\n");
        Files.writeString(directory.resolve("p/Till.java"), "class Till { }\n");
        Files.createDirectories(directory.resolve("q"));
        Files.writeString(directory.resolve("q/Desk.java"), "class Desk { }\n");
        git("add", "q");
        assertEquals(List.of("Desk.java in Desk.java: new", "Shop.java in Shop.java: class Shop { }",
                "Till.java in Till.java: new"), lines());
        final VirtualFile shop = file("p/Shop.java");
        assertEquals("class Shop { int another; }\n",
                FileDocumentManager.getInstance().getDocument(shop).getText());
    }

    // The user leaves some lines out of the commit in the editor: the check judges what is committed
    public void testACommitOfSomeLinesIsCheckedWithoutTheRest() throws Exception {
        final String sell = ChangesFixture.method("sell", 2, "x");
        final String buy = ChangesFixture.method("buy", 2, "y");
        write("p/Shop.java", PACKAGE + ChangesFixture.type("Shop", sell, buy));
        commitAll("first");
        useGit();
        final VirtualFile file = file("p/Shop.java");
        myFixture.openFileInEditor(file);
        edit(file, PACKAGE + ChangesFixture.type("Shop", sell, ChangesFixture.method("buy", 12, "y"))
                .replace("return a;", "return a + 1;"));
        FileDocumentManager.getInstance().saveAllDocuments();
        waitForChanges();
        final PartialLocalLineStatusTracker lines = trackerOf(file);
        // as the box of the file in the commit window does: that window may have left out a file that nobody has chosen
        lines.setExcludedFromCommit(false);
        assertFalse(lines.hasPartialChangesToCommit());
        assertEquals("buy got worse: Cyclomatic Complexity 3 → 13", problem(file));

        lines.getRanges().stream().filter(range -> range.getLine2() - range.getLine1() > 5)
                .forEach(range -> lines.setExcludedFromCommit(range, true));
        assertTrue(lines.hasPartialChangesToCommit());
        assertNull(problem(file));
    }

    private String problem(VirtualFile file) {
        final Change change = ChangeListManager.getInstance(getProject()).getChange(file);
        assertNotNull(change);
        final CommitProblem problem = ChangesFixture.inBackground(
                () -> CommitChecks.check(getProject(), List.of(change), new EmptyProgressIndicator()));
        return problem == null ? null : problem.getText();
    }

    private PartialLocalLineStatusTracker trackerOf(VirtualFile file) {
        final Document document = FileDocumentManager.getInstance().getDocument(file);
        assertNotNull(document);
        final LineStatusTrackerManager trackers = LineStatusTrackerManager.getInstanceImpl(getProject());
        trackers.requestTrackerFor(document, this);
        try {
            waitUntil("No tracker of the lines", () -> {
                final LineStatusTracker<?> tracker = trackers.getLineStatusTracker(document);
                return tracker instanceof PartialLocalLineStatusTracker && tracker.isOperational()
                        && !tracker.getRanges().isEmpty();
            });
            return (PartialLocalLineStatusTracker) trackers.getLineStatusTracker(document);
        } finally {
            trackers.releaseTrackerFor(document, this);
        }
    }
}
