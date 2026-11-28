package stau.metro.core;

import com.intellij.analysis.AnalysisScope;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.concurrent.atomic.AtomicInteger;

public class RunContextTest extends BasePlatformTestCase {

    private RunContext newRun() {
        return new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
    }

    public void testInputIsComputedOncePerRun() {
        final AtomicInteger computations = new AtomicInteger();
        final RunInput<Object> input = RunInput.of("once", context -> {
            computations.incrementAndGet();
            return new Object();
        });
        final RunContext run = newRun();

        final Object first = run.get(input);
        final Object second = run.get(input);

        assertSame(first, second);
        assertEquals(1, computations.get());
    }

    public void testFailedComputationIsNotCached() {
        final AtomicInteger computations = new AtomicInteger();
        final RunInput<String> input = RunInput.of("flaky", context -> {
            if (computations.incrementAndGet() == 1) {
                throw new IllegalStateException("first time");
            }
            return "second";
        });
        final RunContext run = newRun();

        try {
            run.get(input);
            fail("the first computation should have thrown");
        } catch (IllegalStateException expected) {
            assertEquals("first time", expected.getMessage());
        }

        assertEquals("second", run.get(input));
        assertEquals(2, computations.get());
    }

    public void testRunsDoNotShareInputs() {
        final AtomicInteger computations = new AtomicInteger();
        final RunInput<Object> input = RunInput.of("per run", context -> {
            computations.incrementAndGet();
            return new Object();
        });

        final Object inFirstRun = newRun().get(input);
        final Object inSecondRun = newRun().get(input);

        assertNotSame(inFirstRun, inSecondRun);
        assertEquals(2, computations.get());
    }

    public void testComputationMayAskForAnotherInput() {
        final RunInput<String> base = RunInput.of("base", context -> "base");
        final RunInput<String> derived = RunInput.of("derived", context -> context.get(base) + "+derived");

        assertEquals("base+derived", newRun().get(derived));
    }

    public void testAnInputThatAsksForItselfFailsClearly() {
        final RunInput<?>[] self = new RunInput<?>[1];
        self[0] = RunInput.of("narcissist", context -> context.get(self[0]));
        final RunInput<String> normal = RunInput.of("normal", context -> "fine");
        final RunContext run = newRun();

        try {
            run.get(self[0]);
            fail("the input asks for itself");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("narcissist"));
        }

        assertEquals("fine", run.get(normal));
    }

    public void testInputsOfTheSameTypeAreDifferent() {
        final RunInput<String> a = RunInput.of("same name", context -> "a");
        final RunInput<String> b = RunInput.of("same name", context -> "b");
        final RunContext run = newRun();

        assertEquals("a", run.get(a));
        assertEquals("b", run.get(b));
    }
}
