package stau.metro.ui.results;

import junit.framework.TestCase;

import javax.swing.RowSorter.SortKey;
import javax.swing.SortOrder;
import java.util.List;

/// SUM-06: the sort of the Summary as the settings save it.
public class HotSpotSortKeysTest extends TestCase {

    private static final SortKey PRIORITY = new SortKey(HotSpotTableModel.PRIORITY_COLUMN, SortOrder.DESCENDING);
    private static final SortKey ELEMENT = new SortKey(HotSpotTableModel.ELEMENT_COLUMN, SortOrder.ASCENDING);

    public void testTheKeysAreSavedByTheNameOfTheirColumns() {
        assertEquals("priority:desc,element:asc", HotSpotSortKeys.format(List.of(PRIORITY, ELEMENT)));
        assertEquals(List.of(PRIORITY, ELEMENT), HotSpotSortKeys.parse("priority:desc,element:asc"));
        assertEquals("", HotSpotSortKeys.format(List.of()));
        assertEquals(List.of(), HotSpotSortKeys.parse(""));
    }

    // The names are in the settings of the users: a change here loses their sort
    public void testEachColumnHasItsName() {
        assertEquals("severity", HotSpotTableModel.columnId(HotSpotTableModel.SEVERITY_COLUMN));
        assertEquals("element", HotSpotTableModel.columnId(HotSpotTableModel.ELEMENT_COLUMN));
        assertEquals("category", HotSpotTableModel.columnId(HotSpotTableModel.LEVEL_COLUMN));
        assertEquals("excess", HotSpotTableModel.columnId(HotSpotTableModel.EXCESS_COLUMN));
        assertEquals("count", HotSpotTableModel.columnId(HotSpotTableModel.COUNT_COLUMN));
        assertEquals("explanation", HotSpotTableModel.columnId(HotSpotTableModel.EXPLANATION_COLUMN));
        assertEquals("change", HotSpotTableModel.columnId(HotSpotTableModel.CHANGE_COLUMN));
        assertEquals("commits", HotSpotTableModel.columnId(HotSpotTableModel.COMMITS_COLUMN));
        assertEquals("priority", HotSpotTableModel.columnId(HotSpotTableModel.PRIORITY_COLUMN));
        assertEquals("smells", HotSpotTableModel.columnId(HotSpotTableModel.SMELLS_COLUMN));
    }

    // A file edited by hand, or of a version with other columns
    public void testWhatIsNotAKeyIsLeftOut() {
        assertEquals(List.of(PRIORITY),
                HotSpotSortKeys.parse("later:asc,priority:desc,priority:asc,element,:asc,,element:up"));
        assertEquals(3, HotSpotSortKeys.parse("element:asc,category:asc,excess:desc,count:desc").size());
    }
}
