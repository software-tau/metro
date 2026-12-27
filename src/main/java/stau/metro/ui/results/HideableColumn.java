package stau.metro.ui.results;

import javax.swing.table.TableColumn;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;

/// A column that a table can leave without width while it has no room for it. It stays in its place among the others,
/// and Copy still takes it; shown again, it has the width it had, which may be the one that the user gave it.
final class HideableColumn extends TableColumn {

    private boolean hidden = false;

    HideableColumn(int modelIndex) {
        super(modelIndex);
    }

    /// @return whether it has no width now
    boolean isHidden() {
        return hidden;
    }

    /// @return the width that it prefers, or would prefer if it were shown
    int widthWhenShown() {
        return super.getPreferredWidth();
    }

    void setHidden(boolean hidden) {
        if (this.hidden == hidden) {
            return;
        }
        final int before = getWidth();
        this.hidden = hidden;
        // the column model keeps the sum of the widths until it is told that one is another
        final PropertyChangeEvent change = new PropertyChangeEvent(this, "width", before, getWidth());
        for (PropertyChangeListener listener : getPropertyChangeListeners()) {
            listener.propertyChange(change);
        }
    }

    @Override
    public int getWidth() {
        return hidden ? 0 : super.getWidth();
    }

    @Override
    public int getMinWidth() {
        return hidden ? 0 : super.getMinWidth();
    }

    @Override
    public int getMaxWidth() {
        return hidden ? 0 : super.getMaxWidth();
    }

    @Override
    public int getPreferredWidth() {
        return hidden ? 0 : super.getPreferredWidth();
    }
}
