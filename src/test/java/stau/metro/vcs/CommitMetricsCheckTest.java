package stau.metro.vcs;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.vcs.FilePath;
import com.intellij.openapi.vcs.FileStatus;
import com.intellij.openapi.vcs.VcsException;
import com.intellij.openapi.vcs.changes.Change;
import com.intellij.openapi.vcs.changes.ContentRevision;
import com.intellij.openapi.vcs.changes.CurrentContentRevision;
import com.intellij.openapi.vcs.changes.SimpleContentRevision;
import com.intellij.openapi.vcs.checkin.CheckinHandler;
import com.intellij.openapi.vcs.checkin.CheckinHandlerFactory;
import com.intellij.openapi.vcs.checkin.CheckinHandlerFactory;
import com.intellij.openapi.vcs.checkin.CommitCheck;
import com.intellij.openapi.vcs.checkin.CommitInfo;
import com.intellij.openapi.vcs.checkin.CommitProblem;
import com.intellij.openapi.vcs.checkin.CommitProblemWithDetails;
import com.intellij.openapi.vcs.history.VcsRevisionNumber;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.ui.UIUtil;
import com.intellij.vcsUtil.VcsUtil;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.BuildersKt;
import stau.metro.changes.ChangesFixture;
import stau.metro.git.GitProjectTestCase;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Languages;

import javax.swing.JCheckBox;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/// The check of the metrics before a commit ([CommitMetricsCheck]).
public class CommitMetricsCheckTest extends GitProjectTestCase {

    private static final String PACKAGE = "package p;\n\n";

    @Override
    protected void tearDown() throws Exception {
        try {
            StauMetroConfig.getInstance().setCheckBeforeCommit(false);
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private Change change(String path, String before, String after) {
        final VirtualFile file = write(path, after);
        return new Change(before == null ? null : new SimpleContentRevision(before, VcsUtil.getFilePath(file), "1"),
                CurrentContentRevision.create(VcsUtil.getFilePath(file)));
    }

    private static String type(String name, String... members) {
        return ChangesFixture.type(name, members);
    }

    private static String method(String name, int ifs, String words) {
        return ChangesFixture.method(name, ifs, words);
    }

    private static <T> T inBackground(Supplier<T> work) {
        return ChangesFixture.inBackground(work);
    }

    private Change worse() {
        return change("p/Shop.java", PACKAGE + type("Shop", method("sell", 2, "x")),
                PACKAGE + type("Shop", method("sell", 12, "x")));
    }

    private CommitProblem problemOf(Change... changes) {
        return inBackground(() -> CommitChecks.check(getProject(), List.of(changes), new EmptyProgressIndicator()));
    }

    public void testItSaysWhatGotWorseAndOffersToReviewIt() {
        final CommitProblem problem = problemOf(worse());
        assertInstanceOf(problem, CommitProblemWithDetails.class);
        assertEquals("sell: Cyclomatic Complexity 3 → 13", problem.getText());
        assertEquals("sell: Complejidad ciclomática 3 → 13", Languages.spanish(problem::getText));
        assertEquals("Review", ((CommitProblemWithDetails) problem).getShowDetailsLink());
        assertEquals("Review", ((CommitProblemWithDetails) problem).getShowDetailsAction());
    }

    public void testANewElementIsNamedToo() {
        final CommitProblem problem =
                problemOf(change("p/Shop.java", null, PACKAGE + type("Shop", method("sell", 12, "x"))));
        assertEquals("sell: Cyclomatic Complexity 13 > 10", problem.getText());
        assertEquals("sell: Complejidad ciclomática 13 > 10", Languages.spanish(problem::getText));
    }

    // The commit window cuts the link that goes after a long text, and the link is what tells the rest
    public void testAnElementWithALongNameIsCounted() {
        final String name = "sellEverythingLeftInTheShop";
        final String after = PACKAGE + type("Shop", method(name, 12, "x"));
        final CommitProblem worse =
                problemOf(change("p/Shop.java", PACKAGE + type("Shop", method(name, 2, "x")), after));
        assertEquals("1 method got worse", worse.getText());
        assertEquals("1 método ha empeorado", Languages.spanish(worse::getText));
        final CommitProblem added = problemOf(change("p/Other.java", null, after.replace("Shop {", "Other {")));
        assertEquals("1 new method beyond a threshold", added.getText());
        assertEquals("1 método nuevo fuera de umbral", Languages.spanish(added::getText));
    }

    public void testSeveralElementsAreCounted() {
        assertEquals("2 methods got worse", problemOf(change("p/Shop.java",
                PACKAGE + type("Shop", method("sell", 2, "x"), method("buy", 2, "y")),
                PACKAGE + type("Shop", method("sell", 12, "x"), method("buy", 11, "y")))).getText());
    }

    // The class was beyond its thresholds before, and splitting a method makes it a little larger
    public void testAClassThatOnlyGrowsWithAFineMethodIsNotTold() {
        final String[] many = {method("a", 9, "x"), method("b", 9, "y"), method("c", 9, "z"), method("d", 9, "w"),
                method("e", 9, "v")};
        final String before = PACKAGE + type("Shop", many);
        assertNull(problemOf(change("p/Shop.java", before,
                before.replaceFirst("}\n$", method("small", 1, "u") + "}\n"))));
    }

    // In the width of the commit window, where the link goes after the text
    public void testWithBothItIsShort() {
        final Change both = change("p/Shop.java", PACKAGE + type("Shop", method("sell", 5, "x")),
                PACKAGE + type("Shop", method("sell", 11, "x"), method("fresh", 10, "z")));
        final CommitProblem problem = problemOf(both);
        assertEquals("1 got worse · 1 new beyond a threshold", problem.getText());
        assertEquals("Empeoran 1 · nuevos fuera de umbral: 1", Languages.spanish(problem::getText));
    }

    public void testItSaysNothingWhenNothingGotWorse() {
        assertNull(problemOf(change("p/Shop.java", PACKAGE + type("Shop", method("sell", 12, "x")),
                PACKAGE + type("Shop", method("sell", 11, "x")))));
        assertNull("no source file", problemOf(change("notes.txt", "before", "after")));
        assertNull(problemOf());
    }

    // What the staging area of Git, or a commit of some lines, has is not what the file has
    public void testItJudgesTheVersionOfTheCommit() {
        final Change ofFile = worse();
        final String before = PACKAGE + type("Shop", method("sell", 2, "x"));
        final Change staged = new Change(ofFile.getBeforeRevision(),
                new SimpleContentRevision(before.replace("return a;", "return a + 1;"),
                        ofFile.getAfterRevision().getFile(), "2"), FileStatus.MODIFIED);
        assertNull(problemOf(staged));
        assertNotNull(problemOf(ofFile));
    }

    public void testOverItsTimeTheCommitGoesOn() {
        final Change change = worse();
        assertNull(inBackground(() -> new CommitMetricsCheck(getProject())
                .check(List.of(change), new EmptyProgressIndicator(), Duration.ZERO)));
    }

    public void testAVersionThatCannotBeReadDoesNotStopTheCommit() {
        final Change change = worse();
        final Change failing = new Change(new ContentRevision() {
            @Override
            public String getContent() throws VcsException {
                throw new VcsException("no such revision");
            }

            @Override
            public FilePath getFile() {
                return change.getBeforeRevision().getFile();
            }

            @Override
            public VcsRevisionNumber getRevisionNumber() {
                return VcsRevisionNumber.NULL;
            }
        }, change.getAfterRevision());
        assertNull(problemOf(failing));
    }

    public void testTheCommitCancelsIt() {
        final Change change = worse();
        final EmptyProgressIndicator commit = new EmptyProgressIndicator();
        commit.cancel();
        assertTrue(inBackground(() -> {
            try {
                CommitChecks.check(getProject(), List.of(change), commit);
                return false;
            } catch (ProcessCanceledException e) {
                return true;
            }
        }));
    }

    // As the platform runs it, from a coroutine
    public void testThePlatformRunsIt() throws Exception {
        final Change change = worse();
        final CommitMetricsCheck check = new CommitMetricsCheck(getProject());
        assertEquals("sell: Cyclomatic Complexity 3 → 13", run(check, commit(true, change)).getText());
        assertNull("not a commit of the version control system", run(check, commit(false, change)));
        assertFalse("while the IDE indexes the platform leaves it out", DumbService.isDumbAware(check));
    }

    // The platform shows the problems of the late checks in a modal dialog, and those of these in the commit window
    public void testItRunsAfterTheChecksThatChangeTheCode() {
        assertEquals(CommitCheck.ExecutionOrder.MODIFICATION,
                new CommitMetricsCheck(getProject()).getExecutionOrder());
        final List<String> factories = CheckinHandlerFactory.EP_NAME.getExtensionList().stream()
                .map(factory -> factory.getClass().getSimpleName()).toList();
        final int ours = factories.indexOf(CommitCheckFactory.class.getSimpleName());
        final int formatter = factories.indexOf("ReformatCheckinHandlerFactory");
        assertTrue(factories.toString(), formatter >= 0 && ours > formatter);
    }

    private static CommitProblem run(CommitMetricsCheck check, CommitInfo commit) throws Exception {
        final var result = ApplicationManager.getApplication().executeOnPooledThread(() -> (CommitProblem)
                BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE, (scope, next) -> check.runCheck(commit, next)));
        return PlatformTestUtil.waitForFuture(result, TimeUnit.SECONDS.toMillis(60));
    }

    private static CommitInfo commit(boolean ofVcs, Change... changes) {
        return (CommitInfo) Proxy.newProxyInstance(CommitMetricsCheckTest.class.getClassLoader(),
                new Class<?>[]{CommitInfo.class}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "isVcsCommit" -> ofVcs;
                    case "getCommittedChanges" -> List.of(changes);
                    default -> throw new AssertionError(method.getName());
                });
    }

    public void testItIsOffUntilTheUserTurnsItOnInTheOptionsOfTheCommit() {
        final CommitMetricsCheck check = new CommitMetricsCheck(getProject());
        assertFalse(check.isEnabled());
        final var option = check.getBeforeCheckinConfigurationPanel();
        final JCheckBox box = UIUtil.findComponentOfType(option.getComponent(), JCheckBox.class);
        assertNotNull(box);
        assertEquals("Check metrics before each commit", box.getText());
        option.restoreState();
        assertFalse(box.isSelected());
        box.setSelected(true);
        option.saveState();
        assertTrue(check.isEnabled());
        assertTrue(StauMetroConfig.getInstance().isCheckBeforeCommit());
    }

    public void testThePlatformKnowsIt() {
        assertTrue(CheckinHandlerFactory.EP_NAME.getExtensionList().stream()
                .anyMatch(factory -> factory instanceof CommitCheckFactory));
        assertInstanceOf(new CommitMetricsCheck(getProject()), CheckinHandler.class);
    }
}
