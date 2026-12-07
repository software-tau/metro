package stau.metro.testutil;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/// Interrupts the read action in progress with a real write action, from inside it: what a user who types while a run
/// is in progress does to the step of the run.
///
/// Another write action, of the platform, may cancel the read action before the one asked for does; the next attempt
/// then starts before that one has run. A test that checks what the attempt after the write saw makes one write with
/// [#of] and calls [#interruptUntilDone] in every attempt: until the write has run, each attempt waits to be cancelled,
/// so the attempt that completes is one that started after it. [#interrupt] asks for a write on each call, for the
/// tests that only check that a run with writes gives the values of a run without them.
public final class WriteInterruption {

    private final Project project;
    private final Runnable change;
    private final AtomicBoolean requested = new AtomicBoolean();
    private final AtomicBoolean done = new AtomicBoolean();

    private WriteInterruption(Project project, Runnable change) {
        this.project = project;
        this.change = change;
    }

    /// One write command that makes `change`, not asked for yet.
    public static WriteInterruption of(Project project, Runnable change) {
        return new WriteInterruption(project, change);
    }

    /// Unless the write has run, asks the EDT for it the first time and checks for cancellation until a write action
    /// cancels the read action of the caller; once the write has run, returns at once. The test must keep the EDT
    /// dispatching events while it waits, as `PlatformTestUtil#waitForFuture` does. Called inside a read action that
    /// yields to write actions.
    ///
    /// @throws ProcessCanceledException once a write action has cancelled the read action
    /// @throws AssertionError           if no write action has cancelled it after 30 seconds
    public void interruptUntilDone() {
        if (done.get()) {
            return;
        }
        if (requested.compareAndSet(false, true)) {
            ApplicationManager.getApplication().invokeLater(() -> WriteCommandAction.runWriteCommandAction(project,
                    () -> {
                        change.run();
                        done.set(true);
                    }));
        }
        awaitCancellation();
    }

    /// Whether the write has run.
    public boolean isDone() {
        return done.get();
    }

    /// Asks the EDT for a write command that makes `change`, and checks for cancellation until a write action, that
    /// one or another, cancels the read action of the caller: it never returns normally. The test must keep the EDT
    /// dispatching events while it waits, as `PlatformTestUtil#waitForFuture` does. Called inside a read action that
    /// yields to write actions.
    ///
    /// @throws ProcessCanceledException once a write action has cancelled the read action
    /// @throws AssertionError           if no write action has cancelled it after 30 seconds
    public static void interrupt(Project project, Runnable change) {
        ApplicationManager.getApplication().invokeLater(() -> WriteCommandAction.runWriteCommandAction(project, change));
        awaitCancellation();
    }

    private static void awaitCancellation() {
        // the deadline keeps a broken test from hanging the build
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            ProgressManager.checkCanceled();
            Thread.onSpinWait();
        }
        throw new AssertionError("No write action interrupted the read action");
    }
}
