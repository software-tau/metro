package stau.metro.git;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.changes.ChangesFixture;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.MeasuredElement;
import stau.metro.newcode.NewCode;
import stau.metro.settings.StauMetroConfig;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/// Which code is new ([NewCode]) in a Git repository: since the main branch, or else since the last commit.
public class GitNewCodeTest extends GitProjectTestCase {

    private static final String SHOP = """
            package p;

            class Shop {
                int sell(int a) {
                    return a;
                }

                int buy(int a) {
                    return a;
                }

                int count() {
                    return 1;
                }
            }
            """;

    // Only while the option is on what is known of the files is kept up to date
    @Override
    protected void setUp() throws Exception {
        super.setUp();
        StauMetroConfig.getInstance().setOnlyNewCode(true);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            StauMetroConfig.getInstance().setOnlyNewCode(false);
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    /// The state of a file, since what its code is new, and the names of its elements that are.
    private String newIn(VirtualFile file) {
        final NewCode.InFile[] found = {null};
        waitUntil("The version to compare with was not read", () -> {
            found[0] = ChangesFixture.inBackground(() -> ReadAction.computeBlocking(() -> of(file)));
            return found[0].state() != NewCode.State.PENDING;
        });
        final List<String> elements = ChangesFixture.inBackground(() -> ReadAction.computeBlocking(
                () -> FileMetrics.of(psi(file), true).elements().stream()
                        .filter(element -> found[0].includes(element.range())).map(MeasuredElement::name).toList()));
        return found[0].state() + " " + found[0].branch() + " " + elements;
    }

    private NewCode.InFile of(VirtualFile file) {
        return NewCode.getInstance(getProject()).of(psi(file));
    }

    private PsiFile psi(VirtualFile file) {
        final PsiFile psi = PsiManager.getInstance(getProject()).findFile(file);
        assertNotNull(psi);
        return psi;
    }

    // Opening a file makes the answer stay up to date: the listeners read again only the open files
    private VirtualFile open(String path) {
        final VirtualFile file = file(path);
        myFixture.openFileInEditor(file);
        return file;
    }

    private void waitFor(String expected, VirtualFile file) {
        final String[] last = {null};
        final long deadline = System.nanoTime() + 20_000_000_000L;
        while (!expected.equals(last[0] = newIn(file)) && System.nanoTime() < deadline) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        }
        assertEquals(expected, last[0]);
    }

    public void testOnTheMainBranchWhatIsNotCommittedIsNew() throws Exception {
        write("p/Shop.java", SHOP);
        commitAll("first");
        useGit();
        final VirtualFile shop = open("p/Shop.java");
        assertEquals("KNOWN null []", newIn(shop));

        edit(shop, SHOP.replace("return 1;", "return 2;"));
        assertEquals("an edit that is not saved", "KNOWN null [Shop, count()]", newIn(shop));
        FileDocumentManager.getInstance().saveAllDocuments();
        refresh();
        waitFor("KNOWN null [Shop, count()]", shop);

        commitAll("second");
        refresh();
        waitFor("KNOWN null []", shop);
    }

    public void testOnABranchWhatItAddsToTheMainOneIsNew() throws Exception {
        write("p/Shop.java", SHOP);
        commitAll("first");
        git("checkout", "-q", "-b", "feature");
        write("p/Shop.java", SHOP.replace("return 1;", "return 2;"));
        write("p/Fresh.java", "package p;\n\nclass Fresh { void run() { } }\n");
        commitAll("on the branch");
        // what others add to main since is not of this branch
        git("checkout", "-q", "main");
        write("p/Shop.java", SHOP.replace("int buy(int a) {", "int buy(int a, int b) {"));
        commitAll("on main");
        git("checkout", "-q", "feature");
        useGit();
        final VirtualFile shop = open("p/Shop.java");
        assertEquals("KNOWN main [Shop, count()]", newIn(shop));
        assertEquals("KNOWN main [Fresh, run()]", newIn(open("p/Fresh.java")));

        edit(shop, SHOP.replace("return 1;", "return 2;").replace("int sell(int a) {", "int sell(long a) {"));
        assertEquals("committed or not", "KNOWN main [Shop, sell(long), count()]", newIn(shop));
    }

    public void testAFileRenamedInTheBranchIsComparedWithWhatItWas() throws Exception {
        write("p/Shop.java", SHOP);
        commitAll("first");
        git("checkout", "-q", "-b", "feature");
        git("mv", "p/Shop.java", "p/Store.java");
        write("p/Store.java", SHOP.replace("class Shop", "class Store"));
        commitAll("renamed");
        useGit();
        assertEquals("KNOWN main [Store]", newIn(open("p/Store.java")));
    }

    // A branch that starts at develop compares with it, not with an older main
    public void testTheNearestMainBranchCounts() throws Exception {
        write("p/Shop.java", SHOP);
        commitAll("first");
        git("checkout", "-q", "-b", "develop");
        write("p/Shop.java", SHOP.replace("return 1;", "return 2;"));
        commitAll("on develop");
        git("checkout", "-q", "-b", "feature");
        write("p/Shop.java", SHOP.replace("return 1;", "return 2;").replace("sell(int a)", "sell(long a)"));
        commitAll("on the branch");
        useGit();
        assertEquals("KNOWN develop [Shop, sell(long)]", newIn(open("p/Shop.java")));
    }

    public void testAFileOutOfVersionControlIsShownWhole() throws Exception {
        write(".gitignore", "ignored/\n");
        write("ignored/Ignored.java", "class Ignored { void run() { } }\n");
        write("p/Shop.java", SHOP);
        assertEquals("without version control", "NOT_IN_VCS null [Shop, sell(int), buy(int), count()]",
                newIn(open("p/Shop.java")));

        git("add", ".gitignore");
        git("commit", "-q", "-m", "first");
        useGit();
        waitFor("NOT_IN_VCS null [Ignored, run()]", open("ignored/Ignored.java"));
        waitFor("KNOWN null [Shop, sell(int), buy(int), count()]", file("p/Shop.java"));
    }

    // Lines deleted from the middle of a method change it too
    public void testAMethodThatLosesLinesIsNew() throws Exception {
        write("p/Shop.java", SHOP.replace("        return 1;", "        int a = 1;\n        return 1;"));
        commitAll("first");
        write("p/Shop.java", SHOP);
        useGit();
        assertEquals("KNOWN null [Shop, count()]", newIn(open("p/Shop.java")));
    }

    // Git takes a file for a renamed one once the other is gone: that it was not is no answer for good
    public void testAFileThatBecomesARenamedOneIsComparedWithWhatItWas() throws Exception {
        write("p/Shop.java", SHOP);
        commitAll("first");
        git("checkout", "-q", "-b", "feature");
        write("p/Store.java", SHOP.replace("class Shop", "class Store"));
        commitAll("a copy");
        useGit();
        final VirtualFile store = open("p/Store.java");
        assertEquals("KNOWN main [Store, sell(int), buy(int), count()]", newIn(store));

        delete("p/Shop.java");
        commitAll("without the first one");
        refresh();
        waitFor("KNOWN main [Store]", store);
    }

    // Git compares the whole tree to tell them
    public void testTheRenamesAreAskedForOnceForAllTheFilesUntilSomethingChanges() {
        final GitBranchPoint points = new GitBranchPoint(getProject());
        final GitBranchPoint.Point point = new GitBranchPoint.Point("main", "1");
        final VirtualFile root = write("p/Shop.java", SHOP).getParent();
        final AtomicInteger asked = new AtomicInteger();
        final Supplier<Map<String, String>> look = () -> {
            asked.incrementAndGet();
            return Map.of("p/Store.java", "p/Shop.java");
        };
        assertEquals("p/Shop.java", points.nameBefore(root, point, "p/Store.java", look));
        assertNull(points.nameBefore(root, point, "p/Fresh.java", look));
        assertNull(points.nameBefore(root, point, "p/Other.java", look));
        assertEquals(1, asked.get());

        points.filesChanged();
        assertNull(points.nameBefore(root, point, "p/Fresh.java", look));
        assertEquals(2, asked.get());
        assertNull(points.nameBefore(root, new GitBranchPoint.Point("main", "2"), "p/Fresh.java", look));
        assertEquals("another commit", 3, asked.get());
    }

    public void testThatAFileWasNotInACommitIsAskedOnce() {
        final GitBranchPoint points = new GitBranchPoint(getProject());
        final GitBranchPoint.Point point = new GitBranchPoint.Point("main", "1");
        final VirtualFile root = write("p/Shop.java", SHOP).getParent();
        final AtomicInteger asked = new AtomicInteger();
        for (int i = 0; i < 3; i++) {
            assertNull(points.placeOf(root, point, "p/Fresh.java", () -> {
                asked.incrementAndGet();
                return null;
            }));
        }
        assertEquals(1, asked.get());
    }
}
