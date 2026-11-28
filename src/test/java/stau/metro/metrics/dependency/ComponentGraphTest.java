package stau.metro.metrics.dependency;

import junit.framework.TestCase;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public class ComponentGraphTest extends TestCase {

    private final Map<String, Set<String>> edges = new HashMap<>();

    private void edge(String from, String to) {
        edges.computeIfAbsent(from, key -> new LinkedHashSet<>()).add(to);
    }

    private ComponentGraph<String> graph() {
        return new ComponentGraph<>(element -> edges.getOrDefault(element, Set.of()));
    }

    // a -> b -> c -> a, and only c leaves the cycle, towards d
    private void threeElementCycle() {
        edge("a", "b");
        edge("b", "c");
        edge("c", "a");
        edge("c", "d");
    }

    public void testIsolatedElementIsItsOwnComponentAtLevelOne() {
        final ComponentGraph.Component<String> component = graph().component("x");

        assertEquals(Set.of("x"), component.members());
        assertEquals(1, component.levelOrder());
        assertEquals(1, component.adjustedLevelOrder());
    }

    public void testChainLevels() {
        edge("a", "b");
        edge("b", "c");
        final ComponentGraph<String> graph = graph();

        assertEquals(3, graph.component("a").levelOrder());
        assertEquals(2, graph.component("b").levelOrder());
        assertEquals(1, graph.component("c").levelOrder());
    }

    public void testCycleLevelDoesNotDependOnQueryOrder() {
        threeElementCycle();
        for (List<String> order : List.of(List.of("a", "b", "c", "d"), List.of("b", "a", "d", "c"),
                List.of("c", "b", "a", "d"), List.of("d", "c", "a", "b"))) {
            final ComponentGraph<String> graph = graph();
            for (String element : order) {
                graph.component(element);
            }
            for (String element : List.of("a", "b", "c")) {
                assertEquals(order + " " + element, Set.of("a", "b", "c"), graph.component(element).members());
                assertEquals(order + " " + element, 2, graph.component(element).levelOrder());
                assertEquals(order + " " + element, 4, graph.component(element).adjustedLevelOrder());
            }
            assertEquals(Set.of("d"), graph.component("d").members());
            assertEquals(1, graph.component("d").levelOrder());
        }
    }

    public void testElementAboveACycleIsOneLevelAboveIt() {
        threeElementCycle();
        edge("top", "a");
        final ComponentGraph<String> graph = graph();

        assertEquals(3, graph.component("top").levelOrder());
        assertEquals(5, graph.component("top").adjustedLevelOrder());
    }

    public void testTwoCyclesWhereOneDependsOnTheOther() {
        edge("a", "b");
        edge("b", "a");
        edge("b", "z");
        edge("x", "y");
        edge("y", "x");
        edge("x", "a");
        final ComponentGraph<String> graph = graph();

        assertEquals(3, graph.component("y").levelOrder());
        assertEquals(Set.of("x", "y"), graph.component("x").members());
        assertEquals(Set.of("a", "b"), graph.component("a").members());
        assertEquals(2, graph.component("a").levelOrder());
        assertEquals(5, graph.component("y").adjustedLevelOrder());
    }

    public void testLongChainDoesNotOverflowTheStack() {
        final int length = 100_000;
        for (int i = 0; i < length; i++) {
            edge("n" + i, "n" + (i + 1));
        }

        assertEquals(length + 1, graph().component("n0").levelOrder());
    }

    public void testReachableCountLeavesOutTheElementItself() {
        threeElementCycle();
        edge("top", "a");
        final ComponentGraph<String> graph = graph();

        assertEquals(4, graph.reachableCount("top"));
        assertEquals(3, graph.reachableCount("a"));
        assertEquals(3, graph.reachableCount("c"));
        assertEquals(0, graph.reachableCount("d"));
        assertEquals(0, graph.reachableCount("isolated"));
    }

    public void testReachableCountOfAnElementOutsideTheCycleItReaches() {
        edge("a", "b");
        edge("b", "a");
        edge("x", "a");
        edge("x", "y");
        edge("y", "b");

        assertEquals(3, graph().reachableCount("x"));
    }

    // every member of a ring of thousands reaches all the others: the members share one count, worked out once
    public void testReachableCountOfAGreatRingIsLinear() {
        final int size = 5_000;
        final AtomicInteger successorCalls = new AtomicInteger();
        final ComponentGraph<Integer> graph = new ComponentGraph<>(n -> {
            successorCalls.incrementAndGet();
            return Set.of((n + 1) % size);
        });

        for (int i = 0; i < size; i++) {
            assertEquals(size - 1, graph.reachableCount(i));
        }
        assertTrue("successor calls: " + successorCalls.get(), successorCalls.get() <= 3 * size);
    }
}
