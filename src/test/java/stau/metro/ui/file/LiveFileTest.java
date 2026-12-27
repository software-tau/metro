package stau.metro.ui.file;

import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.components.ActionLink;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.newcode.FakeBase;
import stau.metro.newcode.NewCode;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.ExcludedPaths;
import stau.metro.testutil.Languages;
import stau.metro.testutil.Profiles;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/// The values of the file of the selected editor, kept up to date while somebody follows them.
public class LiveFileTest extends FileFixture {

    private final Recorder follower = new Recorder();

    /// What a follower is told.
    private static final class Recorder implements LiveFile.Follower {

        private final List<FileState> states = new ArrayList<>();
        private final List<Integer> carets = new ArrayList<>();
        private boolean everyMetric = false;

        @Override
        public void fileChanged(@NotNull FileState state) {
            states.add(state);
        }

        @Override
        public void caretMoved(int offset) {
            carets.add(offset);
        }

        @Override
        public boolean wantsEveryMetric() {
            return everyMetric;
        }

        private FileState last() {
            return states.isEmpty() ? null : states.getLast();
        }

        private boolean shows(String file, int beyond) {
            return last() != null && last().file() != null && last().file().getName().equals(file)
                    && last().metrics() != null && FileTexts.beyond(last().metrics()) == beyond;
        }
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            live().leave(follower);
            StauMetroConfig.getInstance().setOnlyNewCode(false);
            for (final var file : FileEditorManager.getInstance(getProject()).getOpenFiles()) {
                FileEditorManager.getInstance(getProject()).closeFile(file);
            }
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private LiveFile live() {
        return LiveFile.getInstance(getProject());
    }

    private void waitFor(String what, BooleanSupplier condition) {
        PlatformTestUtil.waitWithEventsDispatching(() -> what + ": " + follower.states, condition, 30);
    }

    // Long enough for a reading that should not come
    private static void rest() {
        final long end = System.currentTimeMillis() + 900;
        PlatformTestUtil.waitWithEventsDispatching("the time to pass", () -> System.currentTimeMillis() > end, 10);
    }

    private PsiFile open(String name, String text) {
        final PsiFile file = myFixture.addFileToProject("p/" + name, text);
        myFixture.openFileInEditor(file.getVirtualFile());
        return file;
    }

    public void testItFollowsTheSelectedEditorAndTheEdits() {
        open("Shop.java", SHOP);
        live().follow(follower);
        waitFor("the values of the file", () -> follower.shows("Shop.java", 3));

        myFixture.getEditor().getCaretModel().moveToOffset(SHOP.indexOf("if (a == 0)"));
        for (int i = 0; i < 12; i++) {
            myFixture.type("if (a > " + (100 + i) + ") a--; ");
        }
        waitFor("fine is beyond now", () -> follower.shows("Shop.java", 4));

        open("Fine.java", "package p;\n\nclass Fine {\n" + branches("fine", 1) + "}\n");
        waitFor("another file", () -> follower.shows("Fine.java", 0));
    }

    // While the code is edited the followers keep what they have: they are told of values only
    public void testAnEditDoesNotTakeTheValuesAway() {
        open("Shop.java", SHOP);
        live().follow(follower);
        waitFor("the values of the file", () -> follower.shows("Shop.java", 3));
        follower.states.clear();
        myFixture.getEditor().getCaretModel().moveToOffset(SHOP.indexOf("if (a == 0)"));
        myFixture.type("a++; ");
        waitFor("the new values", () -> !follower.states.isEmpty());
        rest();
        assertTrue(follower.states.toString(), follower.states.stream().allMatch(state -> state.metrics() != null));
        assertEquals("one reading after the last edit", 1, follower.states.size());
    }

    public void testFilesWithoutValues() {
        live().follow(follower);
        waitFor("no editor", () -> follower.last() != null && follower.last().kind() == FileState.Kind.NO_EDITOR);
        open("notes.txt", "hello");
        waitFor("a text", () -> follower.last().kind() == FileState.Kind.OTHER_LANGUAGE);
        open("build.main.kts", "println()\n");
        waitFor("a script", () -> follower.last().kind() == FileState.Kind.LEFT_OUT);
        open("Shop.kt", "package p\n\nclass Shop { fun run() {} }\n");
        waitFor("Kotlin", () -> follower.shows("Shop.kt", 0));
        FileEditorManager.getInstance(getProject()).closeFile(myFixture.getFile().getVirtualFile());
    }

    // The list of the project says it, not the options of the measurement
    public void testAFileThatTheProjectExcludesSaysSoAndOffersTheList() {
        final PsiFile shop = open("Shop.java", SHOP);
        ExcludedPaths.set(getProject(), getTestRootDisposable(), shop.getVirtualFile());
        live().follow(follower);
        waitFor("excluded", () -> follower.last() != null && follower.last().kind() == FileState.Kind.EXCLUDED);
        Languages.english(() -> {
            final FileMessage message = new FileMessage(getProject());
            message.show(follower.last());
            assertEquals("The project excludes Shop.java from its metrics.", message.getText());
            assertEquals("Edit the List...",
                    Objects.requireNonNull(UIUtil.findComponentOfType(message, ActionLink.class)).getText());
        });
    }

    // Until the version to compare with is there, nothing is told: not that there is no new code
    public void testWithOnlyTheNewCodeItFollowsWhatIsNew() {
        final FakeBase base = FakeBase.install(getTestRootDisposable()).was(null, SHOP);
        StauMetroConfig.getInstance().setOnlyNewCode(true);
        final CountDownLatch latch = base.hold();
        try {
            open("Shop.java", SHOP);
            live().follow(follower);
            rest();
            assertTrue(follower.states.toString(), follower.states.stream().allMatch(state -> state.metrics() == null));
        } finally {
            latch.countDown();
        }
        waitFor("nothing is new", () -> follower.shows("Shop.java", 0));
        assertEquals(4, follower.last().newCode().all());

        myFixture.getEditor().getCaretModel().moveToOffset(SHOP.lastIndexOf("return a;"));
        myFixture.type("a++; ");
        waitFor("the class and the method", () -> follower.shows("Shop.java", 2));
        NewCode.setOn(false);
        waitFor("all", () -> follower.shows("Shop.java", 3));
    }

    public void testWhileTheIdeIndexesItSaysSoAndThenComeTheValues() {
        open("Shop.java", SHOP);
        DumbModeTestUtils.runInDumbModeSynchronously(getProject(), () -> {
            live().follow(follower);
            waitFor("indexing", () -> follower.last() != null && follower.last().kind() == FileState.Kind.INDEXING);
        });
        waitFor("the values", () -> follower.shows("Shop.java", 3));
    }

    public void testItFollowsTheProfileAndTheAcceptedValues() {
        open("Shop.java", SHOP);
        live().follow(follower);
        waitFor("the values of the file", () -> follower.shows("Shop.java", 3));

        ProjectBaseline.getInstance(getProject()).accept(
                List.of(new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.branchy(int)", 12, null)));
        waitFor("accepted", () -> follower.shows("Shop.java", 2));

        final String before = follower.last().metrics().profileName();
        MetricsProfileRepository.getInstance()
                .setSelectedProfile(Profiles.prebuilt("complexity"));
        waitFor("another profile", () -> !before.equals(follower.last().metrics().profileName()));
    }

    public void testTheCaretIsToldWhileTheValuesAreThoseOfTheCode() {
        open("Shop.java", SHOP);
        live().follow(follower);
        waitFor("the values of the file", () -> follower.shows("Shop.java", 3));
        final int offset = SHOP.indexOf("branchy");
        myFixture.getEditor().getCaretModel().moveToOffset(offset);
        assertEquals(List.of(offset), follower.carets);
        assertEquals(offset, live().caretIn(follower.last()));

        follower.carets.clear();
        myFixture.type("x");
        assertEquals("the offsets are of another code until it is measured", List.of(), follower.carets);
    }

    // Nothing is measured for nobody: the tab is hidden and the widget is not in the status bar
    public void testNobodyIsToldAfterLeaving() {
        open("Shop.java", SHOP);
        live().follow(follower);
        waitFor("the values of the file", () -> follower.shows("Shop.java", 3));
        live().leave(follower);
        follower.states.clear();
        myFixture.getEditor().getCaretModel().moveToOffset(SHOP.indexOf("if (a == 0)"));
        myFixture.type("a++; ");
        rest();
        assertEquals(List.of(), follower.states);

        live().follow(follower);
        waitFor("it starts again", () -> follower.shows("Shop.java", 3));
    }

    public void testTheSecondFollowerGetsWhatIsKnownAndTheMetricsItWants() {
        open("Shop.java", SHOP);
        live().follow(follower);
        waitFor("the values of the file", () -> follower.shows("Shop.java", 3));
        final int judged = follower.last().metrics().elements().getFirst().values().size();
        final Recorder second = new Recorder();
        second.everyMetric = true;
        live().follow(second);
        try {
            assertEquals("at once", 1, second.states.size());
            waitFor("every metric",
                    () -> second.last().metrics().elements().getFirst().values().size() > judged);
            assertEquals("for both", second.last(), follower.last());
        } finally {
            live().leave(second);
        }
    }

    // Closed while its values are on their way
    public void testTheValuesOfAClosedFileDoNotComeBack() {
        live().follow(follower);
        waitFor("no file", () -> follower.last() != null && follower.last().kind() == FileState.Kind.NO_EDITOR);
        final StringBuilder text = new StringBuilder("package p;\n\npublic class Big {\n");
        for (int i = 0; i < 3000; i++) {
            text.append(branches("m" + i, 5));
        }
        final PsiFile file = open("Big.java", text.append("}\n").toString());
        // told to wait: the values are being read
        waitFor("the file", () -> follower.last().kind() == FileState.Kind.MEASURING);
        FileEditorManager.getInstance(getProject()).closeFile(file.getVirtualFile());
        waitFor("no file again", () -> follower.last().kind() == FileState.Kind.NO_EDITOR);
        final int told = follower.states.size();
        final long end = System.currentTimeMillis() + 5_000;
        PlatformTestUtil.waitWithEventsDispatching("the time to pass", () -> System.currentTimeMillis() > end, 10);
        assertEquals(follower.states.subList(told, follower.states.size()).toString(), FileState.Kind.NO_EDITOR,
                follower.last().kind());
        assertEquals("the hidden values are not told", told, follower.states.size());
    }
}
