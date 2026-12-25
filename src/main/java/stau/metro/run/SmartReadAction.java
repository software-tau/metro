package stau.metro.run;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Ref;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// A read action that runs only in smart mode, waiting for indexing first, and that yields to write actions, for the
/// background thread of a run.
///
/// Off the EDT it waits until indexing ends, takes a non-blocking read action ([ReadAction#nonBlocking]) and checks
/// again inside it, and starts over if indexing began meanwhile: the action never runs in dumb mode. A write action
/// that is about to start cancels the action in progress (its PSI calls throw `ProcessCanceledException`), runs, and
/// then the action runs again from its start, in a new read action. **The action may therefore run several times**:
/// only the attempt that completes counts, so an action must change nothing that outlives it before it completes, or
/// must do it last, in a non-cancelable section (`ProgressManager#executeNonCancelableSection`), where no write can
/// interrupt it. It must not be called from inside a read action, where it could neither wait for indexing nor yield
/// (checked by an assertion).
///
/// On the EDT it cannot wait (dumb mode cannot end while the EDT waits, and no write action can come while it holds
/// the EDT), so it runs a blocking read action at once, in dumb mode too. What the action throws, other than the
/// cancellation of an attempt by a write action, reaches the caller.
public final class SmartReadAction {

    private SmartReadAction() {
    }

    /// Computes `action` inside a smart-mode read action that yields to write actions; see the class for what that
    /// asks of `action`.
    ///
    /// @param action what to compute, in the read action, maybe several times
    /// @return what the attempt of `action` that completed returned
    /// @throws ProcessCanceledException if the progress indicator of the thread is cancelled before the action
    ///                                  completes or the project is closed before it runs
    public static <T> T compute(@NotNull Project project, @NotNull Computable<T> action) {
        // on the EDT dumb mode cannot end while we wait: there the read action runs at once, in dumb mode too
        final boolean mayWait = !ApplicationManager.getApplication().isDispatchThread();
        assert !mayWait || !ApplicationManager.getApplication().isReadAccessAllowed()
                : "SmartReadAction cannot wait for indexing inside a read action";
        final DumbService dumbService = DumbService.getInstance(project);
        while (true) {
            ProgressManager.checkCanceled();
            if (mayWait) {
                waitForSmartMode(project);
            }
            final Ref<T> result = new Ref<>();
            final Computable<Boolean> attempt = () -> {
                // disposal happens under a write action, so it cannot start while this read action runs
                if (project.isDisposed()) {
                    throw new ProcessCanceledException();
                }
                if (mayWait && dumbService.isDumb()) {
                    return false;
                }
                result.set(action.compute());
                return true;
            };
            final boolean ran = mayWait
                    ? ReadAction.nonBlocking(attempt::compute).executeSynchronously()
                    : ReadAction.computeBlocking(attempt::compute);
            if (ran) {
                return result.get();
            }
        }
    }

    /// Waits until indexing ends, off the EDT and outside a read action. Meanwhile the progress of the thread, if it has
    /// one, says that this is what it waits for, instead of what it was doing.
    static void waitForSmartMode(@NotNull Project project) {
        final DumbService dumbService = DumbService.getInstance(project);
        final ProgressIndicator indicator = ProgressManager.getInstance().getProgressIndicator();
        if (indicator == null || !dumbService.isDumb()) {
            dumbService.waitForSmartMode();
            return;
        }
        final String text = indicator.getText();
        indicator.setText(MetroBundle.message("ui.progress.waiting-for-indexing"));
        try {
            dumbService.waitForSmartMode();
        } finally {
            indicator.setText(text);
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
