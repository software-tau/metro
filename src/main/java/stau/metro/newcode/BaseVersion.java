package stau.metro.newcode;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.UnreadableChangeException;

/// The version of a file that its new code is compared with.
public interface BaseVersion {

    /// The branch that the version is from, or `null` for the one of the last commit.
    @Nullable @NonNls String branch();

    /// What tells the version from others of the file: two with the same one have the same text.
    @NotNull Object id();

    /// The text of the version with `\n` between its lines, or `null` if the file was not there: all its code is new.
    /// It may run the version control system, so it is neither for the EDT nor for a read action.
    ///
    /// @throws UnreadableChangeException if it cannot be read
    @Nullable String text();
}
