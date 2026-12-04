package stau.metro.ui.charts;

import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/// The code of the elements of the table, shared by the maps of every metric of a dialog: the elements and their
/// lines are the same whatever the metric, so the pointers are asked for, and the lines counted, once.
final class MapSpans {

    private final Map<String, SmartPsiElementPointer<?>> pointers = new LinkedHashMap<>();
    private @Nullable Map<String, CodeSpan> spans;

    /// Called in the EDT: asks for the pointer of every element at once
    MapSpans(@NotNull Collection<String> names,
             @NotNull Function<String, @Nullable SmartPsiElementPointer<?>> finder) {
        for (String name : names) {
            final SmartPsiElementPointer<?> pointer = finder.apply(name);
            if (pointer != null) {
                pointers.putIfAbsent(name, pointer);
            }
        }
    }

    /// @return the pointer of each element that has code, by its name
    @NotNull Map<String, SmartPsiElementPointer<?>> pointers() {
        return pointers;
    }

    /// @return what pointers there are in a list, as the count reads them
    @NotNull List<Map.Entry<String, SmartPsiElementPointer<?>>> entries() {
        return List.copyOf(pointers.entrySet());
    }

    /// @return the spans of the elements, or null while they are not counted
    @Nullable Map<String, CodeSpan> spans() {
        return spans;
    }

    /// Keeps what a count found
    void counted(@NotNull Map<String, CodeSpan> counted) {
        spans = counted;
    }
}
