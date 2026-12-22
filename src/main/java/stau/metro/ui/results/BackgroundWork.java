package stau.metro.ui.results;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Ref;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.concurrency.AsyncPromise;
import org.jetbrains.concurrency.CancellablePromise;

import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/// Works out off the EDT what the results show, and shows it in the EDT.
///
/// The work runs without a read action, so it must read only the results and what it is given: no PSI, files or
/// indexes. In a read action that gives way to the writes, every write action, as each key typed in an editor, would
/// start the work of a large run again from the beginning.
final class BackgroundWork {

    // The works that have not ended: neither shown, nor failed, nor stopped after they were cancelled
    private static final AtomicInteger IN_COURSE = new AtomicInteger();

    private BackgroundWork() {
    }

    /// Runs the work off the EDT, under an indicator that is cancelled with it, and then `shown` in the EDT with what
    /// it gives, unless it was cancelled before.
    ///
    /// @param lifetime what cancels the work when it is disposed, null for nothing; the project does too, in the EDT
    /// @return what cancels the work and tells, in any thread, that it failed or was cancelled
    static <T> @NotNull CancellablePromise<T> submit(@NotNull Project project, @Nullable Disposable lifetime,
                                                     @NotNull ModalityState modality, @NotNull Callable<T> work,
                                                     @NotNull Consumer<T> shown) {
        final AsyncPromise<T> promise = new AsyncPromise<>();
        final ProgressIndicator indicator = new EmptyProgressIndicator(modality);
        // Before the work starts: a promise without a handler logs its error itself
        promise.onError(error -> indicator.cancel());
        if (lifetime != null) {
            final Disposable cancelling = promise::cancel;
            if (!Disposer.tryRegister(lifetime, cancelling)) {
                promise.cancel();
                return promise;
            }
            promise.onProcessed(result -> Disposer.dispose(cancelling));
        }
        IN_COURSE.incrementAndGet();
        AppExecutorUtil.getAppExecutorService().execute(() -> {
            final Ref<T> result = new Ref<>();
            try {
                ProgressManager.getInstance().executeProcessUnderProgress(() -> result.set(call(work)), indicator);
            } catch (Throwable error) {
                promise.setError(error instanceof WorkException ? error.getCause() : error);
                IN_COURSE.decrementAndGet();
                return;
            }
            ApplicationManager.getApplication().invokeLater(() -> {
                try {
                    if (project.isDisposed()) {
                        promise.cancel();
                        return;
                    }
                    promise.setResult(result.get());
                    if (promise.isSucceeded()) {   // not cancelled before
                        shown.accept(result.get());
                    }
                } finally {
                    IN_COURSE.decrementAndGet();
                }
            }, modality);
        });
        return promise;
    }

    // For tests: whether some work has not ended yet
    static boolean isAnyInCourse() {
        return IN_COURSE.get() > 0;
    }

    private static <T> T call(Callable<T> work) {
        try {
            ProgressManager.checkCanceled();
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new WorkException(e);
        }
    }

    // Takes a checked exception of the work out of the runnable of the indicator
    private static final class WorkException extends RuntimeException {
        WorkException(Exception cause) {
            super(cause);
        }
    }
}
