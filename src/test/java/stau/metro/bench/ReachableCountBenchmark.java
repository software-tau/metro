package stau.metro.bench;

import junit.framework.TestCase;
import stau.metro.metrics.dependency.ReachableCounts;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/// Times the transitive counts of every element of a large synthetic dependency graph, worked out by propagating bit
/// sets over the strongly connected components in reverse topological order (`ComponentGraph#reachableCount`) and by
/// a breadth-first walk per component, the algorithm that propagation replaced. The graph has 20,000 elements in
/// small cycles of one to five, each element with three dependencies on elements a little further on, so that the
/// components are many and each reaches thousands of others, as the classes of a large layered project do. The test
/// fails if the two give different counts. Both include finding the components.
///
/// Run with `./gradlew test -Pbenchmark=true --tests stau.metro.bench.ReachableCountBenchmark`. No IDE is needed:
/// it is a plain unit test, left out of the plain test task like the other benchmarks.
public class ReachableCountBenchmark extends TestCase {

    private static final int ELEMENTS = 20_000;
    private static final int DEPENDENCIES = 3;
    private static final int REACH = 200;
    private static final int MEASURED_RUNS = 3;

    public void testBitSetsAgainstBreadthFirstWalk() {
        final List<Set<Integer>> graph = layeredGraph(new Random(51), ELEMENTS);
        // warm-up, on a smaller graph
        final List<Set<Integer>> small = layeredGraph(new Random(1), ELEMENTS / 10);
        ReachableCounts.bitSets(small);
        ReachableCounts.breadthFirst(small);

        final int[][] bitSets = new int[1][];
        final int[][] breadthFirst = new int[1][];
        final long bitSetMillis = median(() -> bitSets[0] = ReachableCounts.bitSets(graph));
        final long breadthFirstMillis = median(() -> breadthFirst[0] = ReachableCounts.breadthFirst(graph));

        assertTrue("the two algorithms give different counts", Arrays.equals(breadthFirst[0], bitSets[0]));
        final long edges = graph.stream().mapToLong(Set::size).sum();
        final double meanCount = Arrays.stream(bitSets[0]).average().orElse(0);
        System.out.printf(Locale.ROOT, "Graph: %d elements, %d edges, mean transitive count %.0f%n", graph.size(),
                edges, meanCount);
        System.out.printf(Locale.ROOT, "Bit sets: median %d ms of %d runs%n", bitSetMillis, MEASURED_RUNS);
        System.out.printf(Locale.ROOT, "Breadth-first walk per component: median %d ms of %d runs%n",
                breadthFirstMillis, MEASURED_RUNS);
    }

    private static long median(Runnable run) {
        final long[] millis = new long[MEASURED_RUNS];
        for (int i = 0; i < MEASURED_RUNS; i++) {
            final long start = System.nanoTime();
            run.run();
            millis[i] = (System.nanoTime() - start) / 1_000_000;
        }
        Arrays.sort(millis);
        return millis[MEASURED_RUNS / 2];
    }

    // cycles of one to five consecutive elements; each element also depends on DEPENDENCIES elements of the next
    // REACH, past its own cycle, so that every component reaches nearly every component after it
    private static List<Set<Integer>> layeredGraph(Random random, int size) {
        final List<Set<Integer>> graph = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            graph.add(new LinkedHashSet<>());
        }
        int start = 0;
        while (start < size) {
            final int end = Math.min(size, start + 1 + random.nextInt(5));
            for (int i = start; i < end; i++) {
                if (end - start > 1) {
                    graph.get(i).add(i + 1 < end ? i + 1 : start);
                }
                for (int d = 0; d < DEPENDENCIES && end < size; d++) {
                    graph.get(i).add(end + random.nextInt(Math.min(REACH, size - end)));
                }
            }
            start = end;
        }
        return graph;
    }
}
