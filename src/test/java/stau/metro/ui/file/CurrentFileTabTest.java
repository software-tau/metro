package stau.metro.ui.file;

import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.StatusBarWidgetFactory;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.toolWindow.ToolWindowHeadlessManagerImpl;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import stau.metro.testutil.Languages;

import javax.swing.JLabel;
import java.util.List;
import java.util.Objects;

/// The tab of the current file in the tool window and its number in the status bar.
public class CurrentFileTabTest extends FileFixture {

    private static CurrentFilePanel panelOf(Content content) {
        return (CurrentFilePanel) content.getComponent();
    }

    private Content tab() {
        final ToolWindow toolWindow = new ToolWindowHeadlessManagerImpl.MockToolWindow(getProject());
        Disposer.register(getTestRootDisposable(), toolWindow.getDisposable());
        final Content results = ContentFactory.getInstance().createContent(new JLabel("results"), "results", false);
        toolWindow.getContentManager().addContent(results);
        CurrentFileTab.addTo(toolWindow);
        final Content tab = toolWindow.getContentManager().getContent(0);
        assertSame("before the others", tab, CurrentFileTab.find(toolWindow.getContentManager()));
        assertFalse(CurrentFileTab.isIn(results));
        assertFalse(tab.isCloseable());
        return tab;
    }

    // Until it is on screen it costs nothing
    public void testItFollowsTheFileWhileItIsShown() {
        final CurrentFilePanel panel = panelOf(tab());
        myFixture.openFileInEditor(myFixture.addFileToProject("p/Shop.java", SHOP).getVirtualFile());
        assertNull(panel.getView());
        assertNull(panel.getMessage());

        panel.showNotify();
        PlatformTestUtil.waitWithEventsDispatching("the values", () -> panel.getView() != null, 30);
        assertEquals(4, panel.getView().getElements().getModel().getSize());
        assertSame(panel.getView().getElements(), panel.getPreferredFocus());

        Languages.english(() -> {
            myFixture.openFileInEditor(myFixture.addFileToProject("notes.txt", "").getVirtualFile());
            PlatformTestUtil.waitWithEventsDispatching("the message", () -> panel.getMessage() != null, 30);
            assertNull(panel.getView());
            assertEquals("who comes with the keyboard gets the message, and a screen reader reads it",
                    panel.getMessage(), panel.getPreferredFocus().getAccessibleContext().getAccessibleName());
            assertTrue(panel.getPreferredFocus().isFocusable());
        });
        panel.hideNotify();
    }

    public void testTheWidgetIsRegisteredWithItsName() {
        final StatusBarWidgetFactory factory = StatusBarWidgetFactory.EP_NAME.getExtensionList().stream()
                .filter(each -> each instanceof CurrentFileWidgetFactory).findFirst().orElseThrow();
        assertEquals("StauMetro.CurrentFile", factory.getId());
        assertEquals("the id of plugin.xml is that of the factory", factory,
                StatusBarWidgetFactory.EP_NAME.getByKey("StauMetro.CurrentFile", CurrentFileTabTest.class,
                        StatusBarWidgetFactory::getId));
        Languages.english(() -> assertEquals("Stau Metro: Current File", factory.getDisplayName()));
        Languages.spanish(() -> assertEquals("Stau Metro: Fichero actual", factory.getDisplayName()));
        assertTrue(factory.isAvailable(getProject()));
    }

    public void testTheWidgetSaysTheNumberAndTheWorstElement() {
        final CurrentFileWidget widget = new CurrentFileWidget(getProject());
        Disposer.register(getTestRootDisposable(), widget);
        final JLabel label = (JLabel) widget.getComponent();
        assertFalse("nothing is known yet", label.isVisible());

        final FileState shop = stateOf(myFixture.configureByText("Shop.java", SHOP), false);
        Languages.english(() -> {
            widget.fileChanged(shop);
            assertEquals(List.of("Shop.java: 3 of 4 elements beyond a threshold",
                            "With errors: 1 · with warnings: 2",
                            "Worst: Shop.tangled(int), Cyclomatic Complexity 22 > 20, and 1 more",
                            "Click to see its metrics"),
                    CurrentFileWidget.tooltip(shop));
            assertEquals("Stau Metro. Shop.java: 3 of 4 elements beyond a threshold. With errors: 1 · with warnings: 2",
                    label.getAccessibleContext().getAccessibleName());
        });
        assertTrue(label.isVisible());
        assertEquals("3", label.getText());

        widget.fileChanged(stateOf(myFixture.configureByText("Fine.java", "class Fine {}"), false));
        assertTrue(label.isVisible());
        assertEquals("0", label.getText());

        for (final FileState without : List.of(FileState.NO_EDITOR,
                FileState.of(FileState.Kind.OTHER_LANGUAGE, Objects.requireNonNull(shop.file())),
                stateOf(myFixture.configureByText("Empty.java", ""), false))) {
            widget.fileChanged(without);
            assertFalse(without.kind().toString(), label.isVisible());
        }
    }
}
