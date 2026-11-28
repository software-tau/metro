package stau.metro.ui.results;

import junit.framework.TestCase;

import java.util.List;

public class ColumnOrderTest extends TestCase {

    public void testCompleteKeepsTheSavedOrderAndAppendsTheOtherColumns() {
        assertEquals(List.of("NBD", "@e", "LOC", "v(G)"),
                ColumnOrder.complete(List.of("NBD", "@e", "gone"), List.of("@e", "LOC", "NBD", "v(G)")));
    }

    public void testCompletePutsTheElementColumnFirstWhenTheSavedOrderLacksIt() {
        assertEquals(List.of("@e", "v(G)", "LOC"),
                ColumnOrder.complete(List.of("v(G)", "LOC"), List.of("@e", "LOC", "v(G)")));
    }
}
