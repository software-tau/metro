package stau.metro.changes;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// The content of a file before a change cannot be read, so the change cannot be compared.
public final class UnreadableChangeException extends RuntimeException {

    private final String file;

    /// @param file  the name of the file
    /// @param cause what the version control system said
    public UnreadableChangeException(@NotNull @NonNls String file, @Nullable Throwable cause) {
        super(file, cause);
        this.file = file;
    }

    /// The name of the file.
    public @NotNull @NonNls String getFile() {
        return file;
    }
}
