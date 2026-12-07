package stau.metro.run;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ExceptionUtil;
import stau.metro.testutil.WriteInterruption;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class SmartReadActionTest extends BasePlatformTestCase {

    public void testRefusesToWaitInsideAReadAction() {
        final Future<String> future = inBackground(
                () -> ReadAction.computeBlocking(() -> SmartReadAction.compute(getProject(), () -> "ran")));

        final Throwable failure = failureOf(future);

        assertNotNull("SmartReadAction ran inside a read action", failure);
        assertNotNull(ExceptionUtil.getThrowableText(failure),
                causeWithMessage(failure, "SmartReadAction cannot wait for indexing inside a read action"));
    }

    public void testStopsWhenTheProjectIsDisposed() {
        final Project project = getProject();
        // the real project for everything, so DumbService.getInstance returns the real service, but closed
        final Project disposed = (Project) Proxy.newProxyInstance(Project.class.getClassLoader(),
                new Class<?>[]{Project.class},
                (proxy, method, args) -> "isDisposed".equals(method.getName()) ? true : method.invoke(project, args));
        final AtomicBoolean ran = new AtomicBoolean();

        final Throwable failure = failureOf(inBackground(() -> SmartReadAction.compute(disposed, () -> {
            ran.set(true);
            return null;
        })));

        assertNotNull("SmartReadAction did not stop", failure);
        assertNotNull(ExceptionUtil.getThrowableText(failure),
                ExceptionUtil.findCause(failure, ProcessCanceledException.class));
        assertFalse(ran.get());
    }

    // A write action that comes while the action runs cancels it, runs, and the action runs again from its start.
    // Another write action may cancel an attempt before the one of the test: the attempts wait for it until it has run
    public void testAWriteActionInterruptsTheActionWhichRunsAgain() {
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger attempts = new AtomicInteger();
        final WriteInterruption write = WriteInterruption.of(getProject(), () -> events.add("write"));

        final Future<String> future = inBackground(() -> SmartReadAction.compute(getProject(), () -> {
            events.add("attempt " + attempts.incrementAndGet());
            write.interruptUntilDone();
            return "ran";
        }));

        assertEquals("ran", PlatformTestUtil.waitForFuture(future, 60_000));
        // attempt 1, those that other write actions cancelled, the write, and the attempt that completed after it
        final List<String> seen = List.copyOf(events);
        assertTrue(seen.toString(), attempts.get() >= 2);
        assertEquals(seen.toString(), "attempt 1", seen.getFirst());
        assertEquals(seen.toString(), 1, Collections.frequency(seen, "write"));
        assertEquals(seen.toString(), List.of("write", "attempt " + attempts.get()),
                seen.subList(seen.size() - 2, seen.size()));
    }

    private static <T> Future<T> inBackground(Callable<T> action) {
        // executeOnPooledThread drops the exception of its task, so the future carries it
        final CompletableFuture<T> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                final Object[] result = new Object[1];
                ProgressManager.getInstance().runProcess(() -> {
                    try {
                        result[0] = action.call();
                    } catch (RuntimeException | Error e) {
                        throw e;
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }, new EmptyProgressIndicator());
                @SuppressWarnings("unchecked") final T value = (T) result[0];
                future.complete(value);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    // null when the action completed normally
    private static Throwable failureOf(Future<?> future) {
        try {
            PlatformTestUtil.waitForFuture(future, 10_000);
            return null;
        } catch (AssertionError error) {
            return error;
        }
    }

    private static Throwable causeWithMessage(Throwable failure, String text) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(text)) {
                return t;
            }
        }
        return null;
    }
}
