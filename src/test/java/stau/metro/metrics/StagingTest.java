package stau.metro.metrics;

import junit.framework.TestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/// The parts of a [Staging]: a read sees the step in progress at once, a commit keeps it and a rollback drops it.
public class StagingTest extends TestCase {

    private final Staging staging = new Staging();
    private final StagedCount count = staging.count();
    private final StagedSet<String> set = staging.set();
    private final CountsByKey<String> counts = staging.counts();
    private final MaximaByKey<String> maxima = staging.maxima();

    public void testAReadSeesTheStepInProgress() {
        count.add(3);
        count.increment();
        set.add("a");
        counts.add("k", 2);
        counts.increment("k");

        assertEquals(4, count.get());
        assertTrue(set.contains("a"));
        assertEquals(1, set.size());
        assertEquals(3, counts.get("k"));
        assertEquals(Set.of("k"), counts.keys());
    }

    public void testARollbackGoesBackToTheLastCommit() {
        count.add(2);
        set.add("a");
        counts.add("k", 1);
        staging.commit();
        count.add(5);
        set.add("b");
        counts.add("k", 4);
        counts.add("other", 0);

        staging.rollback();

        assertEquals(2, count.get());
        assertEquals(List.of("a"), elements());
        assertFalse(set.contains("b"));
        assertEquals(1, counts.get("k"));
        assertEquals(Set.of("k"), counts.keys());
    }

    public void testTheStepThatRunsAgainAfterARollbackCountsOnce() {
        set.add("a");
        count.increment();
        counts.increment("k");
        staging.commit();
        for (int attempt = 0; attempt < 3; attempt++) {
            staging.rollback();
            count.increment();
            counts.increment("k");
            set.add("b");
        }
        staging.commit();

        assertEquals(2, count.get());
        assertEquals(2, counts.get("k"));
        assertEquals(List.of("a", "b"), elements());
    }

    public void testAMaximumKeepsTheHighestValueOfTheStepInProgressAndOfTheCommitted() {
        assertEquals(0, maxima.get("k"));
        maxima.offer("k", 3);
        maxima.offer("k", 2);
        assertEquals(3, maxima.get("k"));
        staging.commit();
        maxima.offer("k", 1);
        maxima.offer("other", 4);
        assertEquals(3, maxima.get("k"));
        maxima.offer("k", 7);
        assertEquals(7, maxima.get("k"));
        assertEquals(4, maxima.get("other"));
    }

    public void testARollbackDropsTheValuesOfTheStepInProgressOfAMaximum() {
        maxima.offer("k", 3);
        staging.commit();
        maxima.offer("k", 9);
        maxima.offer("other", 5);

        staging.rollback();

        assertEquals(3, maxima.get("k"));
        assertEquals(0, maxima.get("other"));
    }

    public void testASetAddsAnElementOnceAndKeepsTheOrderOfTheFirstAdd() {
        assertTrue(set.add("b"));
        staging.commit();
        assertFalse(set.add("b"));
        assertTrue(set.add("a"));
        assertFalse(set.add("a"));
        staging.commit();
        assertTrue(set.add("c"));

        assertEquals(List.of("b", "a", "c"), elements());
        assertEquals(3, set.size());
    }

    private List<String> elements() {
        final List<String> elements = new ArrayList<>();
        set.forEach(elements::add);
        return elements;
    }
}
