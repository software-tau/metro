package stau.metro.testutil;

import com.intellij.testFramework.LoggedErrorProcessor;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/// Runs code and captures what it logs as errors and warnings, so that a test can assert on it without the
/// error failing the test.
public final class LoggedErrors {

    private LoggedErrors() {
    }

    /// What a run logged: the message of each error and warning, and the throwable that came with it (`null` if
    /// it had none), at the same index.
    public record Logged(List<String> errors, List<Throwable> errorCauses, List<String> warnings,
                         List<Throwable> warningCauses) {
    }

    /// @return the messages of the errors logged by `run`
    public static List<String> loggedErrors(Runnable run) {
        return loggedErrors(run, new ArrayList<>());
    }

    /// @param warnings receives the messages of the warnings logged by `run`
    public static List<String> loggedErrors(Runnable run, List<String> warnings) {
        return loggedErrors(run, warnings, new ArrayList<>());
    }

    /// @param warnings receives the messages of the warnings logged by `run`
    /// @param causes   receives the throwable of each of those warnings (`null` if it has none)
    public static List<String> loggedErrors(Runnable run, List<String> warnings, List<Throwable> causes) {
        final List<String> errors = new ArrayList<>();
        LoggedErrorProcessor.executeWith(new LoggedErrorProcessor() {
            @Override
            public @NotNull Set<Action> processError(@NotNull String level, @NotNull String message,
                                                     String @NotNull [] details, Throwable t) {
                errors.add(message);
                return Action.NONE;
            }

            @Override
            public boolean processWarn(@NotNull String level, @NotNull String message, Throwable t) {
                synchronized (warnings) {
                    warnings.add(message);
                    causes.add(t);
                }
                return true;
            }
        }, run::run);
        return errors;
    }

    /// Runs `run` and returns the errors and the warnings it logged, with their throwables.
    public static Logged capture(Runnable run) {
        final List<String> errors = Collections.synchronizedList(new ArrayList<>());
        final List<Throwable> errorCauses = Collections.synchronizedList(new ArrayList<>());
        final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
        final List<Throwable> warningCauses = Collections.synchronizedList(new ArrayList<>());
        LoggedErrorProcessor.executeWith(new LoggedErrorProcessor() {
            @Override
            public @NotNull Set<Action> processError(@NotNull String level, @NotNull String message,
                                                     String @NotNull [] details, Throwable t) {
                errors.add(message);
                errorCauses.add(t);
                return Action.NONE;
            }

            @Override
            public boolean processWarn(@NotNull String level, @NotNull String message, Throwable t) {
                warnings.add(message);
                warningCauses.add(t);
                return true;
            }
        }, run::run);
        return new Logged(errors, errorCauses, warnings, warningCauses);
    }
}
