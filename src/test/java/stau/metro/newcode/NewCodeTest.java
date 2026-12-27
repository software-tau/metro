package stau.metro.newcode;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInspection.InspectionEngine;
import com.intellij.codeInspection.InspectionManager;
import com.intellij.codeInspection.ex.LocalInspectionToolWrapper;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.changes.ChangesFixture;
import stau.metro.editor.ThresholdInspection;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.Languages;

import com.intellij.codeInsight.hints.declarative.HintFormat;
import com.intellij.codeInsight.hints.declarative.InlayPayload;
import com.intellij.codeInsight.hints.declarative.InlayPosition;
import com.intellij.codeInsight.hints.declarative.InlayTreeSink;
import com.intellij.codeInsight.hints.declarative.OwnBypassCollector;
import com.intellij.codeInsight.hints.declarative.PresentationTreeBuilder;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import org.jetbrains.annotations.NotNull;
import stau.metro.editor.MetricsInlayHintsProvider;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/// Which code is new, and what the editor shows with the option Only New Code ([NewCode]).
public class NewCodeTest extends ChangesFixture {

    private static final String PACKAGE = "package p;\n\n";
    private static final String BEFORE =
            PACKAGE + type("Shop", method("old", 12, "x"), method("touched", 12, "y"));

    private FakeBase base;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        base = FakeBase.install(getTestRootDisposable());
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

    // The new code of the open file, once it is known
    private NewCode.InFile code() {
        final NewCode.InFile[] found = {null};
        PlatformTestUtil.waitWithEventsDispatching("the version to compare with", () -> {
            found[0] = ReadAction.computeBlocking(() -> NewCode.getInstance(getProject()).of(myFixture.getFile()));
            return found[0].state() != NewCode.State.PENDING;
        }, 30);
        return found[0];
    }

    private boolean isNew(NewCode.InFile code, String part) {
        final int start = myFixture.getFile().getText().indexOf(part);
        assertTrue(part, start >= 0);
        return code.includes(TextRange.from(start, part.length()));
    }

    private void replace(String text, String with) {
        final var document = myFixture.getEditor().getDocument();
        final int start = document.getText().indexOf(text);
        WriteCommandAction.runWriteCommandAction(getProject(),
                () -> document.replaceString(start, start + text.length(), with));
        PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
    }

    private List<String> problems() {
        return Languages.english(() -> myFixture.doHighlighting().stream()
                .filter(info -> ThresholdInspection.SHORT_NAME.equals(info.getInspectionToolId()))
                .map(HighlightInfo::getText).toList());
    }

    public void testTheLinesThatChangedAreNewAlsoWithoutSaving() {
        // what is known is kept only while the option is on, and the test before may have asked for another reading
        StauMetroConfig.getInstance().setOnlyNewCode(true);
        base.was(null, BEFORE);
        myFixture.configureByText("Shop.java", BEFORE);
        assertEquals(NewCode.State.KNOWN, code().state());
        assertNull(code().branch());
        assertFalse(isNew(code(), BEFORE.substring(PACKAGE.length())));

        replace("yStep3", "zStep3");
        assertTrue(isNew(code(), "int touched"
                + myFixture.getFile().getText().split("int touched", 2)[1]));
        assertFalse(isNew(code(), "int old(int a) {\n        if (a == x0) { a += xStep0; }"));
        assertEquals("the text is read once, however much the code changes", 1, base.read());
    }

    public void testAFileThatWasNotThereIsAllNew() {
        base.was("main", null);
        myFixture.configureByText("Shop.java", BEFORE);
        assertEquals("main", code().branch());
        assertTrue(isNew(code(), "int old"));
    }

    public void testAFileThatNothingCanBeToldOfIsShownWhole() {
        myFixture.configureByText("Shop.java", BEFORE);
        assertEquals(NewCode.State.NOT_IN_VCS, code().state());
        assertTrue(isNew(code(), "int old"));

        base.fails();
        myFixture.configureByText("Till.java", BEFORE);
        assertEquals(NewCode.State.UNREADABLE, code().state());
        assertTrue(isNew(code(), "int old"));
    }

    public void testAnotherVersionToCompareWithTakesThePlaceOfTheOneKnown() {
        base.was(null, BEFORE);
        myFixture.configureByText("Shop.java", BEFORE);
        assertFalse(isNew(code(), "int old"));
        base.was("main", BEFORE.replace("int old", "long old"));
        NewCode.versionsChanged(getProject());
        PlatformTestUtil.waitWithEventsDispatching("the other version", () -> "main".equals(code().branch()), 30);
        assertTrue(isNew(code(), "int old"));
        final int read = base.read();
        // the same version again
        NewCode.versionsChanged(getProject());
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        assertEquals(read, base.read());
    }

    public void testTheInspectionReportsOnlyTheNewCodeInTheEditor() {
        base.was(null, BEFORE);
        myFixture.enableInspections(new ThresholdInspection());
        myFixture.configureByText("Shop.java", BEFORE.replace("yStep3", "zStep3"));
        assertEquals("without the option", List.of("Shop", "old", "touched"), problems());

        NewCode.setOn(true);
        code();
        assertEquals(List.of("Shop", "touched"), problems());

        NewCode.setOn(false);
        assertEquals(List.of("Shop", "old", "touched"), problems());
    }

    public void testTheHintsAreOnlyOfTheNewCode() {
        base.was(null, BEFORE);
        myFixture.configureByText("Shop.java", BEFORE.replace("yStep3", "zStep3"));
        assertEquals("its two methods", 2, hints());
        NewCode.setOn(true);
        code();
        assertEquals("the method that changed", 1, hints());
    }

    // How many elements have a hint of their cyclomatic complexity
    private int hints() {
        final int[] count = {0};
        final var collector = (OwnBypassCollector) new MetricsInlayHintsProvider()
                .createCollector(myFixture.getFile(), myFixture.getEditor());
        collector.collectHintsForFile(myFixture.getFile(), new InlayTreeSink() {
            @Override
            public void addPresentation(@NotNull InlayPosition position, List<InlayPayload> payloads, String tooltip,
                                        @NotNull HintFormat format,
                                        @NotNull Function1<? super PresentationTreeBuilder, Unit> builder) {
                count[0]++;
            }

            @Override
            public void whenOptionEnabled(@NotNull String id, @NotNull Function0<Unit> block) {
                if (id.equals("method.cc")) {
                    block.invoke();
                }
            }
        });
        return count[0];
    }

    // Until it is known what is new the editor is quiet, and then it is highlighted again
    public void testTheEditorIsQuietUntilTheVersionIsRead() {
        base.was(null, BEFORE);
        final CountDownLatch latch = base.hold();
        try {
            NewCode.setOn(true);
            myFixture.enableInspections(new ThresholdInspection());
            myFixture.configureByText("Shop.java", BEFORE.replace("yStep3", "zStep3"));
            assertEquals(List.of(), problems());
        } finally {
            latch.countDown();
        }
        code();
        assertEquals(List.of("Shop", "touched"), problems());
    }

    // Inspect Code, and the check of the CI, look at all the code
    public void testABatchInspectionReportsAllTheCode() {
        base.was(null, BEFORE);
        NewCode.setOn(true);
        final ThresholdInspection inspection = new ThresholdInspection();
        myFixture.configureByText("Shop.java", BEFORE);
        code();
        final var problems = InspectionEngine.runInspectionOnFile(myFixture.getFile(),
                new LocalInspectionToolWrapper(inspection),
                InspectionManager.getInstance(getProject()).createNewGlobalContext());
        assertEquals(List.of("Shop", "old", "touched"),
                problems.stream().map(problem -> problem.getPsiElement().getText()).toList());
    }
}
