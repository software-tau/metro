package stau.metro.metrics.dependency;

import stau.metro.metrics.dependency.DependencyCycles.Dependency;
import stau.metro.metrics.dependency.DependencyCycles.Group;
import stau.metro.metrics.dependency.DependencyCycles.Node;
import stau.metro.testutil.PlainTestCase;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/// The cycles that [DependencyCycles] picks in a group and how it finds the group of an element.
public class DependencyCyclesTest extends PlainTestCase {

    // `A>B B>A`, with the elements and the dependencies in an order that does not matter
    private static Group group(Map<String, Node> nodes, String dependencies) {
        final List<Dependency> all = new ArrayList<>();
        for (final String dependency : dependencies.split(" ")) {
            final String[] ends = dependency.split(">");
            all.add(new Dependency(node(nodes, ends[0]), node(nodes, ends[1]), null));
        }
        final List<Node> shuffled = new ArrayList<>(nodes.values());
        Collections.shuffle(shuffled, new Random(7));
        Collections.shuffle(all, new Random(7));
        return new Group(shuffled, all);
    }

    private static Node node(Map<String, Node> nodes, String name) {
        return nodes.computeIfAbsent(name, key -> new Node(key, List.of()));
    }

    private static String shortest(String dependencies, String start) {
        final Map<String, Node> nodes = new LinkedHashMap<>();
        return group(nodes, dependencies).shortestCycle(node(nodes, start)).toString();
    }

    public void testTheShortestCycleOfEachElement() {
        final String twoCycles = "A>B B>C C>D D>A C>B";

        assertEquals("[A -> B, B -> C, C -> D, D -> A]", shortest(twoCycles, "A"));
        assertEquals("[B -> C, C -> B]", shortest(twoCycles, "B"));
        assertEquals("[C -> B, B -> C]", shortest(twoCycles, "C"));
        assertEquals("[D -> A, A -> B, B -> C, C -> D]", shortest(twoCycles, "D"));
    }

    public void testOfTwoCyclesAsShortTheFirstByName() {
        assertEquals("[A -> B, B -> A]", shortest("A>C C>A A>B B>A", "A"));
        assertEquals("[A -> B, B -> D, D -> A]", shortest("A>C C>D A>B B>D D>A", "A"));
    }

    public void testTheWayToAnotherElementAndBack() {
        final Map<String, Node> nodes = new LinkedHashMap<>();
        final Group group = group(nodes, "A>B B>A B>C C>B C>D D>A");

        assertEquals("[A -> B, B -> A]", group.thereAndBack(nodes.get("A"), nodes.get("B")).toString());
        // both the way and the way back go through B
        assertEquals("[A -> B, B -> C, C -> B, B -> A]", group.thereAndBack(nodes.get("A"), nodes.get("C")).toString());
        assertEquals("[A -> B, B -> C, C -> D, D -> A]", group.thereAndBack(nodes.get("A"), nodes.get("D")).toString());
    }

    public void testANestedClassIsInTheCyclesOfItsTopLevelClass() {
        final Map<String, Node> nodes = new LinkedHashMap<>();
        final Group group = group(nodes, "p.A>p.B p.B>p.A");
        final DependencyCycles cycles = new DependencyCycles(List.of(group), List.of());

        assertSame(nodes.get("p.A"), cycles.ofClass("p.A", null).node());
        assertSame(nodes.get("p.A"), cycles.ofClass("p.A.Inner.Deep", null).node());
        assertSame(group, cycles.ofClass("p.B", null).group());
        assertNull(cycles.ofClass("p.C", null));
        assertNull(cycles.ofClass("p", null));
        assertNull("the cycles of classes are not those of packages", cycles.ofPackage("p.A"));
    }

    public void testAChainOfThousandsOfElements() {
        final StringBuilder chain = new StringBuilder();
        for (int i = 0; i < 20_000; i++) {
            chain.append(i).append('>').append((i + 1) % 20_000).append(' ');
        }
        final Map<String, Node> nodes = new LinkedHashMap<>();

        assertEquals(20_000, group(nodes, chain.toString()).shortestCycle(nodes.get("0")).size());
    }
}
