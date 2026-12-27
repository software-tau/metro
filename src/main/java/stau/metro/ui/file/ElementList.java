package stau.metro.ui.file;

import com.intellij.icons.AllIcons;
import com.intellij.ui.CollectionListModel;
import com.intellij.ui.ListSpeedSearch;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.JBList;
import com.intellij.util.ui.EmptyIcon;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.editor.MeasuredElement;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Severity;
import stau.metro.ui.LiteralText;

import javax.swing.Icon;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/// The elements of the current file, each with the icon of its severity, its name and its worst value: the worst first,
/// or in the order of the code, where the methods go under their class. One is selected always; new values of the same
/// file keep it, and the scroll.
final class ElementList extends JBList<MeasuredElement> {

    /// Under this width the worst value of an element goes under its name instead of beside it.
    private static final int TWO_LINES_WIDTH = 390;

    private final CollectionListModel<MeasuredElement> model = new CollectionListModel<>();
    private boolean worstFirst = true;
    private boolean twoLines = false;
    private @Nullable MeasuredElement onlyTop = null;
    // where the caret was the last time
    private int lastCaret = -1;
    // where the scroll was left when the file was opened
    private Point opened = new Point();

    ElementList() {
        setModel(model);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setCellRenderer(new Renderer());
        getAccessibleContext().setAccessibleName(MetroBundle.message("file.elements"));
        ListSpeedSearch.installOn(this, this::nameOf);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                fitWidth();
                showAgain();
            }
        });
    }

    /// Shows the elements of a file.
    ///
    /// @param elements   in the order of the code
    /// @param worstFirst whether the worst go first
    /// @param sameFile   whether they are those of the file shown until now, whose selection and scroll stay
    /// @param caret      where the caret is in the file, or -1
    void show(@NotNull List<MeasuredElement> elements, boolean worstFirst, boolean sameFile, int caret) {
        final MeasuredElement before = sameFile ? getSelectedValue() : null;
        this.worstFirst = worstFirst;
        onlyTop = onlyTopOf(elements);
        final List<MeasuredElement> rows = new ArrayList<>(elements);
        if (worstFirst) {
            rows.sort(MeasuredElement.WORST_FIRST);
        }
        model.replaceAll(rows);
        // new values with the caret in its place come from the thresholds or the options, not from an edit
        final MeasuredElement atCaret = sameFile && caret == lastCaret ? null : elementAt(caret);
        lastCaret = caret;
        final int kept = indexOf(atCaret == null || isOn(before, caret) ? before : atCaret);
        setSelectedIndex(rows.isEmpty() ? -1 : Math.max(0, kept));
        if (!sameFile) {
            showFromTheTop();
        }
    }

    /// The list in the pane that scrolls it. A file is often shown before the tool window gives the list a size, or with
    /// the one of another side of the IDE: what the list shows of it is chosen again with each size, until the user
    /// scrolls.
    @NotNull JScrollPane inScrollPane() {
        final JScrollPane pane = ScrollPaneFactory.createScrollPane(this, true);
        pane.getViewport().addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent event) {
                showAgain();
            }
        });
        return pane;
    }

    private void showAgain() {
        if (getParent() instanceof JViewport viewport && viewport.getViewPosition().equals(opened)) {
            showFromTheTop();
        }
    }

    // The top of the list, or what is under it if the selected row does not fit
    private void showFromTheTop() {
        if (getParent() instanceof JViewport viewport) {
            viewport.setViewPosition(new Point());
            showSelection();
            opened = viewport.getViewPosition();
        }
    }

    /// Selects the element that the caret is in, if it is in one.
    void followCaret(int caret) {
        lastCaret = caret;
        final MeasuredElement element = elementAt(caret);
        if (element != null && !element.isSameAs(getSelectedValue()) && !isOn(getSelectedValue(), caret)) {
            setSelectedIndex(indexOf(element));
            showSelection();
        }
    }

    /// The name of the element among those of the file.
    @NotNull @Nls String nameOf(@NotNull MeasuredElement element) {
        return FileTexts.nameInFile(element, onlyTop);
    }

    /// Where the caret was the last time that it was told.
    int getLastCaret() {
        return lastCaret;
    }

    // In the order of the code the list goes along with the caret. With the worst first the top of the list is what
    // matters, and a caret in a method within its thresholds would take it out of view: it is not scrolled for that one.
    // Without a height nothing fits in the pane: to show the row it would scroll all those above out of view
    private void showSelection() {
        final MeasuredElement selected = getSelectedValue();
        if (selected != null && (!worstFirst || selected.severity().isProblem()) && getParent().getHeight() > 0) {
            ensureIndexIsVisible(getSelectedIndex());
        }
    }

    // The innermost one: the shortest of those that the caret is in; a class before its initialization
    private @Nullable MeasuredElement elementAt(int caret) {
        return caret < 0 ? null : model.getItems().stream().filter(element -> !element.initialization())
                .filter(element -> element.contains(caret))
                .min(Comparator.comparingInt(element -> element.range().getLength())).orElse(null);
    }

    // Whether the caret is on the name of the element, where a click on its row takes it: a class and its initialization
    // have the same name, and the one clicked stays selected
    private static boolean isOn(@Nullable MeasuredElement element, int caret) {
        return element != null && element.offset() == caret;
    }

    private int indexOf(@Nullable MeasuredElement element) {
        for (int i = 0; element != null && i < model.getSize(); i++) {
            if (model.getElementAt(i).isSameAs(element)) {
                return i;
            }
        }
        return -1;
    }

    // The class of a Kotlin file has nothing in it that its name would tell from the rest
    private static @Nullable MeasuredElement onlyTopOf(List<MeasuredElement> elements) {
        final List<MeasuredElement> top =
                elements.stream().filter(element -> element.owner() == null && !element.ofFile()).toList();
        return top.size() == 1 ? top.getFirst() : null;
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
                : LiteralText.html(FileTexts.tooltip(model.getElementAt(index)));
    }

    /// The icon of a severity, the size of one for the others: the icons tell a warning from an error by their shape.
    static @NotNull Icon iconOf(@NotNull Severity severity) {
        return switch (severity) {
            case ERROR -> AllIcons.General.Error;
            case WARNING -> AllIcons.General.Warning;
            case OK, NONE -> EmptyIcon.ICON_16;
        };
    }

    private final class Renderer implements ListCellRenderer<MeasuredElement> {

        private final ElementRow row = new ElementRow(twoLines);

        @Override
        public Component getListCellRendererComponent(JList<? extends MeasuredElement> list, MeasuredElement element,
                                                      int index, boolean selected, boolean focused) {
            row.show(list, selected, iconOf(element.severity()), ElementRow.inWords(element.severity()), element,
                    worstFirst ? nameOf(element) : element.name(), FileTexts.worst(element),
                    worstFirst ? 0 : 16 * element.depth());
            return row;
        }
    }
}
