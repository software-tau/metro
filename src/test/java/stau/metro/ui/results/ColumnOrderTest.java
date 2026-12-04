package stau.metro.ui.results;

import junit.framework.TestCase;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

public class ColumnOrderTest extends TestCase {

    public void testCompleteKeepsTheSavedOrderAndAppendsTheOtherColumns() {
        assertEquals(List.of("NBD", "@e", "LOC", "v(G)"),
                ColumnOrder.complete(List.of("NBD", "@e", "gone"), List.of("@e", "LOC", "NBD", "v(G)")));
    }

    public void testCompletePutsTheElementColumnFirstWhenTheSavedOrderLacksIt() {
        assertEquals(List.of("@e", "v(G)", "LOC"),
                ColumnOrder.complete(List.of("v(G)", "LOC"), List.of("@e", "LOC", "v(G)")));
    }

    private static final Predicate<String> ALL = id -> true;

    public void testMergeWithOnlyTheElementKeepsTheSavedLayout() {
        final ColumnOrder.Layout merged = ColumnOrder.merge(List.of("@e", "b", "a", "c"), List.of(300, 11, 12, 13),
                List.of("@e"), List.of(310), ALL, 100);

        assertEquals(List.of("@e", "b", "a", "c"), merged.order());
        assertEquals(List.of(310, 11, 12, 13), merged.widths());
    }

    public void testMergeKeepsAnAbsentColumnAfterItsShownNeighbour() {
        // b and c follow a and d in the saved order; a and d changed places
        final ColumnOrder.Layout merged = ColumnOrder.merge(List.of("@e", "a", "b", "d", "c"),
                List.of(300, 11, 12, 14, 13), List.of("@e", "d", "a"), List.of(300, 54, 51), ALL, 100);

        assertEquals(List.of("@e", "d", "c", "a", "b"), merged.order());
        assertEquals(List.of(300, 54, 13, 51, 12), merged.widths());
    }

    public void testMergePlacesAColumnAbsentBeforeEveryShownOneAtTheStart() {
        final ColumnOrder.Layout merged = ColumnOrder.merge(List.of("x", "@e", "a"), List.of(21, 300, 11),
                List.of("@e"), List.of(300), ALL, 100);

        assertEquals(List.of("x", "@e", "a"), merged.order());
        assertEquals(List.of(21, 300, 11), merged.widths());
    }

    public void testMergeTakesAShownColumnThatWasNotSavedAndKeepsTheAbsentOneByItsNeighbour() {
        final ColumnOrder.Layout merged = ColumnOrder.merge(List.of("@e", "a"), List.of(300, 11),
                List.of("@e", "n"), List.of(300, 66), ALL, 100);

        assertEquals(List.of("@e", "a", "n"), merged.order());
        assertEquals(List.of(300, 11, 66), merged.widths());
    }

    public void testMergeDropsTheSavedIdsThatAreNotColumnsAnymoreAndGivesTheMissingWidthTheDefault() {
        final Set<String> known = Set.of("@e", "a", "b");
        final ColumnOrder.Layout merged = ColumnOrder.merge(List.of("@e", "v(G)", "a", "b"), List.of(300, 5, 11),
                List.of("@e"), List.of(300), known::contains, 100);

        assertEquals(List.of("@e", "a", "b"), merged.order());
        assertEquals(List.of(300, 11, 100), merged.widths());
    }
}
