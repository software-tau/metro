package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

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

    /**
     * A column order with the width of each column, in parallel lists.
     */
    record Layout(@NotNull List<String> order, @NotNull List<Integer> widths) {
    }

    /**
     * Merges the layout of the columns a table shows into the saved one, so that a table with fewer columns does not
     * erase what is saved about the others. The shown columns take the order and the widths they have now. A saved
     * column that is not shown keeps its width and its place after the nearest shown column that precedes it in the
     * saved order (at the start, when none does), so it stays between the same neighbours when they move.
     *
     * @param known whether an id still names a column that may come back; the saved ids that do not (for instance
     *              those of an older format) are dropped
     * @param defaultWidth the width of a saved column that has none saved
     */
    static @NotNull Layout merge(@NotNull List<String> savedOrder, @NotNull List<Integer> savedWidths,
                                 @NotNull List<String> shownOrder, @NotNull List<Integer> shownWidths,
                                 @NotNull Predicate<String> known, int defaultWidth) {
        final Set<String> shown = new LinkedHashSet<>(shownOrder);
        final Map<String, Integer> widthOf = new HashMap<>();
        // The absent columns after each shown one, keyed by it; the key null is the start
        final Map<String, List<String>> absentAfter = new HashMap<>();
        String anchor = null;
        for (int i = 0; i < savedOrder.size(); i++) {
            final String id = savedOrder.get(i);
            if (shown.contains(id)) {
                anchor = id;
            } else if (known.test(id) && !widthOf.containsKey(id)) {
                widthOf.put(id, i < savedWidths.size() ? savedWidths.get(i) : defaultWidth);
                absentAfter.computeIfAbsent(anchor, key -> new ArrayList<>()).add(id);
            }
        }
        final List<String> order = new ArrayList<>(savedOrder.size() + shownOrder.size());
        final List<Integer> widths = new ArrayList<>(order.size());
        for (String id : absentAfter.getOrDefault(null, List.of())) {
            order.add(id);
            widths.add(widthOf.get(id));
        }
        for (int i = 0; i < shownOrder.size(); i++) {
            final String id = shownOrder.get(i);
            order.add(id);
            widths.add(shownWidths.get(i));
            for (String absent : absentAfter.getOrDefault(id, List.of())) {
                order.add(absent);
                widths.add(widthOf.get(absent));
            }
        }
        return new Layout(order, widths);
    }
}
