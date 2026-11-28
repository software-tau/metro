package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Column orders of a results table as lists of column ids.
 */
final class ColumnOrder {

    private ColumnOrder() {
    }

    /**
     * @param known every column of the table; the first one is the element column
     * @return the saved ids that are known, in saved order, then the other known ids in known order; the element column
     * goes first unless the saved order places it
     */
    static @NotNull List<String> complete(@NotNull List<String> saved, @NotNull List<String> known) {
        final Set<String> order = new LinkedHashSet<>();
        final String element = known.get(0);
        if (!saved.contains(element)) {
            order.add(element);
        }
        for (String id : saved) {
            if (known.contains(id)) {
                order.add(id);
            }
        }
        order.addAll(known);
        return new ArrayList<>(order);
    }
}
