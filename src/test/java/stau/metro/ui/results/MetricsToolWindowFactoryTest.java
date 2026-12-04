package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.wm.RegisterToolWindowTask;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.content.ContentManager;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;

import javax.swing.*;
import java.util.List;

public class MetricsToolWindowFactoryTest extends BasePlatformTestCase {

    private static final String EMPTY_STATE_WINDOW = "StauMetro.EmptyStateTest";

    private ToolWindow toolWindow;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        // Its own tool window: the one of the other tests must not keep an empty state
        toolWindow = ToolWindowManager.getInstance(getProject()).registerToolWindow(
                RegisterToolWindowTask.closable(EMPTY_STATE_WINDOW, AllIcons.Toolwindows.ToolWindowFind));
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            toolWindow.remove();
        } finally {
            super.tearDown();
        }
    }

    public void testAProjectWithJavaSourcesGetsTheToolWindowFromTheStart() {
        assertTrue(new MetricsToolWindowFactory().shouldBeAvailable(getProject()));
    }

    public void testAProjectWithoutSourceRootsGetsItOnlyWithResults() {
        final List<String> removed = removeSourceFolders();
        try {
            assertFalse(new MetricsToolWindowFactory().shouldBeAvailable(getProject()));
        } finally {
            restoreSourceFolders(removed);
        }
        assertTrue(new MetricsToolWindowFactory().shouldBeAvailable(getProject()));
    }

    public void testTheToolWindowStartsWithTheEmptyStateThatOffersToCalculate() {
        new MetricsToolWindowFactory().createToolWindowContent(getProject(), toolWindow);

        final ContentManager contents = toolWindow.getContentManager();
        assertEquals(1, contents.getContentCount());
        assertTrue(contents.getContent(0).getComponent() instanceof EmptyResultsPanel);
        assertFalse(contents.getContent(0).isCloseable());
        final String text = ((EmptyResultsPanel) contents.getContent(0).getComponent()).getEmptyText().toString();
        assertTrue(text, text.contains(MetroBundle.message("toolwindow.empty.text")));
        assertTrue(text, text.contains(MetroBundle.message("action.StauMetro.CalculateMetrics.text")));
    }

    public void testTheEmptyStateGoesWithTheFirstResultsAndComesBackWithTheLastOnes() {
        new MetricsToolWindowFactory().createToolWindowContent(getProject(), toolWindow);
        final ContentManager contents = toolWindow.getContentManager();

        final Content first = result("first");
        final Content second = result("second");
        contents.addContent(first);
        assertEquals(List.of(first), List.of(contents.getContents()));
        contents.addContent(second);
        assertEquals(List.of(first, second), List.of(contents.getContents()));

        contents.removeContent(first, true);
        assertEquals(List.of(second), List.of(contents.getContents()));
        contents.removeContent(second, true);
        assertEquals(1, contents.getContentCount());
        assertTrue(contents.getContent(0).getComponent() instanceof EmptyResultsPanel);
    }

    public void testTheEmptyStateTextFollowsTheLanguageOfThePlugin() {
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            final String text = new EmptyResultsPanel().getEmptyText().toString();
            assertTrue(text, text.contains("Stau Metro mide el tamaño"));
            assertTrue(text, text.contains("Calcular métricas..."));
            return null;
        });
        StauLocale.withOverride(java.util.Locale.ENGLISH, () -> {
            final String text = new EmptyResultsPanel().getEmptyText().toString();
            assertTrue(text, text.contains("Stau Metro measures the size"));
            assertTrue(text, text.contains("Calculate Metrics..."));
            return null;
        });
    }

    private static Content result(String name) {
        return ContentFactory.getInstance().createContent(new JPanel(), name, false);
    }

    private List<String> removeSourceFolders() {
        final List<String> urls = new java.util.ArrayList<>();
        ModuleRootModificationUtil.updateModel(getModule(), model -> {
            for (final var entry : model.getContentEntries()) {
                for (final var folder : entry.getSourceFolders()) {
                    urls.add(folder.getUrl());
                    entry.removeSourceFolder(folder);
                }
            }
        });
        assertFalse("The fixture has a source root", urls.isEmpty());
        return urls;
    }

    private void restoreSourceFolders(List<String> urls) {
        ModuleRootModificationUtil.updateModel(getModule(), model -> {
            for (final var entry : model.getContentEntries()) {
                for (final String url : urls) {
                    entry.addSourceFolder(url, false);
                }
            }
        });
    }
}
