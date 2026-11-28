package stau.metro.ui.results;

import org.jetbrains.annotations.Nullable;

import javax.swing.*;

/// What [MetricCellRenderer] asks the model of the table it paints: a results table or its footer.
interface MetricRows {

    default boolean isTotalRow(int row) {
        return false;
    }

    default boolean isAverageRow(int row) {
        return false;
    }

    default boolean isSummaryRow(int row) {
        return isTotalRow(row) || isAverageRow(row);
    }

    @Nullable Icon getElementIcon(int row);

    /** @return the text shown for the element of a row, whose value is {@code value} */
    String getElementText(int row, String value);
}
