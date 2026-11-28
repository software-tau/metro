package stau.metro.metrics.dependency;

import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiClass;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public class LongLoopCancellationTest extends MetricTestCase {

    public void testComponentSearchStopsWhenTheRunIsCancelled() {
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final AtomicInteger calls = new AtomicInteger();
        final ComponentGraph<Integer> graph = new ComponentGraph<>(n -> {
            if (calls.incrementAndGet() == 10) {
                indicator.cancel();
            }
            return n < 999 ? Set.of(n + 1) : Collections.emptySet();
        });

        try {
            ProgressManager.getInstance().runProcess(() -> graph.component(0), indicator);
            fail("The search must stop when the run is cancelled");
        } catch (ProcessCanceledException expected) {
            assertEquals(10, calls.get());
        }
    }

    public void testTransitiveDependentsStopWhenTheRunIsCancelled() {
        final List<PsiClass> classes = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            classes.add(myFixture.addClass("class C" + i + " {}"));
        }
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final AtomicInteger calls = new AtomicInteger();
        final DependencyMap map = new DependencyMap() {
            @Override
            public Set<PsiClass> calculateDependents(PsiClass aClass) {
                if (calls.incrementAndGet() == 5) {
                    indicator.cancel();
                }
                final int next = classes.indexOf(aClass) + 1;
                return next < classes.size() ? Set.of(classes.get(next)) : Collections.emptySet();
            }
        };

        try {
            ProgressManager.getInstance().runProcess(() -> map.calculateTransitiveDependents(classes.getFirst()), indicator);
            fail("The search must stop when the run is cancelled");
        } catch (ProcessCanceledException expected) {
            assertEquals(5, calls.get());
        }
    }
}
