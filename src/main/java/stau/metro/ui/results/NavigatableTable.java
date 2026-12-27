package stau.metro.ui.results;

import com.intellij.ide.TreeExpander;
import com.intellij.ide.ui.UISettings;
import com.intellij.ide.util.PsiNavigationSupport;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.PlatformDataKeys;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.Balloon;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiElement;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.table.JBTable;
import com.intellij.util.OpenSourceUtil;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsResult;
import stau.metro.ui.ContextMenuKey;
import stau.metro.ui.EmptyTexts;

import javax.swing.KeyStroke;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/**
 * A table whose selected rows are what Edit Source (F4, Enter) and View Source open. Enter opens like Edit Source, also
 * the elements without a file, such as packages, which the platform handler for Enter would leave out. Subclasses say
 * how a row finds its element.
 */
abstract class NavigatableTable extends JBTable implements UiDataProvider {

    private static final int BALLOON_FADEOUT_MS = 3000;
    private static final int MIN_ROW_HEIGHT = 22;
    private static final int ROW_PADDING = 4;

    // Whether the selection is the one the table restored itself, after sorting or new rows, and not the user's
    private boolean selectionRestored = false;
    private boolean restoringSelection = false;
    private final TableCopy.Provider copyProvider = new TableCopy.Provider(this);

    NavigatableTable() {
        EmptyTexts.install(this);
        ContextMenuKey.install(this);
        getSelectionModel().addListSelectionListener(event -> selectionRestored = restoringSelection);
        // A click on a row that is already selected changes nothing, but it is the user's
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                selectionRestored = false;
            }
        });
        // Enter opens the selection; without a target it does what the table did, move to the next row
        final KeyStroke enter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
        final ActionListener tableAction = getActionForKeyStroke(enter);
        registerKeyboardAction(event -> openSelection(event, tableAction), enter, WHEN_FOCUSED);
    }

    /**
     * The same in every table of the results, for the font of now: that of the icons and of a line of text, with some
     * air. A JBTable takes it from its cells, which have different renderers in each one.
     */
    @Override
    public final int getRowHeight() {
        final int line = getFont() == null ? 0 : getFontMetrics(getFont()).getHeight();   // no font in the constructor
        return Math.max(JBUI.scale(MIN_ROW_HEIGHT), line + JBUI.scale(ROW_PADDING));
    }

    private void openSelection(@NotNull ActionEvent event, @Nullable ActionListener tableAction) {
        final List<Supplier<@Nullable Navigatable>> locators = selectedLocators();
        final Navigatable[] targets = locators.isEmpty()
                ? null : ReadAction.computeBlocking(() -> targetsOf(locators));
        if (targets != null) {
            OpenSourceUtil.navigate(true, targets);
            return;
        }
        final int lead = getSelectionModel().getLeadSelectionIndex();
        if (!sayWhyNotOpened(lead) && tableAction != null) {
            tableAction.actionPerformed(event);
        }
    }

    /**
     * Called in the EDT, for a row whose element was asked for and has nothing to open.
     * @return what tells the user why, or null when there is nothing to tell, as in a row that never opens anything
     */
    protected @Nullable @Nls String whyNotOpened(int viewRow) {
        return null;
    }

    /**
     * @param measured whether the element is one of the results shown, and not only of those they are compared with
     * @return why an element of the level has no code to open; null for those that never have it, as a module
     */
    static @Nullable @Nls String missingCode(@NotNull MetricLevel level, boolean measured) {
        return switch (level) {
            case METHOD, CLASS, INTERFACE, PACKAGE ->
                    MetroBundle.message(measured ? "ui.code.missing" : "ui.code.only-compared");
            case MODULE, FILE_TYPE, PROJECT -> null;
        };
    }

    private boolean sayWhyNotOpened(int viewRow) {
        final String why = viewRow < 0 || viewRow >= getRowCount() ? null : whyNotOpened(viewRow);
        if (why == null) {
            return false;
        }
        final Rectangle row = getCellRect(viewRow, 0, true)
                .union(getCellRect(viewRow, Math.max(0, getColumnCount() - 1), true)).intersection(getVisibleRect());
        warn(new Point(row.x + Math.min(row.width, JBUI.scale(300)) / 2, row.y), why);
        return true;
    }

    /** A warning over the point of the table, which goes away by itself */
    void warn(@NotNull Point point, @NotNull @Nls String text) {
        if (!isShowing()) {
            return;   // Next Occurrence goes through the rows from the editor too, with the tool window hidden
        }
        JBPopupFactory.getInstance().createHtmlTextBalloonBuilder(text, MessageType.WARNING, null)
                .setFadeoutTime(BALLOON_FADEOUT_MS)
                .createBalloon()
                .show(new RelativePoint(this, point), Balloon.Position.above);
    }

    private List<Supplier<@Nullable Navigatable>> selectedLocators() {
        final List<Supplier<@Nullable Navigatable>> locators = new ArrayList<>();
        for (int row : getSelectedRows()) {
            final Supplier<@Nullable Navigatable> locator = locate(row);
            if (locator != null) {
                locators.add(locator);
            }
        }
        return locators;
    }

    /**
     * Called in the EDT.
     * @return the text of a cell as the table shows it. Copy puts it in the clipboard without the no-break space that
     * Spanish has before a percent sign, which a spreadsheet may not read (see {@link TableCopy})
     */
    protected @NotNull String cellText(int viewRow, int viewColumn) {
        return String.valueOf(getValueAt(viewRow, viewColumn));
    }

    /** Puts the selected rows in the clipboard, with the header row (see {@link TableCopy}) */
    final void copySelection() {
        TableCopy.copy(this);
    }

    /**
     * Called in the EDT, once per column of a copy, so that what all its cells share is worked out once.
     * @return the text of each cell of the column for Copy as Markdown, by view row: what the table shows, for a person
     * to read, with the no-break space of a percentage that Copy leaves out, and a value beyond a threshold marked with
     * text (see {@link TableMarkdown})
     */
    protected @NotNull IntFunction<@NotNull String> markdownColumn(int viewColumn) {
        return viewRow -> cellText(viewRow, viewColumn);
    }

    /** @return whether the column holds numbers, which the table and Copy as Markdown align to the right */
    protected boolean isNumberColumn(int viewColumn) {
        return false;
    }

    /** @return the line that Copy as Markdown puts above the table, in plain text; null for none */
    protected @Nullable String markdownHeading() {
        return null;
    }

    /**
     * Called in the EDT.
     * @return what finds the element of the row from any thread (it may resolve PSI), or null for a row without one
     */
    protected abstract @Nullable Supplier<@Nullable Navigatable> locate(int viewRow);

    // The rows are read here, in the EDT; the elements are resolved only when the data is asked for
    @Override
    public final void uiDataSnapshot(@NotNull DataSink sink) {
        sink.set(PlatformDataKeys.COPY_PROVIDER, copyProvider);
        sink.set(PlatformDataKeys.TREE_EXPANDER, treeExpander());
        final List<Supplier<@Nullable Navigatable>> locators = selectedLocators();
        if (locators.isEmpty()) {
            return;
        }
        // Edit Source and View Source ask for the data in the EDT without a read action: the positions take their own
        sink.lazy(CommonDataKeys.NAVIGATABLE_ARRAY, () -> ReadAction.computeBlocking(() -> targetsOf(locators)));
    }

    /**
     * Called in a read action. One position per file, and no more than the editor keeps as tabs: the platform opens
     * them one after another in the EDT, and thousands of selected methods froze the IDE for over half a minute, only
     * for the editor to close all but its last tabs.
     */
    private static Navigatable @Nullable [] targetsOf(@NotNull List<Supplier<@Nullable Navigatable>> locators) {
        final int limit = Math.max(1, UISettings.getInstance().getEditorTabLimit());
        final Set<VirtualFile> files = new HashSet<>();
        final List<Navigatable> targets = new ArrayList<>();
        for (Supplier<@Nullable Navigatable> locator : locators) {
            if (targets.size() >= limit) {
                break;
            }
            final Navigatable target = positionOf(locator.get());
            if (target instanceof OpenFileDescriptor position && !files.add(position.getFile())) {
                continue;
            }
            if (target != null) {
                targets.add(target);
            }
        }
        return targets.isEmpty() ? null : targets.toArray(new Navigatable[0]);
    }

    /**
     * Called in a read action. Edit Source navigates in the EDT without one, and a PSI element reads its file when it
     * navigates, so it is given as its file position. An element without a file, such as a package, stays as it is.
     */
    private static @Nullable Navigatable positionOf(@Nullable Navigatable target) {
        if (target instanceof PsiElement element) {
            final Navigatable position = PsiNavigationSupport.getInstance().getDescriptor(element);
            return position != null ? position : target;
        }
        return target;
    }

    /**
     * Opens the element of the row, if it still exists. If not, and it was asked for with the focus, says why: autoscroll
     * asks without it, for each row that the selection goes through
     */
    final void open(int viewRow, boolean requestFocus) {
        final Supplier<@Nullable Navigatable> locator = locate(viewRow);
        final Navigatable navigatable = locator == null ? null : ReadAction.computeBlocking(() -> positionOf(locator.get()));
        if (navigatable != null) {
            OpenSourceUtil.navigate(requestFocus, navigatable);
        } else if (requestFocus) {
            sayWhyNotOpened(viewRow);
        }
    }

    /**
     * Runs {@code reselect}, which selects again the rows that sorting or new rows deselected. Autoscroll does not
     * follow that selection: it would open the editor without the user asking.
     */
    final void restoreSelection(@NotNull Runnable reselect) {
        restoringSelection = true;
        try {
            reselect.run();
        } finally {
            restoringSelection = false;
        }
    }

    /** @return true when the selection is the one {@link #restoreSelection} left, not changed by the user since */
    final boolean isSelectionRestored() {
        return selectionRestored;
    }

    /** Opens the element of the lead row when that row is selected: what autoscroll follows */
    final void openLeadRow(boolean requestFocus) {
        final int lead = getSelectionModel().getLeadSelectionIndex();
        if (lead >= 0 && lead < getRowCount() && isRowSelected(lead) && followsSelection(lead)) {
            open(lead, requestFocus);
        }
    }

    /** @return whether autoscroll opens the row when it is selected; those of a table that has only elements, all */
    protected boolean followsSelection(int viewRow) {
        return true;
    }

    /** @return what Expand All and Collapse All of the IDE do in the table; null when it has no rows inside others */
    protected @Nullable TreeExpander treeExpander() {
        return null;
    }

    /** @return a locator of a measured object of the results, safe in a background thread */
    static @NotNull Supplier<@Nullable Navigatable> elementOf(@NotNull MetricsResult results,
                                                            @NotNull String measuredObject) {
        // getElementForMeasuredObject resolves the pointer in a read action, and the results no longer change
        return () -> results.getElementForMeasuredObject(measuredObject) instanceof Navigatable navigatable
                ? navigatable : null;
    }
}
