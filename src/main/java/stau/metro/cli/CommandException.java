package stau.metro.cli;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// Why the headless command stops with [ExitCode#ERROR]: a message for the user, in the language of the plugin, which
/// the command prints as it is. Unchecked, so that it crosses the read actions and progress processes of the command.
public class CommandException extends RuntimeException {

    private final boolean reported;

    public CommandException(@NotNull @Nls String message) {
        super(message);
        reported = false;
    }

    public CommandException(@NotNull @Nls String message, @NotNull Throwable cause) {
        super(message, cause);
        reported = false;
    }

    /// @param reported whether the message was already printed, so that the command does not print it again
    CommandException(@NotNull @Nls String message, @Nullable Throwable cause, boolean reported) {
        super(message, cause);
        this.reported = reported;
    }

    /// Whether the message was printed when the failure happened, such as that of the time limit ([StartupTimeout]).
    boolean isReported() {
        return reported;
    }

    @Override
    public @NotNull @Nls String getMessage() {
        return super.getMessage();
    }
}
