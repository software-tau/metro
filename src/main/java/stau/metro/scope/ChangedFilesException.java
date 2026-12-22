package stau.metro.scope;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;

/// The files changed since a reference could not be listed, or the commits that changed them counted: the reference does
/// not exist, it has no history in common with the current commit, the repository lacks part of its history, or the
/// version control system failed. The message is meant for the user, in the language
/// of the plugin; the reason lets a caller that does not show it to a user, such as the command line, tell the cases
/// apart.
public final class ChangedFilesException extends RuntimeException {

    /// Why the files could not be listed, for the cases a caller may want to handle on their own.
    public enum Reason {
        /// The reference does not exist, the system failed, or any other cause.
        OTHER,
        /// The reference and the current commit have no commit in common: the history of one of them is unrelated.
        NO_COMMON_HISTORY,
        /// As [#NO_COMMON_HISTORY], in a shallow clone: the common commit may be in the history that was left out, and
        /// fetching the full history would find it. Also a reference that no repository has when one of them is a
        /// shallow clone, which may have been cloned without it; and commits that cannot be counted in such a clone.
        SHALLOW_CLONE
    }

    private final @NotNull Reason reason;

    public ChangedFilesException(@NotNull @Nls String message) {
        this(Reason.OTHER, message);
    }

    public ChangedFilesException(@NotNull Reason reason, @NotNull @Nls String message) {
        super(message);
        this.reason = reason;
    }

    public ChangedFilesException(@NotNull @Nls String message, @NotNull Throwable cause) {
        super(message, cause);
        this.reason = Reason.OTHER;
    }

    public @NotNull Reason getReason() {
        return reason;
    }
}
