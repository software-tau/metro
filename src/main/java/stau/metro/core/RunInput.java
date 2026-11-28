package stau.metro.core;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.util.function.Function;

/// A datum that the computations of a run share and that is computed once per run, the first time one of them asks
/// for it with [RunContext#get]. It is declared as a constant next to the class of the value, for example
/// `InheritorMap.INPUT`.
///
/// An input is identified by its instance, not by its name or by the type of its value: two inputs of the same
/// type are different, and the same constant is the same input for every computation. The input itself holds no
/// state, so a constant may be used by any number of runs.
///
/// @param <T> the type of the value
public final class RunInput<T> {

    private final String name;
    private final Function<? super RunContext, ? extends T> compute;

    private RunInput(String name, Function<? super RunContext, ? extends T> compute) {
        this.name = name;
        this.compute = compute;
    }

    /// Declares an input.
    ///
    /// @param name    only to tell inputs apart when debugging; it does not take part in the identity
    /// @param compute builds the value from the context of the run, in the thread and the read-action state of
    ///                whoever asks first (see [RunContext]); it must return a non-null value, and if it throws,
    ///                nothing is kept
    public static <T> @NotNull RunInput<T> of(@NonNls @NotNull String name,
                                              @NotNull Function<? super RunContext, ? extends T> compute) {
        return new RunInput<>(name, compute);
    }

    /// Computes the value for a run; whoever implements [RunContext] calls it once per run and keeps the result.
    @NotNull T compute(@NotNull RunContext context) {
        return compute.apply(context);
    }

    @Override
    public String toString() {
        return "RunInput(" + name + ")";
    }
}
