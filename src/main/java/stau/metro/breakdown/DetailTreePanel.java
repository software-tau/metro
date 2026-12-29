package stau.metro.breakdown;

import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.ColoredTreeCellRenderer;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.TreeSpeedSearch;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.panels.NonOpaquePanel;
import com.intellij.ui.speedSearch.SpeedSearchUtil;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeExpansionListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.*;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;

/// The content of a popup that tells a value with a tree whose rows go to the code: a click, Enter or F4 on a row
/// without others below goes to its place, and on one with others opens or closes it. Above the tree, what the value is
/// of; below it, the help of the metric.
abstract class DetailTreePanel extends JPanel {

    /// The popup that the panel is in.
    interface Window {

        void close();

        /// Gives the popup the size that its content asks for.
        void fit();

        boolean isClosed();
    }

    static final int MAX_ROWS = 14;
    private static final int MIN_WIDTH = 380;
    private static final int MAX_WIDTH = 760;
    private static final int SIDE = 12;

    final Project project;
    final Window window;
    private final DefaultTreeModel model = new DefaultTreeModel(new DefaultMutableTreeNode());
    private final Tree tree = new DetailTree();
    // While the rows are those of another view: the popup takes its size when they are all there
    private boolean changing = false;

    DetailTreePanel(@NotNull Project project, @NotNull Window window) {
        super(new BorderLayout());
        this.project = project;
        this.window = window;
        setBackground(JBUI.CurrentTheme.Popup.BACKGROUND);
        final JScrollPane scroll = ScrollPaneFactory.createScrollPane(tree, true);
        scroll.setBackground(getBackground());
        scroll.getViewport().setBackground(getBackground());
        add(scroll, BorderLayout.CENTER);
        tree.addTreeExpansionListener(new TreeExpansionListener() {
            @Override
            public void treeExpanded(TreeExpansionEvent event) {
                opened((DefaultMutableTreeNode) event.getPath().getLastPathComponent());
                grow();
            }

            @Override
            public void treeCollapsed(TreeExpansionEvent event) {
                // the popup keeps its size, so that what is below the mouse does not move
            }
        });
    }

    /// Opens the popup with a panel, below the point. To be called in the EDT.
    ///
    /// @param title the metric and its value
    static void open(@NotNull Project project, @NotNull @Nls String title, @NotNull RelativePoint where,
                     @NotNull Function<Window, DetailTreePanel> content) {
        final JBPopup[] popup = {null};
        final DetailTreePanel panel = content.apply(new Window() {
            @Override
            public void close() {
                popup[0].cancel();
            }

            @Override
            public void fit() {
                popup[0].pack(true, true);
            }

            @Override
            public boolean isClosed() {
                return popup[0].isDisposed();
            }
        });
        popup[0] = JBPopupFactory.getInstance().createComponentPopupBuilder(panel, panel.tree())
                .setTitle(title)
                .setProject(project)
                .setRequestFocus(true)
                .setMovable(true)
                .setResizable(true)
                .createPopup();
        popup[0].show(where);
    }

    /// Writes a row.
    abstract void append(@NotNull RowText text, @Nullable Object row);

    /// What a click or Enter on a row does.
    ///
    /// @return whether it does something; if not, the row opens or closes
    abstract boolean follow(@Nullable Object row);

    /// Called when a row shows those below it.
    void opened(@NotNull DefaultMutableTreeNode node) {
        // nothing to do unless they are to be read
    }

    @NotNull Tree tree() {
        return tree;
    }

    @NotNull DefaultTreeModel model() {
        return model;
    }

    // Makes room for the rows that were just opened
    void grow() {
        final int rows = Math.min(tree.getRowCount(), MAX_ROWS);
        if (!changing && rows > tree.getVisibleRowCount()) {
            tree.setVisibleRowCount(rows);
            window.fit();
        }
    }

    /// Puts the rows in the tree, with those given open, and selects the first one.
    ///
    /// @param root   the node whose children are the rows
    /// @param opened of its children
    /// @param name   what the tree is, for a screen reader
    void show(@NotNull DefaultMutableTreeNode root, @NotNull List<? extends TreeNode> opened, @NotNull @Nls String name) {
        changing = true;
        model.setRoot(root);
        opened.forEach(node -> tree.expandPath(new TreePath(model.getPathToRoot(node))));
        tree.setSelectionRow(0);
        tree.setVisibleRowCount(Math.clamp(tree.getRowCount(), 3, MAX_ROWS));
        changing = false;
        tree.getAccessibleContext().setAccessibleName(name);
    }

    /// The part above the tree, with the texts one below the other.
    static @NotNull JComponent header(@NotNull List<? extends JComponent> texts) {
        final JPanel header = new NonOpaquePanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.setBorder(JBUI.Borders.empty(6, SIDE, 4, SIDE));
        texts.forEach(header::add);
        return header;
    }

    /// A small gray text, which is cut if it does not fit.
    static @NotNull JBLabel note(@NotNull @Nls String text) {
        final JBLabel note = literal(new JBLabel(text, UIUtil.ComponentStyle.SMALL));
        note.setForeground(UIUtil.getContextHelpForeground());
        note.setMinimumSize(new Dimension(0, note.getPreferredSize().height));
        return note;
    }

    /// The text as it is, also if it looks like HTML.
    static @NotNull JBLabel literal(@NotNull JBLabel label) {
        label.putClientProperty("html.disable", Boolean.TRUE);
        return label;
    }

    /// The part below the tree.
    ///
    /// @param left  what goes on the left; `null` for nothing
    /// @param about opens the help of the metric
    @NotNull JComponent footer(@Nullable JComponent left, @NotNull Runnable about) {
        final JPanel footer = new JPanel(new BorderLayout(JBUI.scale(24), 0));
        footer.setBackground(JBUI.CurrentTheme.Advertiser.background());
        footer.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBUI.CurrentTheme.Popup.separatorColor()),
                JBUI.Borders.empty(6, SIDE)));
        if (left != null) {
            footer.add(left, BorderLayout.WEST);
        }
        footer.add(new ActionLink(MetroBundle.message("ui.explanation.open-action"), (ActionListener) event -> {
            window.close();
            about.run();
        }), BorderLayout.EAST);
        return footer;
    }

    /// Reads something of the code in the background, inside a read action, and gives it in the EDT.
    ///
    /// @param key what is read: asking for the same again before it is there reads it once
    <T> void read(@NotNull Object key, @NotNull Callable<T> code, @NotNull Consumer<T> then) {
        ReadAction.nonBlocking(code)
                .inSmartMode(project)
                .withDocumentsCommitted(project)
                .expireWhen(window::isClosed)
                .coalesceBy(this, key)
                .finishOnUiThread(ModalityState.stateForComponent(this), then)
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    /// Goes to the line and closes the popup.
    ///
    /// @param gone what to say if its file is not there any more
    void goTo(@NotNull CodeLine line, @NotNull @Nls String gone) {
        if (!line.file().isValid()) {
            say(gone);
            return;
        }
        window.close();
        new OpenFileDescriptor(project, line.file(), line.offset()).navigate(true);
    }

    void say(@NotNull @Nls String text) {
        BreakdownPopup.say(text, JBPopupFactory.getInstance().guessBestPopupLocation(tree));
    }

    private void open(@Nullable TreePath path) {
        if (path == null || follow(((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject())) {
            return;
        }
        if (tree.isExpanded(path)) {
            tree.collapsePath(path);
        } else {
            tree.expandPath(path);
        }
    }

    /// The text of a row, as it is read and searched: `Order → Cart 2 lines`, `12 private Cart cart;`.
    @NotNull String textOf(@Nullable Object row) {
        final RowText text = new RowText();
        append(text, row);
        return text.getCharSequence(false).toString();
    }

    private final class DetailTree extends Tree {

        DetailTree() {
            super(model);
            setBackground(JBUI.CurrentTheme.Popup.BACKGROUND);
            setBorder(JBUI.Borders.empty(0, SIDE - 6, 4, SIDE));
            setRootVisible(false);
            setShowsRootHandles(true);
            // a click on a row with others opens or closes it, as one on a line of code goes there
            setToggleClickCount(1);
            getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
            setCellRenderer(new RowText());
            TreeSpeedSearch.installOn(this, true,
                    path -> textOf(((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject()));
            registerKeyboardAction(event -> open(getSelectionPath()), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0),
                    WHEN_FOCUSED);
            DumbAwareAction.create(event -> open(getSelectionPath()))
                    .registerCustomShortcutSet(CommonShortcuts.getEditSource(), this);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    final TreePath path = getClosestPathForLocation(e.getX(), e.getY());
                    final Rectangle row = path == null ? null : getPathBounds(path);
                    // the tree itself opens and closes the rows with others below. The second click of a double click
                    // would be on what the first one brought to that place
                    if (e.getButton() == MouseEvent.BUTTON1 && e.getClickCount() == 1 && row != null && row.y <= e.getY()
                            && e.getY() < row.y + row.height && getModel().isLeaf(path.getLastPathComponent())) {
                        open(path);
                    }
                }
            });
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            final Dimension size = super.getPreferredScrollableViewportSize();
            return new Dimension(Math.clamp(getPreferredSize().width, JBUI.scale(MIN_WIDTH), JBUI.scale(MAX_WIDTH)),
                    size.height);
        }
    }

    /// The text of a row, with what is less important in gray.
    final class RowText extends ColoredTreeCellRenderer {

        @Override
        public void customizeCellRenderer(@NotNull JTree of, Object value, boolean selected, boolean expanded,
                                          boolean leaf, int row, boolean hasFocus) {
            DetailTreePanel.this.append(this, ((DefaultMutableTreeNode) value).getUserObject());
            SpeedSearchUtil.applySpeedSearchHighlighting(of, this, true, selected);
        }

        void muted(@NotNull @Nls String text) {
            append(text, SimpleTextAttributes.GRAYED_ATTRIBUTES);
        }

        /// The number of a line. As text: the line 1220 is not the 1,220.
        void number(@NotNull CodeLine line) {
            muted(line.number() + "  ");
        }
    }
}
