package stau.metro.run;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Ref;
import org.jetbrains.annotations.NotNull;

/// A blocking read action that runs only in smart mode, waiting for indexing first, for the background thread of a
/// run.
///
/// Off the EDT it waits until indexing ends, takes the read action and checks again inside it, and starts over if
/// indexing began meanwhile: the action runs once, never in dumb mode. It must not be called from inside a read
/// action, where it could not wait for indexing (checked by an assertion). On the EDT it cannot wait either (dumb
/// mode cannot end while the EDT waits), so it runs a read action at once, in dumb mode too.
///
/// The read action is blocking ([ReadAction#computeBlocking]): it does not yield to a write action, and a pending
/// one waits until the action ends. What the action throws reaches the caller.
public final class SmartReadAction {

    private SmartReadAction() {
    }

    /// Computes `action` inside a smart-mode read action.
    ///
    /// @param action what to compute, in the read action
    /// @return what `action` returned
    /// @throws ProcessCanceledException if the progress indicator of the thread is cancelled before the action runs
    ///                                  or the project is closed before it runs
    public static <T> T compute(@NotNull Project project, @NotNull Computable<T> action) {
        // on the EDT dumb mode cannot end while we wait: there the read action runs at once, in dumb mode too
        final boolean mayWait = !ApplicationManager.getApplication().isDispatchThread();
        assert !mayWait || !ApplicationManager.getApplication().isReadAccessAllowed()
                : "SmartReadAction cannot wait for indexing inside a read action";
        final DumbService dumbService = DumbService.getInstance(project);
        while (true) {
            ProgressManager.checkCanceled();
            if (mayWait) {
                dumbService.waitForSmartMode();
            }
            final Ref<T> result = new Ref<>();
            final boolean ran = ReadAction.computeBlocking(() -> {
                // disposal happens under a write action, so it cannot start while this read action runs
                if (project.isDisposed()) {
                    throw new ProcessCanceledException();
                }
                if (mayWait && dumbService.isDumb()) {
                    return false;
                }
                result.set(action.compute());
                return true;
            });
            if (ran) {
                return result.get();
            }
        }
    }

    /// [#compute] for an action without a result.
    public static void run(@NotNull Project project, @NotNull Runnable action) {
        compute(project, () -> {
            action.run();
            return null;
        });
    }
}
