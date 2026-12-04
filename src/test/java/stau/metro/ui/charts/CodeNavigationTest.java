package stau.metro.ui.charts;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.SmartPointerManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

public class CodeNavigationTest extends BasePlatformTestCase {

    private PsiJavaFile file;
    private PsiMethod method;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        file = (PsiJavaFile) myFixture.addFileToProject("p/A.java", """
                package p;

                class A {
                    void first() {}

                    void second() {
                        int x = 1;
                    }
                }
                """);
        method = file.getClasses()[0].getMethods()[1];
    }

    public void testTheElementOpensInTheEditorAtItsPosition() {
        assertTrue(CodeNavigation.open(SmartPointerManager.getInstance(getProject())
                .createSmartPsiElementPointer(method)));
        // some platform lines open the editor off the event that asked for it
        PlatformTestUtil.waitWithEventsDispatching("the editor did not open",
                () -> FileEditorManager.getInstance(getProject()).getSelectedTextEditor() != null, 10);
        final Editor editor = FileEditorManager.getInstance(getProject()).getSelectedTextEditor();
        assertNotNull(editor);
        PlatformTestUtil.waitWithEventsDispatching("the caret did not move",
                () -> editor.getCaretModel().getOffset() == method.getTextOffset(), 10);
        assertEquals(file.getVirtualFile(), editor.getVirtualFile());
        assertEquals(method.getTextOffset(), editor.getCaretModel().getOffset());
    }

    public void testWithoutAPointerThereIsNothingToOpen() {
        assertFalse(CodeNavigation.open(null));
        assertNull(FileEditorManager.getInstance(getProject()).getSelectedTextEditor());
    }

    public void testAnElementThatIsGoneIsNotOpened() {
        final var pointer = SmartPointerManager.getInstance(getProject()).createSmartPsiElementPointer(method);
        com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(),
                () -> file.getClasses()[0].delete());
        assertFalse(CodeNavigation.open(pointer));
        assertNull(FileEditorManager.getInstance(getProject()).getSelectedTextEditor());
    }
}
