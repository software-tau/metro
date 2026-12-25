package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.wm.RegisterToolWindowTask;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowBalloonShowOptions;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.ServiceContainerUtil;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.toolWindow.ToolWindowHeadlessManagerImpl;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.content.ContentManager;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.StauLocale;
import stau.metro.testutil.Languages;

import javax.swing.*;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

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

    public void testRootsChangedOnABackgroundThreadUpdatesTheToolWindowOnTheEdt() throws Exception {
        // The headless tool window keeps no availability, so the threads of its changes are watched instead
        final List<Boolean> onEdt = new CopyOnWriteArrayList<>();
        final ToolWindow watched = (ToolWindow) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ToolWindow.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setAvailable")) {
                        onEdt.add(ApplicationManager.getApplication().isDispatchThread());
                    }
                    try {
                        return method.invoke(toolWindow, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });

        // As the workspace model does in 2026.2: off the EDT, where the tool window must not be touched
        ApplicationManager.getApplication()
                .executeOnPooledThread(() -> MetricsToolWindowFactory.rootsChangedIn(watched))
                .get(10, TimeUnit.SECONDS);
        assertEquals("Nothing changed off the EDT", List.of(), onEdt);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        assertEquals("Refreshed on the EDT", List.of(true), onEdt);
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

    public void testTheEmptyStateLeadsToTheHelpAndToTheSettings() {
        Languages.english(() -> {
            final String text = new EmptyResultsPanel().getEmptyText().toString();
            assertTrue(text, text.contains("Open the Stau Metro help"));
            assertTrue(text, text.contains("Open the Stau Metro settings"));
        });
        Languages.spanish(() -> {
            final String text = new EmptyResultsPanel().getEmptyText().toString();
            assertTrue(text, text.contains("Abrir la ayuda de Stau Metro"));
            assertTrue(text, text.contains("Abrir los ajustes de Stau Metro"));
        });
    }

    // The action of the link is disabled while the IDE indexes, and the platform runs a disabled action without a word
    public void testWhileIndexingTheLinkToCalculateSaysWhyNothingOpens() {
        final List<ToolWindowBalloonShowOptions> balloons = new CopyOnWriteArrayList<>();
        ServiceContainerUtil.replaceService(getProject(), ToolWindowManager.class,
                new ToolWindowHeadlessManagerImpl(getProject()) {
                    @Override
                    public void notifyByBalloon(@NotNull ToolWindowBalloonShowOptions options) {
                        balloons.add(options);
                    }
                }, getTestRootDisposable());
        final DumbModeTestUtils.EternalTaskShutdownToken token =
                DumbModeTestUtils.startEternalDumbModeTask(getProject());
        try {
            Languages.english(() -> new EmptyResultsPanel().calculate());
        } finally {
            DumbModeTestUtils.endEternalDumbModeTaskAndWaitForSmartMode(getProject(), token);
        }
        assertEquals(List.of("The IDE is indexing the project. Calculate the metrics when it finishes."),
                balloons.stream().map(ToolWindowBalloonShowOptions::getHtmlBody).toList());
        assertEquals(MetricsView.TOOL_WINDOW_ID, balloons.get(0).getToolWindowId());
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
            assertTrue(text, text.contains("Stau Metro mide el código Java y Kotlin"));
            assertTrue(text, text.contains("Calcular métricas..."));
            return null;
        });
        StauLocale.withOverride(java.util.Locale.ENGLISH, () -> {
            final String text = new EmptyResultsPanel().getEmptyText().toString();
            assertTrue(text, text.contains("Stau Metro measures your Java and Kotlin code"));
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

    // ONB-10: the empty state that offers to calculate goes with the first results; the header stays
    public void testTheHeaderOffersToCalculateWithAndWithoutResults() {
        final List<AnAction> header = new ArrayList<>();
        final ToolWindow watched = (ToolWindow) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ToolWindow.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setTitleActions")) {
                        header.clear();
                        ((List<?>) args[0]).forEach(action -> header.add((AnAction) action));
                    }
                    try {
                        return method.invoke(toolWindow, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        new MetricsToolWindowFactory().createToolWindowContent(getProject(), watched);

        assertEquals(1, header.size());
        final AnAction calculate = header.get(0);
        assertEquals(ActionUpdateThread.BGT, calculate.getActionUpdateThread());
        assertSame(AllIcons.General.Add, calculate.getTemplatePresentation().getIcon());
        for (int results = 0; results < 2; results++) {
            final AnActionEvent event = TestActionEvent.createTestEvent(calculate);
            calculate.update(event);
            assertTrue(event.getPresentation().isEnabledAndVisible());
            assertEquals(MetroBundle.message("action.StauMetro.CalculateMetrics.text"),
                    event.getPresentation().getText());
            assertSame(AllIcons.General.Add, event.getPresentation().getIcon());
            toolWindow.getContentManager().addContent(result("results"));
        }
        assertEquals(1, header.size());
    }
}
