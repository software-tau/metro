package stau.metro.ui.file;

import com.intellij.icons.AllIcons;
import com.intellij.ui.CollectionListModel;
import com.intellij.ui.ListSpeedSearch;
import com.intellij.ui.components.JBList;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.changes.ElementChange.Kind;
import stau.metro.changes.ElementChange;
import stau.metro.changes.ValueChange;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Severity;
import stau.metro.ui.LiteralText;

import javax.swing.Icon;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.util.List;

/// The elements that got worse, the new ones beyond a threshold and those that got better, in the order of the report
/// ([stau.metro.changes.ChangesReport]), as the list of the current file shows its elements ([ElementRow]). One is
/// selected always.
final class ChangeList extends JBList<ElementChange> {

    /// Under this width what happened to an element goes under its name instead of beside it.
    private static final int TWO_LINES_WIDTH = 460;

    private final CollectionListModel<ElementChange> model = new CollectionListModel<>();
    private boolean twoLines = false;

    ChangeList() {
        setModel(model);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setCellRenderer(new Renderer());
        getAccessibleContext().setAccessibleName(MetroBundle.message("changes.elements"));
        ListSpeedSearch.installOn(this, ChangeList::nameOf);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                fitWidth();
            }
        });
    }

    /// Shows the elements; the one selected stays if it is among them.
    void show(@NotNull List<ElementChange> changes) {
        final ElementChange before = getSelectedValue();
        model.replaceAll(changes);
        int kept = 0;
        for (int i = 0; before != null && i < changes.size(); i++) {
            if (changes.get(i).file().equals(before.file()) && changes.get(i).element().isSameAs(before.element())) {
                kept = i;
            }
        }
        setSelectedIndex(changes.isEmpty() ? -1 : kept);
    }

    /// The name of the element with those of the classes that it is in, as the files are several.
    static @NotNull @Nls String nameOf(@NotNull ElementChange change) {
        return FileTexts.nameInFile(change.element(), null);
    }

    // The list keeps the heights of its rows until it is told that they change
    private void fitWidth() {
        final boolean narrow = getWidth() < JBUI.scale(TWO_LINES_WIDTH);
        if (narrow != twoLines) {
            twoLines = narrow;
            setCellRenderer(new Renderer());
        }
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        final int index = locationToIndex(event.getPoint());
        final Rectangle bounds = index < 0 ? null : getCellBounds(index, index);
        return bounds == null || !bounds.contains(event.getPoint()) ? null
                : LiteralText.html(ChangesTexts.lines(model.getElementAt(index)));
    }

    /// The worst severity of the values that got worse; [Severity#OK] for an element that got better.
    static @NotNull Severity severity(@NotNull ElementChange change) {
        return change.values().stream().filter(ValueChange::worse).map(value -> value.after().assessment().severity())
                .max(Severity::compareTo).orElse(Severity.OK);
    }

    private static Icon iconOf(ElementChange change) {
        return change.kind() == Kind.BETTER ? AllIcons.General.InspectionsOK : ElementList.iconOf(severity(change));
    }

    private static @Nls String inWords(ElementChange change) {
        return change.kind() == Kind.BETTER ? MetroBundle.message("changes.element.better")
                : ElementRow.inWords(severity(change));
    }

    private final class Renderer implements ListCellRenderer<ElementChange> {

        private final ElementRow row = new ElementRow(twoLines);

        @Override
        public Component getListCellRendererComponent(JList<? extends ElementChange> list, ElementChange change,
                                                      int index, boolean selected, boolean focused) {
            row.show(list, selected, iconOf(change), inWords(change), change.element(), nameOf(change),
                    ChangesTexts.change(change), 0);
            row.fit(list.getWidth(), ChangesTexts.first(change));
            return row;
        }
    }
}
