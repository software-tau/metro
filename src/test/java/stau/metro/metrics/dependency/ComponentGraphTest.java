package stau.metro.metrics.dependency;

import junit.framework.TestCase;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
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
        // once to find the components and once to link each one to those it depends on
        assertTrue("successor calls: " + successorCalls.get(), successorCalls.get() <= 2 * size);
    }

    // a chain whose every element reaches all the elements after it
    public void testReachableCountOfALongChain() {
        final int length = 10_000;
        final ComponentGraph<Integer> graph = new ComponentGraph<>(n -> n + 1 < length ? Set.of(n + 1) : Set.of());

        for (int i = 0; i < length; i++) {
            assertEquals(length - 1 - i, graph.reachableCount(i));
        }
    }

    // components found by a later search depend on those found earlier, whose counts are already worked out
    public void testReachableCountAfterLaterSearches() {
        threeElementCycle();
        edge("top", "a");
        edge("other", "d");
        edge("above", "top");
        edge("above", "other");
        final ComponentGraph<String> graph = graph();

        assertEquals(0, graph.reachableCount("d"));
        assertEquals(3, graph.reachableCount("b"));
        assertEquals(1, graph.reachableCount("other"));
        assertEquals(6, graph.reachableCount("above"));
        assertEquals(4, graph.reachableCount("top"));
    }

    // the bit set propagation against the breadth-first walk it replaced, over random graphs with cycles, the
    // elements queried in a random order after a random search for components, so that Tarjan's algorithm starts
    // from different elements
    public void testReachableCountMatchesTheBreadthFirstWalkOnRandomGraphs() {
        final Random random = new Random(51);
        for (int round = 0; round < 300; round++) {
            final int size = 1 + random.nextInt(round < 200 ? 40 : 400);
            final List<Set<Integer>> successors = randomGraph(random, size);
            final ComponentGraph<Integer> graph = new ComponentGraph<>(successors::get);
            final ReachableCounts.BreadthFirstWalk<Integer> walk =
                    new ReachableCounts.BreadthFirstWalk<>(successors::get);
            final List<Integer> order = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                order.add(i);
            }
            Collections.shuffle(order, random);
            for (final Integer element : order.subList(0, random.nextInt(size + 1))) {
                graph.component(element);
            }
            Collections.shuffle(order, random);
            for (final Integer element : order) {
                assertEquals("round " + round + ", element " + element + " of " + successors,
                        walk.reachableCount(element), graph.reachableCount(element));
            }
        }
    }

    public void testReachableCountsOfLargerRandomGraphsMatchTheBreadthFirstWalk() {
        final Random random = new Random(1_000);
        for (int round = 0; round < 20; round++) {
            final List<Set<Integer>> successors = randomGraph(random, 2_000);

            assertTrue("round " + round, Arrays.equals(ReachableCounts.breadthFirst(successors),
                    ReachableCounts.bitSets(successors)));
        }
    }

    // The counts do not depend on what the graph was given: every element, some of them or none, the elements
    // queried in a random order, some of them first searched for their components, over sparse and dense graphs.
    // Once every element is counted, no set of reachable elements is left.
    public void testReachableCountsMatchTheBreadthFirstWalkWhateverElementsTheGraphIsGiven() {
        final Random random = new Random(128);
        for (int round = 0; round < 600; round++) {
            final int size = 1 + random.nextInt(round < 400 ? 40 : 300);
            final boolean dense = random.nextBoolean();
            final List<Set<Integer>> successors = randomGraph(random, size, dense ? size / 3.0 : 4);
            final List<Integer> order = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                order.add(i);
            }
            Collections.shuffle(order, random);
            final int given = switch (round % 3) {
                case 0 -> size;
                case 1 -> random.nextInt(size + 1);
                default -> 0;
            };
            final List<Integer> elements = List.copyOf(order.subList(0, given));
            final ComponentGraph<Integer> graph = new ComponentGraph<>(successors::get, () -> elements);
            final ReachableCounts.BreadthFirstWalk<Integer> walk =
                    new ReachableCounts.BreadthFirstWalk<>(successors::get);
            Collections.shuffle(order, random);
            for (final Integer element : order.subList(0, random.nextInt(size + 1))) {
                graph.component(element);
            }
            Collections.shuffle(order, random);
            for (final Integer element : order) {
                assertEquals("round " + round + " (" + given + " given), element " + element + " of " + successors,
                        walk.reachableCount(element), graph.reachableCount(element));
            }
            assertEquals("round " + round, 0, graph.setsHeld());
        }
    }

    // each set is passed on to the element before it in the chain, which gathers its own in it
    public void testALongChainHoldsTwoSetsAtMost() {
        final int length = 10_000;
        final List<Integer> elements = new ArrayList<>();
        for (int i = 0; i < length; i++) {
            elements.add(i);
        }
        final ComponentGraph<Integer> graph =
                new ComponentGraph<>(n -> n + 1 < length ? Set.of(n + 1) : Set.of(), () -> elements);

        for (int i = 0; i < length; i++) {
            assertEquals(length - 1 - i, graph.reachableCount(i));
        }
        assertTrue("sets held at once: " + graph.mostSetsHeld(), graph.mostSetsHeld() <= 2);
    }

    // Classes in a chain that all use one class, and the other way round, the dependents of that class: the class
    // that every other uses keeps one set for all of them, and in the dependents it gathers the sets of the others
    // as they are worked out
    public void testAClassThatEveryOtherUsesKeepsFewSetsEitherWay() {
        final int size = 2_000;
        final List<Set<Integer>> uses = new ArrayList<>();
        final List<Set<Integer>> usedBy = new ArrayList<>();
        final List<Integer> elements = new ArrayList<>();
        for (int i = 0; i <= size; i++) {
            uses.add(new LinkedHashSet<>());
            usedBy.add(new LinkedHashSet<>());
            elements.add(i);
        }
        for (int i = 1; i <= size; i++) {
            uses.get(i).add(0);
            usedBy.get(0).add(i);
            if (i < size) {
                uses.get(i).add(i + 1);
                usedBy.get(i + 1).add(i);
            }
        }
        for (final List<Set<Integer>> successors : List.of(uses, usedBy)) {
            final ComponentGraph<Integer> graph = new ComponentGraph<>(successors::get, () -> elements);
            final ReachableCounts.BreadthFirstWalk<Integer> walk =
                    new ReachableCounts.BreadthFirstWalk<>(successors::get);
            for (int i = 0; i <= size; i++) {
                assertEquals(walk.reachableCount(i), graph.reachableCount(i));
            }
            assertTrue("sets held at once: " + graph.mostSetsHeld(), graph.mostSetsHeld() <= 3);
            assertEquals(0, graph.setsHeld());
        }
    }

    private static List<Set<Integer>> randomGraph(Random random, int size) {
        return randomGraph(random, size, 4);
    }

    // Mostly forward edges, so that elements reach many others without one cycle swallowing the graph; some backward
    // ones, which make cycles, and some to the element itself; elements without successors. The density, up to the
    // given mean degree, and the share of backward edges change from graph to graph.
    private static List<Set<Integer>> randomGraph(Random random, int size, double maxMeanDegree) {
        final double meanDegree = random.nextDouble() * maxMeanDegree;
        final double backward = random.nextDouble() * 0.3;
        final List<Set<Integer>> successors = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            final Set<Integer> out = new LinkedHashSet<>();
            final long degree = Math.round(random.nextDouble() * 2 * meanDegree);
            for (int e = 0; e < degree; e++) {
                if (i == size - 1 || random.nextDouble() < backward) {
                    out.add(random.nextInt(i + 1));
                } else {
                    out.add(i + 1 + random.nextInt(size - i - 1));
                }
            }
            successors.add(out);
        }
        return successors;
    }
}
