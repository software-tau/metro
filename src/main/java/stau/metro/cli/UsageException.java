package stau.metro.cli;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;

/// A command line the headless command cannot take: a wrong option or value. The command prints the message and a
/// hint to the usage.
public class UsageException extends CommandException {

    public UsageException(@NotNull @Nls String message) {
        super(message);
    }
}
