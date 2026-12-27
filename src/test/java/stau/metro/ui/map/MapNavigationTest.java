package stau.metro.ui.map;

import junit.framework.TestCase;
import stau.metro.core.MetricLevel;
import stau.metro.ui.map.MapNavigation.Direction;

import java.util.List;

public class MapNavigationTest extends TestCase {

    private static MapItem item(String name, int lines) {
        return new MapItem(new MapElement(MetricLevel.METHOD, name), name, lines);
    }

    private static MapGroup leaf(String name, MapItem... items) {
        long lines = 0;
        for (MapItem item : items) {
            lines += item.lines();
        }
        return new MapGroup(name, List.of(), List.of(items), lines);
    }

    private static MapGroup parent(String name, MapGroup... groups) {
        long lines = 0;
        for (MapGroup group : groups) {
            lines += group.lines();
        }
        return new MapGroup(name, List.of(groups), List.of(), lines);
    }

    private final MapItem a = item("a", 12);
    private final MapItem b = item("b", 6);
    private final MapItem c = item("c", 6);
    private final MapGroup first = leaf("A.java", a, b);
    private final MapGroup second = leaf("K.kt", c);
    private final MapGroup pack = parent("p", first, second);
    private final MapGroup root = parent("", pack);

    private static MapLayout layout(MapNavigation navigation) {
        return MapLayout.of(navigation.view(), 600, 400, 20);
    }

    public void testItStartsOnTheWholeMapWithNothingFocused() {
        final MapNavigation navigation = new MapNavigation(root);
        assertSame(root, navigation.view());
        assertEquals(List.of(root), navigation.path());
        assertFalse(navigation.isZoomed());
        assertNull(navigation.focus());
        assertEquals(List.<MapNode>of(pack), navigation.children());
    }

    public void testTheChildrenAreTheGroupsOrTheItems() {
        final MapNavigation navigation = new MapNavigation(pack);
        assertEquals(List.<MapNode>of(first, second), navigation.children());
        navigation.focus(first);
        assertTrue(navigation.zoomIn());
        assertEquals(List.<MapNode>of(a, b), navigation.children());
    }

    public void testTheFirstArrowFocusesTheLargest() {
        final MapNavigation navigation = new MapNavigation(first);
        assertTrue(navigation.move(Direction.DOWN, layout(navigation)));
        assertSame(a, navigation.focus());
    }

    public void testTheArrowsMoveToTheNeighbourOnThatSide() {
        final MapNavigation navigation = new MapNavigation(first);
        navigation.focusFirst();
        final MapLayout layout = layout(navigation);
        assertFalse(navigation.move(Direction.LEFT, layout));
        assertSame(a, navigation.focus());
        assertTrue(navigation.move(Direction.RIGHT, layout));
        assertSame(b, navigation.focus());
        assertFalse(navigation.move(Direction.RIGHT, layout));
        assertFalse(navigation.move(Direction.UP, layout));
        assertFalse(navigation.move(Direction.DOWN, layout));
        assertTrue(navigation.move(Direction.LEFT, layout));
        assertSame(a, navigation.focus());
    }

    public void testTheArrowsMoveUpAndDownInATallMap() {
        final MapGroup stacked = leaf("S.java", item("x", 6), item("y", 6));
        final MapNavigation navigation = new MapNavigation(stacked);
        navigation.focusFirst();
        final MapLayout layout = MapLayout.of(stacked, 100, 600, 20);
        final MapNode top = navigation.focus();
        assertTrue(navigation.move(Direction.DOWN, layout));
        assertNotSame(top, navigation.focus());
        assertFalse(navigation.move(Direction.DOWN, layout));
        assertTrue(navigation.move(Direction.UP, layout));
        assertSame(top, navigation.focus());
    }

    public void testAnArrowBetweenGroups() {
        final MapNavigation navigation = new MapNavigation(pack);
        navigation.focusFirst();
        assertSame(first, navigation.focus());
        assertTrue(navigation.move(Direction.RIGHT, layout(navigation)));
        assertSame(second, navigation.focus());
    }

    public void testWithASingleChildThereIsNowhereToGo() {
        final MapNavigation navigation = new MapNavigation(root);
        navigation.focusFirst();
        for (Direction direction : Direction.values()) {
            assertFalse(direction.name(), navigation.move(direction, layout(navigation)));
        }
        assertSame(pack, navigation.focus());
    }

    public void testAnEmptyMapHasNothingToFocus() {
        final MapNavigation navigation = new MapNavigation(parent(""));
        assertFalse(navigation.move(Direction.RIGHT, layout(navigation)));
        navigation.focusFirst();
        navigation.focusEnd(true);
        assertNull(navigation.focus());
        assertFalse(navigation.zoomIn());
    }

    public void testHomeAndEnd() {
        final MapNavigation navigation = new MapNavigation(first);
        navigation.focusEnd(true);
        assertSame(b, navigation.focus());
        navigation.focusEnd(false);
        assertSame(a, navigation.focus());
    }

    public void testFocusFirstKeepsWhatIsFocused() {
        final MapNavigation navigation = new MapNavigation(first);
        navigation.focus(b);
        navigation.focusFirst();
        assertSame(b, navigation.focus());
    }

    public void testOnlyAChildCanBeFocused() {
        final MapNavigation navigation = new MapNavigation(root);
        navigation.focus(a);
        assertNull(navigation.focus());
        navigation.focus(pack);
        assertSame(pack, navigation.focus());
        navigation.focus(item("a", 12));
        assertSame(pack, navigation.focus());
        navigation.focus(null);
        assertNull(navigation.focus());
    }

    public void testEnterGoesIntoAGroupAndEscapeComesBackToIt() {
        final MapNavigation navigation = new MapNavigation(root);
        navigation.focusFirst();
        assertTrue(navigation.zoomIn());
        assertSame(pack, navigation.view());
        assertTrue(navigation.isZoomed());
        assertSame(first, navigation.focus());
        assertTrue(navigation.zoomIn());
        assertSame(first, navigation.view());
        assertEquals(List.of(root, pack, first), navigation.path());
        assertSame(a, navigation.focus());

        assertTrue(navigation.zoomOut());
        assertSame(pack, navigation.view());
        assertSame(first, navigation.focus());
        assertTrue(navigation.zoomOut());
        assertSame(root, navigation.view());
        assertSame(pack, navigation.focus());
        assertFalse(navigation.zoomOut());
        assertFalse(navigation.isZoomed());
        assertSame(pack, navigation.focus());
    }

    public void testEnterOnAnItemOrOnNothingDoesNotZoom() {
        final MapNavigation navigation = new MapNavigation(first);
        assertFalse(navigation.zoomIn());
        navigation.focusFirst();
        assertFalse(navigation.zoomIn());
        assertSame(first, navigation.view());
        assertSame(a, navigation.focus());
    }

    public void testZoomToAGroupAtAnyDepthTakesOneEscapePerLevel() {
        final MapNavigation navigation = new MapNavigation(root);
        assertTrue(navigation.zoomTo(first));
        assertEquals(List.of(root, pack, first), navigation.path());
        assertSame(a, navigation.focus());
        assertTrue(navigation.zoomOut());
        assertSame(pack, navigation.view());
        assertTrue(navigation.zoomOut());
        assertSame(root, navigation.view());
    }

    public void testZoomToAGroupNotInsideTheShownOne() {
        final MapNavigation navigation = new MapNavigation(root);
        assertTrue(navigation.zoomTo(pack));
        assertFalse(navigation.zoomTo(pack));
        assertFalse(navigation.zoomTo(root));
        assertFalse(navigation.zoomTo(leaf("other", item("z", 1))));
        assertEquals(List.of(root, pack), navigation.path());
    }

    public void testTheKeyboardSurvivesAZoomOutOnTheGroupItCameFrom() {
        final MapNavigation navigation = new MapNavigation(root);
        navigation.zoomTo(second);
        assertSame(c, navigation.focus());
        navigation.zoomOut();
        navigation.zoomOut();
        assertSame(pack, navigation.focus());
        assertEquals(root, navigation.root());
    }

    public void testAStepOfThePathComesOutToIt() {
        final MapNavigation navigation = new MapNavigation(root);
        navigation.zoomTo(first);
        assertFalse(navigation.zoomOutTo(first));
        assertFalse(navigation.zoomOutTo(second));
        assertTrue(navigation.zoomOutTo(root));
        assertSame(root, navigation.view());
        assertSame(pack, navigation.focus());
        assertFalse(navigation.isZoomed());
    }

    // New results: the same names, of another map
    public void testTheMapOfNewerResultsGoesWhereTheUserWas() {
        final MapNavigation before = new MapNavigation(root);
        before.zoomTo(first);
        before.focus(b);
        final MapItem newB = item("b", 40);
        final MapGroup newFirst = leaf("A.java", newB, a);
        final MapNavigation after = new MapNavigation(parent("", parent("p", second, newFirst)));
        after.resume(before);
        assertSame(newFirst, after.view());
        assertEquals(3, after.path().size());
        assertSame(newB, after.focus());
    }

    public void testWhereTheUserWasMayBeGone() {
        final MapNavigation before = new MapNavigation(root);
        before.zoomTo(first);
        final MapGroup newPack = parent("p", leaf("K.kt", c));
        final MapNavigation after = new MapNavigation(parent("", newPack));
        after.resume(before);
        assertSame(newPack, after.view());
        assertNull(after.focus());
    }
}
