package stau.metro.testutil;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;

import java.util.concurrent.TimeUnit;

/// Interrupts the read action in progress with a real write action, from inside it: what a user who types while a run
/// is in progress does to the step of the run.
public final class WriteInterruption {

    private WriteInterruption() {
    }

    /// Asks the EDT for a write command that makes `change`, and checks for cancellation until the write action cancels
    /// the read action of the caller: it never returns normally. The test must keep the EDT dispatching events while it
    /// waits, as `PlatformTestUtil#waitForFuture` does. Called inside a read action that yields to write actions.
    ///
    /// @throws ProcessCanceledException once the write action has cancelled the read action
    /// @throws AssertionError           if no write action has cancelled it after 30 seconds
    public static void interrupt(Project project, Runnable change) {
        ApplicationManager.getApplication().invokeLater(() -> WriteCommandAction.runWriteCommandAction(project, change));
        // the deadline keeps a broken test from hanging the build
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            ProgressManager.checkCanceled();
            Thread.onSpinWait();
        }
        throw new AssertionError("No write action interrupted the read action");
    }
}
