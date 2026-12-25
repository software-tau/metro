package stau.metro.ui.help;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Deque;

/// The pages that a window has shown, to go back and forward through them as in a browser. The window keeps the page it
/// shows and gives it here as the reader leaves it.
///
/// @param <P> a page, with what it takes to show it again
final class PageHistory<P> {

    private final Deque<P> back = new ArrayDeque<>();
    private final Deque<P> forward = new ArrayDeque<>();

    /// The page shown is left for a new one: going back returns to it, and there is nothing to go forward to.
    void leave(@NotNull P shown) {
        back.push(shown);
        forward.clear();
    }

    boolean canGoBack() {
        return !back.isEmpty();
    }

    boolean canGoForward() {
        return !forward.isEmpty();
    }

    /// The page to show instead of the one shown, to which going forward returns.
    @NotNull P goBack(@NotNull P shown) {
        final P page = back.pop();
        forward.push(shown);
        return page;
    }

    /// The page to show instead of the one shown, to which going back returns.
    @NotNull P goForward(@NotNull P shown) {
        final P page = forward.pop();
        back.push(shown);
        return page;
    }
}
