package stau.metro.cli;

import com.intellij.diagnostic.ThreadDumper;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import java.io.PrintStream;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/// The time limit of the command for getting a project ready to measure, so that a start that never ends (a startup
/// activity of another plugin that hangs, an import that never returns) does not hold a CI job until the job itself
/// times out.
///
/// When the limit passes, the message that says what was awaited is printed at once, before anything else is tried, so
/// that it is seen even if what the command waits for never returns; then the indicator of the command is cancelled,
/// which ends the waits that respect it. [#run] and [#disarm] then fail with a [CommandException] of that message,
/// marked as reported.
///
/// The limit starts when the object is created. It either passes or is disarmed, never both: the alarm and the end of
/// the waits race for one state.
final class StartupTimeout {

    private enum State {
        WAITING, EXPIRED, DISARMED
    }

    private static final Logger LOG = Logger.getInstance(StartupTimeout.class);

    private final Duration limit;
    private final PrintStream log;
    private final AtomicReference<State> state = new AtomicReference<>(State.WAITING);
    private final ScheduledFuture<?> alarm;
    private volatile @Nullable @Nls String awaited;
    // Set by the alarm before the state can be seen as expired by the command
    private volatile @Nullable @Nls String message;

    /// @param limit     how long the command may wait
    /// @param indicator the indicator of the command, cancelled when the limit passes
    /// @param log       where the message of the limit is printed when it passes
    StartupTimeout(@NotNull Duration limit, @NotNull ProgressIndicator indicator, @NotNull PrintStream log) {
        this.limit = limit;
        this.log = log;
        alarm = AppExecutorUtil.getAppScheduledExecutorService().schedule(() -> expire(indicator),
                limit.toMillis(), TimeUnit.MILLISECONDS);
    }

    // On the thread of the alarm, which is under no indicator: the message can be built there
    private void expire(@NotNull ProgressIndicator indicator) {
        @Nls String text = null;
        try {
            text = MetroBundle.message("cli.error.timeout", limit.toMinutes(),
                    Objects.requireNonNullElse(awaited, MetroBundle.message("cli.timeout.awaiting.project")));
        } finally {
            message = text != null ? text : "Timed out after " + limit.toMinutes() + " minutes";
            if (state.compareAndSet(State.WAITING, State.EXPIRED)) {
                log.println(message);
                log.flush();
                // Where the command hung, in idea.log, before the cancellation unwinds it: the message says only what
                // it was waiting for
                LOG.warn("The headless metrics command timed out waiting for " + awaited + "\n"
                        + ThreadDumper.dumpThreadsToString());
                indicator.cancel();
            }
        }
    }

    /// Records what the command waits for from now on, for the message of the limit.
    ///
    /// @param what what follows "waiting for" in the message, such as "the project to be indexed"
    void awaiting(@NotNull @Nls String what) {
        awaited = what;
    }

    /// Stops the limit, if it has not passed: from now on the command is not cancelled by it. Called once the waits
    /// are over, while the command can still undo what it did (close the project) if the limit passed.
    ///
    /// @throws CommandException if the limit has passed
    void disarm() {
        if (!state.compareAndSet(State.WAITING, State.DISARMED) && state.get() == State.EXPIRED) {
            throw failure(null);
        }
        alarm.cancel(false);
    }

    /// Stops the limit, if it has not passed, without failing: for a command that fails on its own and has to undo
    /// what it did, so that its failure, not the limit passing while it undoes, is the one reported.
    void stop() {
        if (state.compareAndSet(State.WAITING, State.DISARMED)) {
            alarm.cancel(false);
        }
    }

    /// Runs the action, which waits under the indicator and ends with [#disarm] when it has something to undo, and
    /// stops the limit when it ends. If the limit passed, the action fails with a [CommandException] whatever it failed
    /// with: a cancellation, or what the cancellation made of it (a project that did not open, a configurator that
    /// failed). Otherwise its failure is left as it is.
    ///
    /// @throws CommandException if the limit passed
    <T> T run(@NotNull Supplier<T> action) {
        try {
            final T result = action.get();
            // An action that did not disarm the limit, which passed as it ended: the indicator is cancelled
            disarm();
            return result;
        } catch (RuntimeException | Error e) {
            if (state.get() != State.EXPIRED || e instanceof CommandException command && command.isReported()) {
                throw e;
            }
            throw failure(e);
        } finally {
            stop();
        }
    }

    private @NotNull CommandException failure(@Nullable Throwable cause) {
        // The reported exception says only that the limit passed: what the waits failed with goes to idea.log
        if (cause != null && !(cause instanceof CancellationException)) {
            LOG.warn("The headless metrics command failed after its time limit", cause);
        }
        return new CommandException(Objects.requireNonNull(message), cause, true);
    }
}
