package stau.metro.ui.map;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.concurrency.CancellablePromise;

import java.util.concurrent.Callable;
import java.util.function.Consumer;

/// What the map needs of the results tab it is in.
public interface MapHost {

    /// Runs the work off the EDT, without a read action and under an indicator, and then `shown` in the EDT with what
    /// it gives. Closing the results tab, or cancelling the promise, stops it, and nothing is shown.
    <T> @NotNull CancellablePromise<T> compute(@NotNull Callable<T> work, @NotNull Consumer<T> shown);

    /// Selects the element in the table of its level.
    ///
    /// @return false when the table does not have it
    boolean showInTable(@NotNull MapElement element);
}
