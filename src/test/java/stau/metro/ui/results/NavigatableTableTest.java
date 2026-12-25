package stau.metro.ui.results;

import com.intellij.ide.ui.UISettings;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.CustomizedDataContext;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.keymap.KeymapUtil;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.settings.StauMetroConfig;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static stau.metro.testutil.Languages.english;

/**
 * Edit Source (F4, Enter), View Source and autoscroll open the elements of the selected rows of a results table.
 */
public class NavigatableTableTest extends BasePlatformTestCase {

    private final List<String> navigations = new ArrayList<>();
    private final Navigatable e0 = new RecordingNavigatable("e0");
    private final Navigatable e2 = new RecordingNavigatable("e2");
    // What the table says of the rows that it cannot open
    private final List<String> said = new ArrayList<>();
    private @Nullable String why = null;
    private NavigatableTable table;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        // Row 1 stands for an element that no longer exists: its locator finds nothing. Rows 3 and 4 stand for
        // Total and Average: they have no locator
        table = new NavigatableTable() {
            @Override
            protected @Nullable Supplier<@Nullable Navigatable> locate(int viewRow) {
                return switch (viewRow) {
                    case 0 -> () -> e0;
                    case 2 -> () -> e2;
                    case 1 -> () -> null;
                    default -> null;
                };
            }

            @Override
            protected @Nullable String whyNotOpened(int viewRow) {
                return viewRow == 1 ? why : null;
            }

            @Override
            void warn(@NotNull Point point, @NotNull String text) {
                said.add(text);
            }
        };
        table.setModel(new DefaultTableModel(5, 1));
    }

    private static Navigatable @Nullable [] targets(JTable table) {
        return CustomizedDataContext.withSnapshot(DataContext.EMPTY_CONTEXT,
                sink -> sink.uiDataSnapshot((UiDataProvider) table)).getData(CommonDataKeys.NAVIGATABLE_ARRAY);
    }

    public void testSelectedRowsAreTheTargetsOfEditSource() {
        table.setRowSelectionInterval(0, 2);
        final Navigatable[] targets = targets(table);
        assertNotNull("the deferred targets must be resolved when the data is asked for", targets);
        assertEquals(List.of(e0, e2), Arrays.asList(targets));
    }

    // The snapshot runs on every key press: it reads the rows, and only asking for the data resolves the pointers
    public void testTargetsAreResolvedOnlyWhenTheDataIsAskedFor() {
        final int[] located = {0};
        final int[] resolved = {0};
        final NavigatableTable counting = new NavigatableTable() {
            @Override
            protected @Nullable Supplier<@Nullable Navigatable> locate(int viewRow) {
                located[0]++;
                if (viewRow == 1) {
                    return null;   // a row without an element, like Total and Average
                }
                return () -> {
                    resolved[0]++;
                    return viewRow == 0 ? e0 : e2;
                };
            }
        };
        counting.setModel(new DefaultTableModel(3, 1));
        counting.setRowSelectionInterval(0, 2);

        final DataContext context = CustomizedDataContext.withSnapshot(DataContext.EMPTY_CONTEXT,
                sink -> sink.uiDataSnapshot((UiDataProvider) counting));
        assertEquals("the snapshot reads the selected rows", 3, located[0]);
        assertEquals("selecting must not resolve the pointers", 0, resolved[0]);

        final Navigatable[] targets = context.getData(CommonDataKeys.NAVIGATABLE_ARRAY);
        assertNotNull(targets);
        assertEquals(List.of(e0, e2), Arrays.asList(targets));
        assertEquals(2, resolved[0]);   // the two selected rows with a locator
    }

    // Edit Source navigates in the EDT without a read action: a PSI element is turned into a file position while the
    // data is resolved. Navigating 3000 selected methods as PSI failed the read access assertion, and so did turning
    // them into positions: Enter asks for the data in the EDT without a read action, so it is asked for here from a
    // thread that has none either
    public void testPsiElementsAreGivenAsFilePositions() throws Exception {
        final PsiFile file = myFixture.configureByText("A.java", "class A { void m() {} }");
        final PsiMethod method = ((PsiJavaFile) file).getClasses()[0].getMethods()[0];
        final NavigatableTable psiTable = new NavigatableTable() {
            @Override
            protected @Nullable Supplier<@Nullable Navigatable> locate(int viewRow) {
                return () -> method;
            }
        };
        psiTable.setModel(new DefaultTableModel(1, 1));
        psiTable.setRowSelectionInterval(0, 0);

        final DataContext context = CustomizedDataContext.withSnapshot(DataContext.EMPTY_CONTEXT,
                sink -> sink.uiDataSnapshot((UiDataProvider) psiTable));
        final Navigatable[] targets = ApplicationManager.getApplication()
                .executeOnPooledThread(() -> context.getData(CommonDataKeys.NAVIGATABLE_ARRAY))
                .get(10, TimeUnit.SECONDS);
        assertNotNull(targets);
        assertEquals(1, targets.length);
        final OpenFileDescriptor position = assertInstanceOf(targets[0], OpenFileDescriptor.class);
        assertEquals(file.getVirtualFile(), position.getFile());
        assertEquals(method.getTextOffset(), position.getOffset());
    }

    // Enter on thousands of methods opened every one in the EDT, one after another, and froze the IDE for over half a
    // minute, only for the editor to close all but its last tabs: one position per file, and no more than the tabs
    public void testOnePositionPerFileAndNoMoreThanTheEditorTabs() {
        final PsiJavaFile a = (PsiJavaFile) myFixture.addFileToProject("A.java", "class A { void m1() {} void m2() {} }");
        final PsiJavaFile b = (PsiJavaFile) myFixture.addFileToProject("B.java", "class B { void m() {} }");
        final PsiMethod[] inA = a.getClasses()[0].getMethods();
        final PsiMethod inB = b.getClasses()[0].getMethods()[0];
        final List<PsiMethod> methods = List.of(inA[0], inA[1], inB);
        final NavigatableTable psiTable = new NavigatableTable() {
            @Override
            protected @Nullable Supplier<@Nullable Navigatable> locate(int viewRow) {
                return () -> methods.get(viewRow);
            }
        };
        psiTable.setModel(new DefaultTableModel(3, 1));
        psiTable.setRowSelectionInterval(0, 2);

        final UISettings settings = UISettings.getInstance();
        final int tabLimit = settings.getEditorTabLimit();
        try {
            settings.setEditorTabLimit(10);
            final Navigatable[] targets = targets(psiTable);
            assertNotNull(targets);
            assertEquals("the first method of each file", List.of(inA[0].getTextOffset(), inB.getTextOffset()),
                    Arrays.stream(targets).map(t -> ((OpenFileDescriptor) t).getOffset()).toList());
            assertEquals(b.getVirtualFile(), ((OpenFileDescriptor) targets[1]).getFile());

            settings.setEditorTabLimit(1);
            final Navigatable[] capped = targets(psiTable);
            assertNotNull(capped);
            assertEquals(1, capped.length);
            assertEquals(a.getVirtualFile(), ((OpenFileDescriptor) capped[0]).getFile());
        } finally {
            settings.setEditorTabLimit(tabLimit);
        }
    }

    public void testRowsWhoseElementIsGoneGiveNoTarget() {
        table.setRowSelectionInterval(1, 1);
        assertNull(targets(table));
    }

    public void testNoSelectionGivesNoTarget() {
        table.clearSelection();
        assertNull(targets(table));
    }

    public void testOpenNavigatesTheRow() {
        table.open(2, true);
        assertEquals(List.of("e2 focus"), navigations);
        table.open(1, true);
        assertEquals(List.of("e2 focus"), navigations);
    }

    public void testEnterOpensTheSelectionWithTheFocus() {
        table.setRowSelectionInterval(0, 2);
        pressEnter();
        assertEquals(List.of("e0 focus", "e2 focus"), navigations);
        assertEquals(List.of(0, 1, 2), Arrays.stream(table.getSelectedRows()).boxed().toList());
    }

    public void testEnterOnARowWithoutAnElementMovesToTheNextRow() {
        table.setRowSelectionInterval(1, 1);
        table.setColumnSelectionInterval(0, 0);   // a click selects a cell, and the table moves from it
        pressEnter();
        assertEquals(List.of(), navigations);
        assertEquals(List.of(2), Arrays.stream(table.getSelectedRows()).boxed().toList());
    }

    // Nothing happened: neither the editor opened nor did the table say why
    public void testARowThatCannotBeOpenedSaysWhyOnlyWhenAskedFor() {
        why = "gone";
        table.open(0, true);
        table.open(3, true);
        table.setRowSelectionInterval(1, 1);
        table.openLeadRow(false);
        assertEquals("nor does autoscroll", List.of(), said);

        table.open(1, true);
        assertEquals(List.of("gone"), said);

        pressEnter();
        assertEquals(List.of("gone", "gone"), said);
        assertEquals("the row stays selected", List.of(1),
                Arrays.stream(table.getSelectedRows()).boxed().toList());
    }

    // A module, a file type and the project never open anything: nothing is missing there
    public void testWhyTheCodeOfAnElementIsMissing() {
        english(() -> {
            assertEquals("The code of this element is no longer in the project",
                    NavigatableTable.missingCode(MetricLevel.METHOD, true));
            assertEquals("This element is only in the results compared with, so it has no code to open",
                    NavigatableTable.missingCode(MetricLevel.PACKAGE, false));
            assertNull(NavigatableTable.missingCode(MetricLevel.MODULE, true));
            assertNull(NavigatableTable.missingCode(MetricLevel.FILE_TYPE, true));
            assertNull(NavigatableTable.missingCode(MetricLevel.PROJECT, false));
        });
    }

    public void testEnterOnASummaryRowMovesToTheNextRow() {
        table.setRowSelectionInterval(3, 3);
        table.setColumnSelectionInterval(0, 0);
        pressEnter();
        assertEquals(List.of(), navigations);
        assertEquals(List.of(4), Arrays.stream(table.getSelectedRows()).boxed().toList());
    }

    private void pressEnter() {
        final Object binding =
                table.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        assertNotNull("no binding for Enter in the focused input map", binding);
        table.getActionMap().get(binding).actionPerformed(new ActionEvent(table, ActionEvent.ACTION_PERFORMED, null));
    }

    public void testAutoscrollOpensTheLeadRowWithoutTheFocus() {
        final ResultsAutoscroll autoscroll = new ResultsAutoscroll();
        table.setRowSelectionInterval(0, 2);   // lead 2
        autoscroll.scrollToSource(table);
        assertEquals(List.of("e2 no focus"), navigations);
        table.clearSelection();
        autoscroll.scrollToSource(table);
        assertEquals(List.of("e2 no focus"), navigations);
        table.setRowSelectionInterval(1, 1);
        autoscroll.scrollToSource(table);
        assertEquals(List.of("e2 no focus"), navigations);
    }

    // R2-7: the table selecting again what sorting or new rows deselected opens nothing; the user's next choice does
    public void testAutoscrollDoesNotFollowARestoredSelection() {
        final ResultsAutoscroll autoscroll = new ResultsAutoscroll();
        table.setRowSelectionInterval(0, 0);
        table.restoreSelection(() -> {
            table.clearSelection();
            table.setRowSelectionInterval(2, 2);
        });
        autoscroll.scrollToSource(table);
        keepDispatchingFor(500);   // from 263 navigation is asynchronous: only a quiet period shows that none came
        assertEquals(List.of(), navigations);

        table.setRowSelectionInterval(0, 0);
        autoscroll.scrollToSource(table);
        PlatformTestUtil.waitWithEventsDispatching("autoscroll did not open the row", () -> !navigations.isEmpty(), 10);
        assertEquals(List.of("e0 no focus"), navigations);
    }

    private static void keepDispatchingFor(long millis) {
        final long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        while (System.nanoTime() < end) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        }
    }

    public void testAutoscrollModeIsTheSetting() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final boolean autoscroll = config.isAutoscroll();
        final ResultsAutoscroll handler = new ResultsAutoscroll();
        try {
            config.setAutoscroll(true);
            assertTrue(handler.isAutoScrollMode());
            config.setAutoscroll(false);
            assertFalse(handler.isAutoScrollMode());
        } finally {
            config.setAutoscroll(autoscroll);
        }
    }

    private final class RecordingNavigatable implements Navigatable {
        private final String name;

        RecordingNavigatable(String name) {
            this.name = name;
        }

        @Override
        public void navigate(boolean requestFocus) {
            navigations.add(name + (requestFocus ? " focus" : " no focus"));
        }

        @Override
        public boolean canNavigate() {
            return true;
        }

        @Override
        public boolean canNavigateToSource() {
            return true;
        }
    }

    // RES-10: the item of the menu of a row does what Edit Source does with it, and is disabled for a row without code
    public void testJumpToSourceOpensTheSelectedRows() {
        final JumpToSourceAction jump = new JumpToSourceAction();
        assertEquals(ActionUpdateThread.BGT, jump.getActionUpdateThread());
        assertEquals(KeymapUtil.getFirstKeyboardShortcutText(IdeActions.ACTION_EDIT_SOURCE),
                KeymapUtil.getFirstKeyboardShortcutText(jump));

        table.setRowSelectionInterval(1, 1);
        assertFalse(updated(jump).getPresentation().isEnabled());
        table.setRowSelectionInterval(3, 3);
        assertFalse(updated(jump).getPresentation().isEnabled());

        table.setRowSelectionInterval(2, 2);
        final AnActionEvent event = updated(jump);
        assertTrue(event.getPresentation().isEnabled());
        navigations.clear();
        jump.actionPerformed(event);
        assertEquals(1, navigations.size());
        assertTrue(navigations.toString(), navigations.get(0).contains("e2"));
    }

    private AnActionEvent updated(JumpToSourceAction jump) {
        final AnActionEvent event = TestActionEvent.createTestEvent(jump, CustomizedDataContext.withSnapshot(
                DataContext.EMPTY_CONTEXT, sink -> sink.uiDataSnapshot((UiDataProvider) table)));
        jump.update(event);
        return event;
    }
}
