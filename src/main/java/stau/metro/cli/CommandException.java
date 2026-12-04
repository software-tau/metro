package stau.metro.cli;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;

/// Why the headless command stops with [ExitCode#ERROR]: a message for the user, in the language of the plugin, which
/// the command prints as it is. Unchecked, so that it crosses the read actions and progress processes of the command.
public class CommandException extends RuntimeException {

    public CommandException(@NotNull @Nls String message) {
        super(message);
    }

    public CommandException(@NotNull @Nls String message, @NotNull Throwable cause) {
        super(message, cause);
    }

    @Override
    public @NotNull @Nls String getMessage() {
        return super.getMessage();
    }
}
