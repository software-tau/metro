package stau.metro.ui.map;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBPanelWithEmptyText;
import org.jetbrains.concurrency.AsyncPromise;
import org.jetbrains.concurrency.CancellablePromise;
import stau.metro.core.MetricLevel;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.HierarchyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static stau.metro.testutil.Languages.english;

public class MapPanelTest extends BasePlatformTestCase {

    private static final String JAVA = """
            package p;

            class A {
                void m() {
                    int x = 1;
                }
            }

            class B {
            }
            """;

    private static final MapColorChoice ZONES = new MapColorChoice("zones", "Hot spots", null);
    private static final MapColorChoice SCALE = new MapColorChoice("scale", "Statements", "Classes");
    private static final MapElement A = new MapElement(MetricLevel.CLASS, "p.A");
    private static final MapElement B = new MapElement(MetricLevel.CLASS, "p.B");
    private static final MapElement GONE = new MapElement(MetricLevel.CLASS, "p.Gone");

    private final Map<MapElement, SmartPsiElementPointer<?>> pointers = new HashMap<>();
    private final AtomicInteger colorings = new AtomicInteger();
    private final AtomicBoolean failing = new AtomicBoolean();
    private final List<MapElement> shownInTable = new ArrayList<>();
    private MapPanel panel;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final PsiJavaFile file = (PsiJavaFile) myFixture.addFileToProject("p/A.java", JAVA);
        for (PsiClass type : file.getClasses()) {
            pointers.put(new MapElement(MetricLevel.CLASS, type.getQualifiedName()),
                    SmartPointerManager.getInstance(getProject()).createSmartPsiElementPointer(type));
        }
        panel = english(() -> new MapPanel(getProject(), "Metrics", new Host()));
    }

    /// Works off the EDT as the results do
    private final class Host implements MapHost {

        @Override
        public <T> CancellablePromise<T> compute(Callable<T> work, Consumer<T> shown) {
            final AsyncPromise<T> promise = new AsyncPromise<>();
            promise.onError(error -> { });
            ApplicationManager.getApplication().executeOnPooledThread(() -> ProgressManager.getInstance()
                    .executeProcessUnderProgress(() -> {
                        try {
                            final T result = work.call();
                            ApplicationManager.getApplication().invokeLater(() -> {
                                if (!promise.isCancelled()) {
                                    shown.accept(result);
                                    promise.setResult(result);
                                }
                            });
                        } catch (Exception e) {
                            promise.setError(e);
                        }
                    }, new EmptyProgressIndicator()));
            return promise;
        }

        @Override
        public boolean showInTable(MapElement element) {
            return shownInTable.add(element);
        }
    }

    private MapSource source(List<MapColorChoice> choices, MapElement... elements) {
        return new MapSource() {
            @Override
            public List<MapColorChoice> choices() {
                return choices;
            }

            @Override
            public MapColoring coloring(MapColorChoice choice) throws MapException {
                colorings.incrementAndGet();
                if (failing.get()) {
                    throw new MapException("Git did not answer");
                }
                final Map<MapElement, MapFill> fills = new HashMap<>();
                for (MapElement element : elements) {
                    fills.put(element, choice.equals(ZONES) ? MapFill.WARNING : MapFill.STEP_1);
                }
                return new MapColoring(choice.title(), "Classes", false, fills, SampleMap.legend(), element -> null,
                        element -> List.of("said of it"), null);
            }

            @Override
            public SmartPsiElementPointer<?> pointerOf(MapElement element) {
                return pointers.get(element);
            }
        };
    }

    private void show(MapSource source) {
        english(() -> panel.show(source));
        draw();
    }

    private void draw() {
        english(() -> {
            panel.draw();
            PlatformTestUtil.waitWithEventsDispatching("the map was not drawn", () -> !panel.isDrawing(), 20);
        });
    }

    private static <T extends Component> List<T> find(Component root, Class<T> type) {
        final List<T> found = new ArrayList<>();
        if (type.isInstance(root)) {
            found.add(type.cast(root));
        }
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                found.addAll(find(child, type));
            }
        }
        return found;
    }

    private String message() {
        final List<JBPanelWithEmptyText> messages = find(panel.getComponent(), JBPanelWithEmptyText.class);
        return messages.isEmpty() ? null : messages.get(0).getEmptyText().getText();
    }

    private TreemapPanel map() {
        final TreemapPanel map = panel.map();
        assertNotNull(map);
        map.setSize(new Dimension(600, 400));
        return map;
    }

    private Point center(MapElement element) {
        final MapLayout.Cell cell = map().layoutNow().cellOf(element);
        assertNotNull(cell);
        return new Point((int) (cell.x() + cell.width() / 2), (int) (cell.y() + cell.height() / 2));
    }

    public void testNothingIsWorkedOutUntilTheTabIsShown() {
        english(() -> panel.show(source(List.of(ZONES), A)));
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals(0, colorings.get());
        assertNull(panel.map());
    }

    public void testTheMapHasTheElementsWithCodeAndSaysHowManyHaveNone() {
        show(source(List.of(ZONES, SCALE), A, B, GONE));
        assertEquals(2, map().view().itemCount());
        assertEquals("Classes: 2 · 7 lines · without code: 1", panel.detailsText());
        assertEquals("zones", panel.colorId());
        assertNull(message());
    }

    public void testTheLineBelowSaysWhatIsSelected() {
        show(source(List.of(ZONES), A, B));
        final Point at = center(A);
        english(() -> map().click(at.x, at.y, 1));
        assertEquals("A · said of it · 5 lines", panel.detailsText());
    }

    // The colors are others, the map is the same: neither the selection nor the zoom is lost
    public void testAnotherColorKeepsTheMap() {
        show(source(List.of(ZONES, SCALE), A, B));
        final TreemapPanel before = map();
        before.click(5, 5, 2);
        final Point at = center(A);
        before.click(at.x, at.y, 1);
        final MapGroup view = before.view();

        english(() -> panel.colorBy("scale"));
        draw();

        assertSame(before, panel.map());
        assertSame(view, before.view());
        assertEquals(A, before.selected());
        assertEquals("scale", panel.colorId());
    }

    public void testNewResultsKeepTheColorAndWhereTheUserWas() {
        show(source(List.of(ZONES, SCALE), A, B));
        english(() -> panel.colorBy("scale"));
        draw();
        final Point at = center(A);
        map().click(at.x, at.y, 1);
        map().click(5, 5, 2);

        show(source(List.of(ZONES, SCALE), A));

        assertEquals("scale", panel.colorId());
        assertEquals(1, map().view().itemCount());
        assertEquals("p", map().view().name());
    }

    public void testAColorThatTheNewResultsDoNotHaveGoesBackToTheFirst() {
        show(source(List.of(ZONES, SCALE), A));
        english(() -> panel.colorBy("scale"));
        show(source(List.of(ZONES), A));
        assertEquals("zones", panel.colorId());
    }

    public void testZoomedInTheBreadcrumbComesOut() {
        show(source(List.of(ZONES), A, B));
        assertEquals(List.of(), find(panel.getComponent(), ActionLink.class));
        english(() -> map().click(5, 5, 2));
        final List<ActionLink> links = find(panel.getComponent(), ActionLink.class);
        assertEquals(List.of("Whole map"), links.stream().map(ActionLink::getText).toList());
        assertTrue(map().canZoomOut());
        english(() -> links.get(0).doClick());
        assertFalse(map().canZoomOut());
        assertEquals(List.of(), find(panel.getComponent(), ActionLink.class));
    }

    public void testWithoutCodeTheTabSaysWhatToDo() {
        show(source(List.of(ZONES), GONE));
        assertNull(panel.map());
        assertTrue(message(), message().startsWith("The map needs the code of the elements"));
        assertNull(panel.export());
    }

    public void testWithoutMetricsOfElementsWithCodeTheTabSaysSo() {
        show(source(List.of()));
        assertEquals("The map needs metrics of methods, classes or interfaces, and these results have none", message());
        assertNull(panel.colorId());
    }

    public void testWhatFailedIsToldAndTriedAgain() {
        failing.set(true);
        show(source(List.of(ZONES), A));
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals("Git did not answer", message());
        failing.set(false);
        draw();
        assertNotNull(panel.map());
        assertNull(message());
    }

    public void testTheLinesAreCountedOnceWhileTheFilesDoNotChange() {
        final CodeLines lines = new CodeLines(getProject());
        final MapSource source = source(List.of(ZONES), A, B);
        final Map<MapElement, CodeSpan> first = spansOf(lines, source);
        assertEquals(5, first.get(A).lines());
        final Map<MapElement, CodeSpan> again = spansOf(lines, source);
        assertSame(first.get(A), again.get(A));

        final PsiClass type = (PsiClass) pointers.get(A).getElement();
        com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(),
                () -> type.getMethods()[0].delete());
        assertTrue(spansOf(lines, source).get(A).lines() < 5);
    }

    private Map<MapElement, CodeSpan> spansOf(CodeLines lines, MapSource source) {
        final var spans = ApplicationManager.getApplication()
                .executeOnPooledThread(() -> lines.spansOf(List.of(A, B), source));
        PlatformTestUtil.waitWithEventsDispatching("the lines were not counted", spans::isDone, 20);
        try {
            return spans.get();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    public void testTheMenuOfAnElementAndOfAPackage() {
        show(source(List.of(ZONES), A, B));
        final Point at = center(A);
        assertEquals(List.of("Jump to Source", "Show in Table", "Zoom In to p", "Export Map..."),
                texts(english(() -> panel.menu(map(), at).getChildActionsOrStubs())));
        assertEquals(A, map().selected());
        assertEquals(List.of("Zoom In to p", "Export Map..."),
                texts(english(() -> panel.menu(map(), new Point(5, 5)).getChildActionsOrStubs())));
        map().click(5, 5, 2);
        assertEquals(List.of("Jump to Source", "Show in Table", "Zoom Out", "Export Map..."),
                texts(english(() -> panel.menu(map(), center(A)).getChildActionsOrStubs())));
    }

    // At the point where the menu of the keyboard opens there is an element, as this group is too low for a title
    public void testTheMenuOfTheKeyboardIsOfThePackageItIsOn() {
        show(source(List.of(ZONES), A, B));
        final TreemapPanel map = map();
        map.setSize(new Dimension(600, 30));
        map.moveToEnd(false);
        assertEquals(List.of("Zoom In to p", "Export Map..."),
                texts(english(() -> panel.menu(map, map.menuPoint()).getChildActionsOrStubs())));
        assertNull(map.selected());
    }

    // The keyboard is lost by what is taken out of the window, also when it is put back at once
    public void testTheListOfColorsIsNeverTakenOutOfThePanel() {
        show(source(List.of(ZONES, SCALE), A, B));
        final ComboBox<?> colors = find(panel.getComponent(), ComboBox.class).getFirst();
        final AtomicInteger moves = new AtomicInteger();
        colors.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0) {
                moves.incrementAndGet();
            }
        });

        english(() -> panel.colorBy("scale"));
        draw();
        show(source(List.of(ZONES, SCALE), A));        // other results
        failing.set(true);
        draw();
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertEquals("Git did not answer", message());
        failing.set(false);
        draw();

        assertNotNull(panel.map());
        assertEquals(0, moves.get());
    }

    public void testTheMapStaysInThePanelWhenItsColorsChange() {
        show(source(List.of(ZONES, SCALE), A, B));
        final AtomicInteger moves = new AtomicInteger();
        map().addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0) {
                moves.incrementAndGet();
            }
        });
        english(() -> panel.colorBy("scale"));
        draw();
        assertEquals(0, moves.get());
    }

    public void testTheListOfColorsIsAsWideAsWhatIsChosen() {
        final MapColorChoice wide = new MapColorChoice("wide", "Weighted Method Complexity of the Classes (WMC)", "Classes");
        show(source(List.of(ZONES, wide), A));
        final ComboBox<?> colors = find(panel.getComponent(), ComboBox.class).getFirst();
        final int narrow = colors.getPreferredSize().width;
        english(() -> panel.colorBy("wide"));
        assertTrue(colors.getPreferredSize().width > narrow + 50);
    }

    private void focus(boolean gained) {
        final FocusEvent event = new FocusEvent(map(), gained ? FocusEvent.FOCUS_GAINED : FocusEvent.FOCUS_LOST);
        english(() -> {
            for (FocusListener listener : map().getFocusListeners()) {
                if (gained) {
                    listener.focusGained(event);
                } else {
                    listener.focusLost(event);
                }
            }
        });
    }

    private String keys() {
        final MapStatusLine line = panel.statusLine();
        line.setSize(1000, 20);
        line.doLayout();
        return line.keysShown();
    }

    public void testTheLineBelowSaysTheKeysWhileTheMapHasTheKeyboard() {
        show(source(List.of(ZONES), A, B));
        assertNull(keys());

        focus(true);
        assertEquals("p · Classes: 2 · 7 lines", panel.detailsText());
        assertEquals("Arrows move, Enter zooms in", keys());
        english(() -> map().enter());
        assertEquals("Arrows move, Enter opens the code, Shift+Enter shows it in the table, Esc zooms out", keys());

        focus(false);
        assertNull(keys());
        assertEquals("A · said of it · 5 lines", panel.detailsText());
    }

    // The text is what the line is there for
    public void testTheKeysAreNotSaidWhereTheyDoNotFitWhole() {
        show(source(List.of(ZONES), A, B));
        focus(true);
        assertNotNull(keys());
        final MapStatusLine line = panel.statusLine();
        line.setSize(line.getPreferredSize().width + 40, 20);
        line.doLayout();
        assertNull(line.keysShown());
    }

    private static List<String> texts(AnAction[] actions) {
        return Arrays.stream(actions).map(action -> action.getTemplatePresentation().getText())
                .filter(text -> text != null && !text.isEmpty()).toList();
    }

    public void testShowInTableGoesToTheResults() {
        show(source(List.of(ZONES), A, B));
        final Point at = center(B);
        map().click(at.x, at.y, 1);
        map().selectInResultsTable();
        assertEquals(List.of(B), shownInTable);
    }

    public void testTheExportIsOfWhatIsShown() {
        show(source(List.of(ZONES), A, B));
        english(() -> map().click(5, 5, 2));
        final MapExport export = panel.export();
        assertNotNull(export);
        assertEquals("Hot spots · Whole map › p", english(export::caption));
    }

    // The list of Color by finds what is typed in the accessible name of what its renderer gives for each item
    public void testAMetricIsFoundByItsName() {
        show(source(List.of(ZONES, SCALE), A));
        final ComboBox<MapColorChoice> colors = colorBy();
        assertFalse("the list of Swing has no speed search", colors.isSwingPopup());
        for (MapColorChoice choice : List.of(ZONES, SCALE)) {
            final Component item = colors.getRenderer()
                    .getListCellRendererComponent(new JBList<>(), choice, -1, false, false);
            assertEquals(choice.title(), item.getAccessibleContext().getAccessibleName());
        }
    }

    @SuppressWarnings("unchecked")
    private ComboBox<MapColorChoice> colorBy() {
        return (ComboBox<MapColorChoice>) find(panel.getComponent(), ComboBox.class).getFirst();
    }
}
