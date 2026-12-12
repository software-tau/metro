package stau.metro.settings;

import com.intellij.util.xmlb.annotations.Attribute;
import com.intellij.util.xmlb.annotations.Property;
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

    // The UI scale the widths were taken at; null (not saved, so that a file of an earlier version does not change) for
    // widths saved before it was recorded, which are pixels at the scale of the moment they are read
    @Attribute("width_scale")
    @Nullable
    private Float columnWidthScale = null;

    // Without a tag around the items, so that a table that hides nothing is saved as before
    @Property(surroundWithTag = false)
    @XCollection(elementName = "hidden_column", valueAttributeName = "", style = XCollection.Style.v2)
    private List<String> hiddenColumns = new ArrayList<>();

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

    /// The UI scale the widths of the columns are pixels at, or 0 when it was not recorded (widths saved by 0.1.4 and
    /// earlier, which are taken as pixels at the scale of the moment they are read).
    public float getColumnWidthScale() {
        synchronized (StauMetroConfig.LOCK) {
            return columnWidthScale == null ? 0f : columnWidthScale;
        }
    }

    /// The ids of the metric columns the table does not show. They are part of the layout of the table, not of the
    /// profile: the metrics are still calculated, thresholded and exported.
    public List<String> getHiddenColumns() {
        synchronized (StauMetroConfig.LOCK) {
            return Collections.unmodifiableList(hiddenColumns);
        }
    }

    public void setHiddenColumns(List<String> hiddenColumns) {
        synchronized (StauMetroConfig.LOCK) {
            this.hiddenColumns = new ArrayList<>(hiddenColumns);
        }
    }

    /// Goes back to the default layout at once: the rows in the default order, the columns in the default order and
    /// width, and none of them hidden.
    public void reset() {
        synchronized (StauMetroConfig.LOCK) {
            sortColumn = 0;
            ascending = true;
            sortColumnId = null;
            columnOrder = new ArrayList<>();
            columnWidths = new ArrayList<>();
            columnWidthScale = null;
            hiddenColumns = new ArrayList<>();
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

    /// Sets the order and the widths of the columns at once, so that a save never sees only one of them; the widths are
    /// pixels at the scale of the moment they are read, as those saved by 0.1.4.
    public void setColumns(List<String> columnOrder, List<Integer> columnWidths) {
        synchronized (StauMetroConfig.LOCK) {
            this.columnOrder = new ArrayList<>(columnOrder);
            this.columnWidths = new ArrayList<>(columnWidths);
            // widths without a scale, as those of 0.1.4: pixels at the scale of the moment they are read
            this.columnWidthScale = null;
        }
    }

    /// Sets the order of the columns and their widths, which are pixels at the UI scale `widthScale`, at once.
    public void setColumns(List<String> columnOrder, List<Integer> columnWidths, float widthScale) {
        synchronized (StauMetroConfig.LOCK) {
            this.columnOrder = new ArrayList<>(columnOrder);
            this.columnWidths = new ArrayList<>(columnWidths);
            this.columnWidthScale = widthScale;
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
            copy.columnWidthScale = columnWidthScale;
            copy.hiddenColumns = new ArrayList<>(hiddenColumns);
            return copy;
        }
    }
}
