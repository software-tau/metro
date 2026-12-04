package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.ide.util.PsiNavigationSupport;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.CustomizedDataContext;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.Navigatable;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiPackage;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.ServiceContainerUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.settings.MetricDisplaySpecification;
import stau.metro.settings.StauMetroConfig;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * A click in the IDE reaches the listeners on the EDT without any read lock; navigating to a package reads the file
 * index, so the navigation must take the lock itself.
 */
public class PackageNavigationTest extends LightJavaCodeInsightFixtureTestCase {

    // The profile the results are shown with
    private static MetricsProfile selectedProfile() {
        return MetricsProfileRepository.getInstance().getSelectedProfile();
    }

    private final List<String> navigatedDirectories = new ArrayList<>();
    private final List<Boolean> focusRequests = new ArrayList<>();
    private MetricsDisplay display;
    private PsiPackage psiPackage;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_21;
    }

    @Override
    protected boolean runInDispatchThread() {
        // The clicks are dispatched by the test itself, like real mouse events
        return false;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        EdtTestUtil.runInEdtAndWait(() -> {
            ServiceContainerUtil.replaceService(ApplicationManager.getApplication(), PsiNavigationSupport.class,
                    new RecordingNavigationSupport(PsiNavigationSupport.getInstance()), getTestRootDisposable());
            // With an editor open, package navigation looks up the module of the edited file
            myFixture.configureFromExistingVirtualFile(
                    myFixture.addClass("package p; public class A {}").getContainingFile().getVirtualFile());
            psiPackage = JavaPsiFacade.getInstance(getProject()).findPackage("p");
            assertNotNull(psiPackage);
            final MetricsRun run = new MetricsRun();
            final MetricsResult packages = run.getResults(MetricLevel.PACKAGE);
            packages.postValue(PackageMetrics.DISTANCE, "p", 0.9); // beyond the catalog warning: a hot spot
            packages.setElementForMeasuredObject("p", psiPackage);
            display = new MetricsDisplay(getProject());
            display.setMetricsResults(new MetricDisplaySpecification(), run, selectedProfile());
            ResultsUpdates.waitForShown();
        });
    }

    public void testDoubleClickOnPackageInTableNavigatesToItsDirectory() throws Exception {
        onEdt(() -> {
            final JTable table = display.getTable(MetricLevel.PACKAGE);
            final MetricTableModel model = (MetricTableModel) table.getModel();
            final Rectangle cell = table.getCellRect(0, table.convertColumnIndexToView(model.getElementColumn()), true);
            listener(table).mouseClicked(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                    0, cell.x + cell.width / 2, cell.y + cell.height / 2, 2, false, MouseEvent.BUTTON1));
        });
        waitForNavigation();
        assertEquals(List.of("p"), navigatedDirectories);
    }

    private void clickPackageCell(int clickCount) throws InterruptedException {
        onEdt(() -> {
            final JTable table = display.getTable(MetricLevel.PACKAGE);
            final MetricTableModel model = (MetricTableModel) table.getModel();
            final Rectangle cell = table.getCellRect(0, table.convertColumnIndexToView(model.getElementColumn()), true);
            listener(table).mouseClicked(new MouseEvent(table, MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(),
                    0, cell.x + cell.width / 2, cell.y + cell.height / 2, clickCount, false, MouseEvent.BUTTON1));
        });
    }

    // U7, U4: with autoscroll on, only a double click opens from the listener, with the focus; the single click of
    // autoscroll belongs to ResultsAutoscroll, which opens without it (NavigatableTableTest)
    public void testOnlyADoubleClickOpensFromTheMouseListener() throws Exception {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final boolean autoscroll = config.isAutoscroll();
        config.setAutoscroll(true);
        try {
            clickPackageCell(1);
            // nothing proves a navigation absent but a quiet period; from 263 a later navigation cancels an earlier
            // one, so the double click must not come before it ends
            keepDispatchingFor(1000);
            assertEquals(List.of(), focusRequests);
            clickPackageCell(2);
            waitForNavigation();
        } finally {
            config.setAutoscroll(autoscroll);
        }
        assertEquals(List.of(true), focusRequests);
    }

    // U4: F4 opens packages too, so the selected package row is a target of Edit Source
    public void testSelectedPackageRowIsTheTargetOfEditSource() throws Exception {
        onEdt(() -> {
            final JTable table = display.getTable(MetricLevel.PACKAGE);
            table.setRowSelectionInterval(0, 0);
            final Navigatable[] targets = CustomizedDataContext.withSnapshot(DataContext.EMPTY_CONTEXT,
                    sink -> sink.uiDataSnapshot((UiDataProvider) table)).getData(CommonDataKeys.NAVIGATABLE_ARRAY);
            assertNotNull(targets);
            assertEquals(List.of(psiPackage), Arrays.asList(targets));
        });
    }

    // U13: a package, which has no containing file, gets the package icon
    public void testPackageRowShowsThePackageIcon() throws Exception {
        onEdt(() -> {
            final MetricTableModel model = (MetricTableModel) display.getTable(MetricLevel.PACKAGE).getModel();
            assertSame(AllIcons.Nodes.Package, model.getElementIcon(0));
        });
    }

    public void testOpeningPackageHotSpotNavigatesToItsDirectory() throws Exception {
        onEdt(() -> {
            assertEquals(1, display.getSummaryPanel().hotSpotTable().getRowCount());
            display.getSummaryPanel().hotSpotTable().open(0, true);
        });
        waitForNavigation();
        assertEquals(List.of("p"), navigatedDirectories);
        assertEquals(List.of(true), focusRequests);
    }

    // Enter is Edit Source: it opens the package too, which the platform handler for Enter leaves out
    public void testEnterOnAPackageRowNavigatesToItsDirectory() throws Exception {
        onEdt(() -> {
            final JTable table = display.getTable(MetricLevel.PACKAGE);
            table.setRowSelectionInterval(0, 0);
            pressEnter(table);
        });
        waitForNavigation();
        assertEquals(List.of("p"), navigatedDirectories);
        assertEquals(List.of(true), focusRequests);
    }

    public void testEnterOnAPackageHotSpotNavigatesToItsDirectory() throws Exception {
        onEdt(() -> {
            final JTable table = display.getSummaryPanel().hotSpotTable();
            table.setRowSelectionInterval(0, 0);
            pressEnter(table);
        });
        waitForNavigation();
        assertEquals(List.of("p"), navigatedDirectories);
        assertEquals(List.of(true), focusRequests);
    }

    private static void pressEnter(JTable table) {
        final Object binding =
                table.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        assertNotNull("no binding for Enter in the focused input map", binding);
        table.getActionMap().get(binding).actionPerformed(new ActionEvent(table, ActionEvent.ACTION_PERFORMED, null));
    }

    // From 263 OpenSourceUtil.navigate navigates asynchronously: wait until it has, then let the queue settle
    private void waitForNavigation() throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (focusRequests.isEmpty() && System.nanoTime() < deadline) {
            onEdt(PlatformTestUtil::dispatchAllEventsInIdeEventQueue);
        }
        onEdt(PlatformTestUtil::dispatchAllEventsInIdeEventQueue);
    }

    private static void keepDispatchingFor(long millis) throws InterruptedException {
        final long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
        while (System.nanoTime() < end) {
            onEdt(PlatformTestUtil::dispatchAllEventsInIdeEventQueue);
            Thread.sleep(10);
        }
    }

    private static void onEdt(Runnable runnable) throws InterruptedException {
        try {
            SwingUtilities.invokeAndWait(runnable);
        } catch (InvocationTargetException e) {
            throw new AssertionError("Navigation failed", e.getCause());
        }
    }

    private static MouseListener listener(Component component) {
        for (MouseListener listener : component.getMouseListeners()) {
            if (listener instanceof MetricTableMouseListener) {
                return listener;
            }
        }
        throw new AssertionError("No MetricTableMouseListener on " + component);
    }

    /**
     * Records where package navigation ends instead of selecting the directory in the project view.
     */
    private final class RecordingNavigationSupport extends PsiNavigationSupport {
        private final PsiNavigationSupport platform;

        RecordingNavigationSupport(PsiNavigationSupport platform) {
            this.platform = platform;
        }

        @Override
        public void navigateToDirectory(@NotNull PsiDirectory directory, boolean requestFocus) {
            navigatedDirectories.add(directory.getName());
            focusRequests.add(requestFocus);
        }

        @Override
        public Navigatable getDescriptor(@NotNull PsiElement element) {
            return platform.getDescriptor(element);
        }

        @Override
        public @NotNull Navigatable createNavigatable(@NotNull Project project, @NotNull VirtualFile vFile, int offset) {
            return platform.createNavigatable(project, vFile, offset);
        }

        @Override
        public boolean canNavigate(@NotNull PsiElement element) {
            return platform.canNavigate(element);
        }

        @Override
        public void openDirectoryInSystemFileManager(@NotNull Path path) {
            platform.openDirectoryInSystemFileManager(path);
        }
    }
}
