package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.catalog.Direction;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.thresholds.Severity;
import stau.metro.ui.results.ChartData;
import stau.metro.ui.results.ChartElement;

import javax.swing.*;
import java.awt.*;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import static stau.metro.testutil.Languages.english;

public class MapTabTest extends BasePlatformTestCase {

    private static final String JAVA = """
            package p;

            class A {
                /** Doc. */
                void m() {
                    int x = 1;
                }

                static class B {
                    void n() {}
                }
            }
            """;

    private SmartPsiElementPointer<?> pointer;
    private Disposable parent;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final PsiJavaFile file = (PsiJavaFile) myFixture.addFileToProject("p/A.java", JAVA);
        pointer = SmartPointerManager.getInstance(getProject())
                .createSmartPsiElementPointer(file.getClasses()[0].getMethods()[0]);
        parent = Disposer.newDisposable();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            Disposer.dispose(parent);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private static ChartData data(String... names) {
        final List<ChartElement> elements = new ArrayList<>();
        double value = 7.0;
        for (String name : names) {
            elements.add(new ChartElement(name, value, null, Severity.NONE, Severity.NONE));
            value -= 4.0;
        }
        return new ChartData(MethodMetrics.CYCLOMATIC_COMPLEXITY, Direction.HIGHER_IS_WORSE, List.of(), false,
                elements);
    }

    private MapTab tab(ChartData data, Function<String, SmartPsiElementPointer<?>> pointers) {
        return new MapTab(data, name -> true, pointers);
    }

    private static <T> List<T> find(Component root, Class<T> type) {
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

    private static boolean saysCounting(Component content) {
        return find(content, JLabel.class).stream().anyMatch(label -> "Counting lines…".equals(label.getText()));
    }

    public void testWithoutAnyPointerTheTabSaysThereIsNoCode() {
        final JComponent content = english(() -> tab(data("p.A.m()"), name -> null).build(parent));
        assertEquals("None of the elements has code in the project", ((JLabel) content).getText());
    }

    public void testBeforeCountingTheTabSaysSo() {
        final MapTab tab = tab(data("p.A.m()"), name -> pointer);
        final JComponent content = english(() -> tab.build(parent));
        assertEquals(1, content.getComponentCount());
        assertEquals("Counting lines…", ((JLabel) content.getComponent(0)).getText());
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertFalse(tab.isCounted());
    }

    public void testCountedSpansBuildTheMap() {
        final MapTab tab = tab(data("p.A.m()", "p.A.gone()"), name -> pointer);
        tab.counted(Map.of("p.A.m()", new CodeSpan("p", "/src/p/A.java", 30, 90, 4)));
        assertTrue(tab.isCounted());
        assertEquals(List.of("Methods: 1 · lines: 4", "Without code, not in the map: 1",
                        "The size of a rectangle is its lines of code. Double-click a package or file to zoom into it, and an element to select it in the results table.",
                        "Keyboard: arrows move, Enter opens the code of an element or zooms into a package or file, Shift+Enter selects the element in the results table, Esc goes up one level."),
                english(tab::summary));
        assertEquals(1, find(tab.build(parent), TreemapPanel.class).size());
    }

    public void testTheCodeOfAnElementOpensWhereItsPointerLeads() {
        final MapTab tab = tab(data("p.A.m()", "p.A.gone()"), name -> "p.A.m()".equals(name) ? pointer : null);
        assertTrue(tab.openCode("p.A.m()"));
        assertFalse(tab.openCode("p.A.gone()"));
        assertFalse(tab.openCode("not.an.Element()"));
    }

    public void testTheMapShowsWhereItIsZoomedInAndTheWayUp() {
        final MapTab tab = tab(data("p.A.m()"), name -> pointer);
        tab.counted(Map.of("p.A.m()", new CodeSpan("p", "/src/p/A.java", 30, 90, 4)));
        final JComponent built = english(() -> tab.build(parent));
        final TreemapPanel panel = find(built, TreemapPanel.class).get(0);
        final List<JLabel> labels = find(built, JLabel.class);
        final com.intellij.ui.components.ActionLink up = find(built, com.intellij.ui.components.ActionLink.class).get(0);
        assertTrue(labels.stream().anyMatch(label -> "Whole map".equals(label.getText())));
        assertFalse(up.isVisible());

        panel.setSize(600, 400);
        panel.click(5, 5, 2);
        assertTrue(panel.canZoomOut());
        assertTrue(labels.stream().anyMatch(label -> "Whole map › p".equals(label.getText())));
        assertTrue(up.isVisible());

        assertTrue(panel.zoomOut());
        assertTrue(labels.stream().anyMatch(label -> "Whole map".equals(label.getText())));
        assertFalse(up.isVisible());
    }

    public void testTheZoomSurvivesBuildingTheMapAgain() {
        final MapTab tab = tab(data("p.A.m()"), name -> pointer);
        tab.counted(Map.of("p.A.m()", new CodeSpan("p", "/src/p/A.java", 30, 90, 4)));
        final Disposable first = Disposer.newDisposable(parent);
        final TreemapPanel panel = find(english(() -> tab.build(first)), TreemapPanel.class).get(0);
        panel.setSize(600, 400);
        panel.click(5, 5, 2);
        assertEquals(2, panel.viewPath().size());
        Disposer.dispose(first);

        final TreemapPanel again = find(english(() -> tab.build(parent)), TreemapPanel.class).get(0);
        assertEquals(2, again.viewPath().size());
        assertEquals("p", again.view().name());
    }

    public void testAZoomedMapExportsWhatItShowsWithItsPlace() throws java.io.IOException {
        final MapTab tab = tab(data("p.A.m()"), name -> pointer);
        tab.counted(Map.of("p.A.m()", new CodeSpan("p", "/src/p/A.java", 30, 90, 4)));
        final JComponent built = english(() -> tab.build(parent));
        final TreemapPanel panel = find(built, TreemapPanel.class).get(0);
        panel.setSize(600, 400);

        final MapExport whole = (MapExport) tab.export();
        assertNotNull(whole);
        assertNull(whole.caption());
        assertEquals("", whole.view().name());

        panel.click(5, 5, 2);
        final MapExport zoomed = (MapExport) tab.export();
        assertEquals("p", zoomed.view().name());
        assertEquals("Whole map › p", zoomed.caption());
        assertTrue(zoomed.svg().contains("Whole map › p"));
        assertTrue(zoomed.png().length > 0);
    }

    public void testAThemeChangeDoesNotCountAgain() {
        final MapTab tab = tab(data("p.A.m()"), name -> pointer);
        tab.counted(Map.of("p.A.m()", new CodeSpan("p", "/src/p/A.java", 30, 90, 4)));
        final Disposable first = Disposer.newDisposable(parent);
        final Disposable second = Disposer.newDisposable(parent);
        for (Disposable content : List.of(first, second)) {
            final JComponent built = english(() -> tab.build(content));
            assertEquals(1, find(built, TreemapPanel.class).size());
            assertFalse(english(() -> saysCounting(built)));
            Disposer.dispose(content);
        }
    }

    // The maps of the metrics of one dialog have the same elements and code: the lines are counted for the first only
    public void testMapsOfTheSameElementsShareTheCount() {
        final MapSpans shared = new MapSpans(List.of("p.A.m()"), name -> pointer);
        final MapTab first = new MapTab(data("p.A.m()"), name -> true, shared);
        final MapTab second = new MapTab(data("p.A.m()"), name -> true, shared);
        assertFalse(second.isCounted());

        first.counted(Map.of("p.A.m()", new CodeSpan("p", "/src/p/A.java", 30, 90, 4)));
        final JComponent built = english(() -> second.build(parent));

        assertTrue(second.isCounted());
        assertEquals(1, find(built, TreemapPanel.class).size());
        assertFalse(english(() -> saysCounting(built)));
    }

    public void testCountingReadsTheLinesOffTheEdt() {
        final MapTab tab = tab(data("p.A.m()", "p.A.gone()"), name -> "p.A.m()".equals(name) ? pointer : null);
        tab.startCounting(parent, () -> { });
        PlatformTestUtil.waitWithEventsDispatching("the map did not count the lines", tab::isCounted, 10);
        assertEquals("Methods: 1 · lines: 4", english(tab::summary).get(0));
    }

    // A pointer that fails as one does while the project is indexed, until it is told not to
    private SmartPsiElementPointer<?> failingWhile(AtomicBoolean failing) {
        return (SmartPsiElementPointer<?>) Proxy.newProxyInstance(MapTabTest.class.getClassLoader(),
                new Class<?>[]{SmartPsiElementPointer.class}, (proxy, method, args) -> {
                    if (failing.get()) {
                        throw IndexNotReadyException.create();
                    }
                    return method.invoke(pointer, args);
                });
    }

    public void testACountThatFailedIsTriedAgainWhenTheTabIsBuiltAgain() {
        final AtomicBoolean failing = new AtomicBoolean(true);
        final SmartPsiElementPointer<?> flaky = failingWhile(failing);
        final MapTab tab = tab(data("p.A.m()"), name -> flaky);
        assertTrue(tab.exportable());
        final AtomicBoolean ended = new AtomicBoolean();
        tab.startCounting(parent, () -> ended.set(true));
        PlatformTestUtil.waitWithEventsDispatching("the count did not end", ended::get, 10);
        assertFalse(tab.isCounted());
        assertFalse(tab.exportable());

        failing.set(false);
        assertTrue(english(() -> saysCounting(tab.build(parent))));
        assertTrue(tab.exportable());
        tab.startCounting(parent, () -> { });
        PlatformTestUtil.waitWithEventsDispatching("the map did not count the lines", tab::isCounted, 10);
        assertNotNull(tab.export());
    }

    public void testAMapWithoutCodeHasNothingToExport() {
        final MapTab tab = tab(data("p.A.m()"), name -> pointer);
        tab.counted(Map.of());
        assertFalse(tab.exportable());
        assertNull(tab.export());
    }

    // The dialog offers the export while the lines are counted, and is told how that ended
    public void testTheEndOfACountIsTold() {
        final AtomicBoolean failing = new AtomicBoolean(true);
        final SmartPsiElementPointer<?> flaky = failingWhile(failing);
        final MapTab tab = tab(data("p.A.m()"), name -> flaky);
        final List<Boolean> told = new ArrayList<>();
        tab.setWhenCounted(() -> told.add(tab.exportable()));
        for (boolean fails : new boolean[]{true, false}) {
            failing.set(fails);
            told.clear();
            tab.startCounting(parent, () -> { });
            PlatformTestUtil.waitWithEventsDispatching("the end was not told", () -> !told.isEmpty(), 10);
            assertEquals(List.of(!fails), told);
        }
    }

    public void testACountWhoseTabIsDisposedIsDropped() throws InterruptedException {
        final MapTab tab = tab(data("p.A.m()"), name -> pointer);
        Disposer.dispose(parent);
        tab.startCounting(parent, () -> { });
        for (int i = 0; i < 20; i++) {
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
            Thread.sleep(25);
        }
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        assertFalse(tab.isCounted());
    }
}
