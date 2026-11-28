package stau.metro.settings;

import com.intellij.util.xmlb.annotations.Attribute;
import com.intellij.util.xmlb.annotations.Tag;
import com.intellij.util.xmlb.annotations.XCollection;
import org.jetbrains.annotations.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Tag("table_layout")
public final class MetricTableSpecification {

    @Attribute("sort_column")
    private int sortColumn = 0;

    @Attribute("ascending")
    private boolean ascending = true;

    @Attribute("sort_column_id")
    @Nullable
    private String sortColumnId = null;

    @XCollection(propertyElementName = "column_order", elementName = "c", valueAttributeName = "", style = XCollection.Style.v2)
    private List<String> columnOrder = new ArrayList<>();

    @XCollection(propertyElementName = "column_widths", elementName = "w", valueAttributeName = "", style = XCollection.Style.v2)
    private List<Integer> columnWidths = new ArrayList<>();

    public int getSortColumn() {
        synchronized (StauMetroConfig.LOCK) {
            return sortColumn;
        }
    }

    public void setSortColumn(int sortColumn) {
        synchronized (StauMetroConfig.LOCK) {
            this.sortColumn = sortColumn;
        }
    }

    public boolean isAscending() {
        synchronized (StauMetroConfig.LOCK) {
            return ascending;
        }
    }

    public void setAscending(boolean ascending) {
        synchronized (StauMetroConfig.LOCK) {
            this.ascending = ascending;
        }
    }

    @Nullable
    public String getSortColumnId() {
        synchronized (StauMetroConfig.LOCK) {
            return sortColumnId;
        }
    }

    public void setSortColumnId(@Nullable String sortColumnId) {
        synchronized (StauMetroConfig.LOCK) {
            this.sortColumnId = sortColumnId;
        }
    }

    public List<String> getColumnOrder() {
        synchronized (StauMetroConfig.LOCK) {
            return Collections.unmodifiableList(columnOrder);
        }
    }

    public void setColumnOrder(List<String> columnOrder) {
        synchronized (StauMetroConfig.LOCK) {
            this.columnOrder = new ArrayList<>(columnOrder);
        }
    }

    public List<Integer> getColumnWidths() {
        synchronized (StauMetroConfig.LOCK) {
            return Collections.unmodifiableList(columnWidths);
        }
    }

    public void setColumnWidths(List<Integer> columnWidths) {
        synchronized (StauMetroConfig.LOCK) {
            this.columnWidths = new ArrayList<>(columnWidths);
        }
    }

    /// Sets the sort column, its id and the direction at once, so that a save never sees only some of them.
    public void setSort(int sortColumn, @Nullable String sortColumnId, boolean ascending) {
        synchronized (StauMetroConfig.LOCK) {
            this.sortColumn = sortColumn;
            this.sortColumnId = sortColumnId;
            this.ascending = ascending;
        }
    }

    /// Sets the order and the widths of the columns at once, so that a save never sees only one of them.
    public void setColumns(List<String> columnOrder, List<Integer> columnWidths) {
        synchronized (StauMetroConfig.LOCK) {
            this.columnOrder = new ArrayList<>(columnOrder);
            this.columnWidths = new ArrayList<>(columnWidths);
        }
    }

    /// A copy that shares nothing with this layout, made under [StauMetroConfig#LOCK].
    MetricTableSpecification copy() {
        synchronized (StauMetroConfig.LOCK) {
            final MetricTableSpecification copy = new MetricTableSpecification();
            copy.sortColumn = sortColumn;
            copy.ascending = ascending;
            copy.sortColumnId = sortColumnId;
            copy.columnOrder = new ArrayList<>(columnOrder);
            copy.columnWidths = new ArrayList<>(columnWidths);
            return copy;
        }
    }
}
