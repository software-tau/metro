package stau.metro.metrics.dependency;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.IntStream;

/// Reachable counts by [ComponentGraph#reachableCount], which propagates bit sets over the components, and by
/// [BreadthFirstWalk], the algorithm it replaced, for the tests that compare them and for
/// `stau.metro.bench.ReachableCountBenchmark`.
public final class ReachableCounts {

    private ReachableCounts() {
    }

    /// The reachable count as [ComponentGraph] worked it out before the bit sets: a breadth-first walk over the
    /// components, from the component of the element, once per component. Each walk visits every component
    /// reachable from the start, so over a graph whose components each reach thousands of others it costs
    /// thousands of steps per component. The reference the bit set propagation must match.
    public static final class BreadthFirstWalk<T> {

        private final Function<T, Set<T>> successors;
        private final ComponentGraph<T> graph;
        // by identity: a component is a record, whose equals would compare the member sets
        private final Map<ComponentGraph.Component<T>, Integer> counts = new IdentityHashMap<>();

        public BreadthFirstWalk(Function<T, Set<T>> successors) {
            this.successors = successors;
            this.graph = new ComponentGraph<>(successors);
        }

        public int reachableCount(T element) {
            final ComponentGraph.Component<T> start = graph.component(element);
            final Integer cached = counts.get(start);
            if (cached != null) {
                return cached;
            }
            final Set<ComponentGraph.Component<T>> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            final Deque<ComponentGraph.Component<T>> pending = new ArrayDeque<>();
            visited.add(start);
            pending.add(start);
            int count = 0;
            while (!pending.isEmpty()) {
                final ComponentGraph.Component<T> component = pending.poll();
                count += component.members().size();
                for (final T member : component.members()) {
                    for (final T successor : successors.apply(member)) {
                        // found with start, so the lookup searches nothing
                        final ComponentGraph.Component<T> successorComponent = graph.component(successor);
                        if (visited.add(successorComponent)) {
                            pending.add(successorComponent);
                        }
                    }
                }
            }
            // the element itself is not counted
            final int out = count - 1;
            counts.put(start, out);
            return out;
        }
    }

    /// The reachable count of every node of the graph, node `i` having the successors `graph.get(i)`, asked in the
    /// order of the nodes, by [ComponentGraph#reachableCount] over a graph given every node, as the dependency map
    /// gives its graphs every element.
    public static int[] bitSets(List<? extends Set<Integer>> graph) {
        final List<Integer> nodes = IntStream.range(0, graph.size()).boxed().toList();
        final ComponentGraph<Integer> components = new ComponentGraph<>(graph::get, () -> nodes);
        final int[] out = new int[graph.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = components.reachableCount(i);
        }
        return out;
    }

    /// The same counts as [#bitSets], by [BreadthFirstWalk].
    public static int[] breadthFirst(List<? extends Set<Integer>> graph) {
        final BreadthFirstWalk<Integer> walk = new BreadthFirstWalk<>(graph::get);
        final int[] out = new int[graph.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = walk.reachableCount(i);
        }
        return out;
    }
}
