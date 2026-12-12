package stau.metro.bench;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import stau.metro.metrics.dependency.MethodCallMap;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.ref.Reference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/// Measures the memory that the call counts of [MethodCallMap] keep when many methods override one that is called
/// often: an interface `Handler` whose `handle()` is called [#CALLS] times, and [#IMPLEMENTATIONS] classes that
/// implement it, each `handle()` counted with the calls of the interface. The test fails if a count is not
/// [#CALLS].
///
/// It reports the heap that the map retains once every count is known (used heap after a full collection with the map
/// reachable, minus the same before the map was made) and the peak of the heap during the counting, after a warm-up
/// run that loads the syntax trees of the calling files, so that neither measure includes them. Both come from the
/// garbage collector and are approximate, to a few hundred kilobytes.
///
/// Run with `./gradlew test -Pbenchmark=true --tests stau.metro.bench.MethodCallMapMemoryBenchmark`.
public class MethodCallMapMemoryBenchmark extends LightJavaCodeInsightFixtureTestCase {

    private static final int CALLS = 2_000;
    private static final int CALLS_PER_FILE = 100;
    private static final int IMPLEMENTATIONS = 300;

    public void testCountsOfManyOverridesOfACalledMethod() {
        myFixture.addClass("public interface Handler { void handle(); }");
        final List<PsiMethod> methods = new ArrayList<>();
        for (int i = 0; i < IMPLEMENTATIONS; i++) {
            final PsiClass implementation = myFixture.addClass(
                    "public class Handler" + i + " implements Handler { public void handle() {} }");
            methods.add(implementation.findMethodsByName("handle", false)[0]);
        }
        for (int file = 0; file < CALLS / CALLS_PER_FILE; file++) {
            myFixture.addClass("class Caller" + file + " { void call(Handler h) {\n"
                    + "h.handle();\n".repeat(CALLS_PER_FILE) + "} }");
        }

        countAll(new MethodCallMap(), methods);   // warm-up: loads the syntax trees of the callers
        final long before = usedHeapAfterCollection();
        resetPeaks();
        final long start = System.nanoTime();
        final MethodCallMap map = new MethodCallMap();
        countAll(map, methods);
        final long millis = (System.nanoTime() - start) / 1_000_000;
        final long peak = peakHeap();
        final long retained = usedHeapAfterCollection() - before;
        Reference.reachabilityFence(map);

        System.out.printf(Locale.ROOT, "%d calls of Handler.handle(), %d implementations%n", CALLS, IMPLEMENTATIONS);
        System.out.printf(Locale.ROOT, "Counting: %d ms%n", millis);
        System.out.printf(Locale.ROOT, "Heap retained by the map: %.1f MB%n", retained / 1e6);
        System.out.printf(Locale.ROOT, "Peak heap while counting: %.1f MB (%.1f MB before counting)%n", peak / 1e6,
                before / 1e6);
    }

    private static void countAll(MethodCallMap map, List<PsiMethod> methods) {
        for (PsiMethod method : methods) {
            assertEquals(CALLS, map.countCalls(method));
            assertEquals(CALLS, map.countProductCalls(method));
            assertEquals(0, map.countTestCalls(method));
        }
    }

    private static long usedHeapAfterCollection() {
        for (int i = 0; i < 3; i++) {
            System.gc();
        }
        final Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private static void resetPeaks() {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP) {
                pool.resetPeakUsage();
            }
        }
    }

    // the sum of the peaks of the heap pools, which may not have peaked at the same moment: an upper bound
    private static long peakHeap() {
        long peak = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP) {
                peak += pool.getPeakUsage().getUsed();
            }
        }
        return peak;
    }
}
