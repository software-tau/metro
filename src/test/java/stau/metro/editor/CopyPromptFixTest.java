package stau.metro.editor;

import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.psi.PsiFile;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.util.List;

/// Copy as AI Prompt from a problem of the inspection ([CopyPromptFix]): the prompt has the element with all of its
/// values beyond a threshold and its code, in Java and in Kotlin.
public class CopyPromptFixTest extends MetricTestCase {

    private static final String JAVA = "package p;\n\npublic class Shop {\n"
            + MetricHintsTest.javaBranches("branchy", 11) + "\n" + MetricHintsTest.javaBranches("tangled", 21) + "}\n";
    private static final String KOTLIN = "package p\n\nclass Shop {\n"
            + MetricHintsTest.kotlinBranches("branchy", 11) + "\n" + MetricHintsTest.kotlinBranches("tangled", 21)
            + "}\n";
    private static final String FIX = "Copy as AI Prompt";

    @Override
    protected void tearDown() throws Exception {
        try {
            // the light project is shared by the tests
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    private static void quick(Runnable work) {
        Profiles.withSelected(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK),
                () -> Languages.english(work));
    }

    private void open(String name, String text) {
        final PsiFile file = myFixture.addFileToProject("p/" + name, text);
        myFixture.configureFromExistingVirtualFile(file.getVirtualFile());
        myFixture.enableInspections(new ThresholdInspection());
        myFixture.doHighlighting();
    }

    // The clipboard once the fix of the element has ended
    private @NotNull String copied(String name) {
        CopyPasteManager.getInstance().setContents(new StringSelection("nothing"));
        myFixture.getEditor().getCaretModel().moveToOffset(getFile().getText().indexOf(name) + 1);
        myFixture.launchAction(myFixture.findSingleIntention(FIX));
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
        return CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor);
    }

    private static void assertHas(String prompt, String... parts) {
        for (final String part : parts) {
            assertTrue(part + "\n in \n" + prompt, prompt.contains(part));
        }
    }

    public void testAMethodInJava() {
        quick(() -> {
            open("Shop.java", JAVA);
            final String prompt = copied("tangled");
            assertHas(prompt, "Refactor the method `p.Shop.tangled(int)` to bring",
                    "It is in `p/Shop.java`, lines ",
                    "\n- Cyclomatic Complexity: 22 (warning > 10, error > 20). ",
                    "\n- Cognitive Complexity: 21 (warning > 15, error > 25). ",
                    "\n```java\nint tangled(int a) {\n",
                    "`get_file_code_metrics`");
            assertFalse("only the code of the element", prompt.contains("branchy"));
            assertFalse("no absolute path", prompt.contains(getProject().getBasePath()));
        });
        assertEquals("the code does not change", JAVA, getFile().getText());
    }

    public void testAMethodInKotlin() {
        quick(() -> {
            open("Shop.kt", KOTLIN);
            assertHas(copied("tangled"), "Refactor the method `p.Shop.tangled(Int)` to bring",
                    "It is in `p/Shop.kt`, lines ", "- Cyclomatic Complexity: 22 ", "\n```kotlin\nfun tangled(a: Int)");
        });
    }

    public void testAClass() {
        quick(() -> {
            open("Shop.java", JAVA);
            assertHas(copied("Shop"), "Refactor the class `p.Shop` to bring", "- Weighted Method Complexity: 34 ",
                    "\n```java\npublic class Shop {\n");
        });
    }

    // One for the element, though it has two problems, and after all the others
    public void testItIsTheLastOfTheFixes() {
        quick(() -> {
            open("Shop.java", JAVA);
            myFixture.getEditor().getCaretModel().moveToOffset(JAVA.indexOf("tangled") + 1);
            final List<String> fixes = myFixture.getAvailableIntentions().stream().map(IntentionAction::getText)
                    .filter(text -> text.startsWith("Explain ") || text.startsWith("Accept ") || text.equals(FIX))
                    .toList();
            assertEquals(5, fixes.size());
            assertEquals(fixes.toString(), FIX, fixes.getLast());
        });
    }

    public void testTheValuesThatTheProjectAcceptsAreNotAskedFor() {
        quick(() -> {
            ProjectBaseline.getInstance(getProject()).accept(List.of(new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY,
                    "p.Shop.tangled(int)", 22, "a parser")));
            open("Shop.java", JAVA);
            final String prompt = copied("tangled");
            assertHas(prompt, "- Cognitive Complexity: 21 ");
            assertFalse(prompt, prompt.contains("Cyclomatic Complexity"));
        });
    }

    // Edited after the problem was found: nothing is copied, and what the clipboard had stays
    public void testWithoutValuesBeyondAThresholdNothingIsCopied() {
        quick(() -> {
            final PsiFile file = myFixture.addFileToProject("p/Calm.java", "package p; class Calm { void a() {} }");
            CopyPasteManager.getInstance().setContents(new StringSelection("mine"));
            EditorPrompt.copy(getProject(), () -> file, element -> element.name().equals("a()"), () -> null);
            NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
            assertEquals("mine", CopyPasteManager.getInstance().getContents(DataFlavor.stringFlavor));
        });
    }
}
