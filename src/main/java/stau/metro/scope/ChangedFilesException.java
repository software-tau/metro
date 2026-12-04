package stau.metro.scope;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;

/// The files changed since a reference could not be listed: the reference does not exist, or the version control
/// system failed. The message is meant for the user, in the language of the plugin.
public final class ChangedFilesException extends RuntimeException {

    public ChangedFilesException(@NotNull @Nls String message) {
        super(message);
    }

    public ChangedFilesException(@NotNull @Nls String message, @NotNull Throwable cause) {
        super(message, cause);
    }
}
