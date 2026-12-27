package stau.metro.breakdown;

import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.ui.CollectionListModel;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.panels.NonOpaquePanel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.accessibility.AccessibleContextUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.classes.ClassMetrics;

import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GridBagLayout;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/// The content of [BreakdownPopup]: the element, the parts of its value and what can be done with them. Each part is a
/// line with its amount, its code and why it counts; Enter, F4 or a click goes to it. Those of a method are in the order
/// of its code, and those of a class, whose question is which methods it is, the largest first; a box changes it.
final class BreakdownPanel extends JPanel {

    private static final int MAX_ROWS = 14;
    private static final int MIN_WIDTH = 360;
    private static final int MAX_WIDTH = 760;
    private static final int SIDE = 12;

    private final Project project;
    private final MetricBreakdown breakdown;
    private final Runnable close;
    private final CollectionListModel<MetricBreakdown.Part> model;
    private final PartList list;
    private final JBCheckBox largestFirst = new JBCheckBox(MetroBundle.message("breakdown.largest-first"));

    /// @param close closes the popup
    BreakdownPanel(@NotNull Project project, @NotNull MetricBreakdown breakdown, @NotNull BreakdownRequest request,
                   @NotNull Runnable close) {
        super(new BorderLayout());
        this.project = project;
        this.breakdown = breakdown;
        this.close = close;
        largestFirst.setSelected(breakdown.metric().getLevel() == MetricLevel.CLASS);
        model = new CollectionListModel<>(inOrder());
        list = new PartList(model);
        list.getAccessibleContext().setAccessibleName(MetroBundle.message("breakdown.list",
                request.metric().getDisplayName(), valueOf(breakdown)));
        setBackground(JBUI.CurrentTheme.Popup.BACKGROUND);
        add(header(request.shown()), BorderLayout.NORTH);
        final JScrollPane scroll = ScrollPaneFactory.createScrollPane(list, true);
        scroll.setBackground(getBackground());
        scroll.getViewport().setBackground(getBackground());
        add(scroll, BorderLayout.CENTER);
        add(footer(request), BorderLayout.SOUTH);
    }

    /// The value as the results show it.
    static @NotNull String valueOf(@NotNull MetricBreakdown breakdown) {
        return MetricValueFormat.format(breakdown.metric(), (double) breakdown.value());
    }

    @NotNull JBList<MetricBreakdown.Part> parts() {
        return list;
    }

    @NotNull JBCheckBox largestFirst() {
        return largestFirst;
    }

    // The element, and the value of the results if the code has another one now
    private JComponent header(@Nullable Double shown) {
        final JPanel header = new NonOpaquePanel(new BorderLayout(0, JBUI.scale(2)));
        header.setBorder(JBUI.Borders.empty(6, SIDE, 4, SIDE));
        final JBLabel name = literal(new JBLabel(breakdown.name(), UIUtil.ComponentStyle.SMALL));
        name.setForeground(UIUtil.getContextHelpForeground());
        name.setMinimumSize(new Dimension(0, name.getPreferredSize().height));
        header.add(name, BorderLayout.NORTH);
        if (breakdown.metric().equals(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY)) {
            final JBLabel note =
                    literal(new JBLabel(MetroBundle.message("breakdown.class.note"), UIUtil.ComponentStyle.SMALL));
            note.setForeground(UIUtil.getContextHelpForeground());
            note.setMinimumSize(new Dimension(0, note.getPreferredSize().height));
            header.add(note, BorderLayout.CENTER);
        }
        if (shown != null && shown != breakdown.value()) {
            header.add(new JBLabel(MetroBundle.message("breakdown.changed",
                    MetricValueFormat.format(breakdown.metric(), shown))), BorderLayout.SOUTH);
        }
        return header;
    }

    private JComponent footer(BreakdownRequest request) {
        final JPanel links = new NonOpaquePanel(new FlowLayout(FlowLayout.TRAILING, JBUI.scale(14), 0));
        if (!breakdown.parts().isEmpty()) {
            final BreakdownMarks marks = BreakdownMarks.getInstance(project);
            links.add(new ActionLink(MetroBundle.message(marks.areShown(breakdown)
                    ? "breakdown.hide-in-code" : "breakdown.show-in-code"), event -> {
                close.run();
                marks.toggle(breakdown);
            }));
        }
        links.add(new ActionLink(MetroBundle.message("ui.explanation.open-action"), event -> {
            close.run();
            request.about().accept(breakdown);
        }));
        final JPanel footer = new JPanel(new BorderLayout(JBUI.scale(24), 0));
        footer.setBackground(JBUI.CurrentTheme.Advertiser.background());
        footer.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBUI.CurrentTheme.Popup.separatorColor()),
                JBUI.Borders.empty(6, SIDE - 3, 6, 0)));
        if (breakdown.parts().stream().mapToInt(MetricBreakdown.Part::amount).distinct().count() > 1) {
            largestFirst.setOpaque(false);
            largestFirst.addActionListener(event -> sort());
            footer.add(largestFirst, BorderLayout.WEST);
        }
        // in the middle of the height of the check box, which is taller, and not at its top
        final JPanel centered = new NonOpaquePanel(new GridBagLayout());
        centered.add(links);
        footer.add(centered, BorderLayout.EAST);
        return footer;
    }

    // The largest is what there is to see in its order; in that of the code, where the part that was selected is
    private void sort() {
        final MetricBreakdown.Part selected = list.getSelectedValue();
        model.replaceAll(inOrder());
        if (largestFirst.isSelected()) {
            list.setSelectedIndex(0);
            list.ensureIndexIsVisible(0);
        } else {
            list.setSelectedValue(selected, true);
        }
    }

    private List<MetricBreakdown.Part> inOrder() {
        return largestFirst.isSelected() ? breakdown.largestFirst() : breakdown.parts();
    }

    private void goTo(MetricBreakdown.Part part) {
        final OpenFileDescriptor place = ReadAction.computeBlocking(() -> {
            final PsiElement element = part.place().getElement();
            final VirtualFile file = part.place().getVirtualFile();
            return element == null || file == null ? null
                    : new OpenFileDescriptor(project, file, element.getTextOffset());
        });
        if (place == null) {
            BreakdownPopup.say(MetroBundle.message("breakdown.part.gone"),
                    JBPopupFactory.getInstance().guessBestPopupLocation(list));
            return;
        }
        close.run();
        place.navigate(true);
    }

    // The text as it is, also if it looks like HTML
    private static JBLabel literal(JBLabel label) {
        label.putClientProperty("html.disable", Boolean.TRUE);
        return label;
    }

    private final class PartList extends JBList<MetricBreakdown.Part> {

        PartList(CollectionListModel<MetricBreakdown.Part> parts) {
            super(parts);
            setBackground(JBUI.CurrentTheme.Popup.BACKGROUND);
            setBorder(JBUI.Borders.emptyBottom(4));
            setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            setCellRenderer(new PartRenderer(parts.getItems()));
            setVisibleRowCount(Math.clamp(parts.getSize(), 2, MAX_ROWS));
            getEmptyText().setText(MetroBundle.message("breakdown.empty"));
            if (!parts.isEmpty()) {
                setSelectedIndex(0);
            }
            registerKeyboardAction(event -> goToSelected(), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), WHEN_FOCUSED);
            DumbAwareAction.create(event -> goToSelected())
                    .registerCustomShortcutSet(CommonShortcuts.getEditSource(), this);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    final int row = locationToIndex(e.getPoint());
                    if (e.getButton() == MouseEvent.BUTTON1 && row >= 0 && getCellBounds(row, row).contains(e.getPoint())) {
                        goTo(getModel().getElementAt(row));
                    }
                }
            });
        }

        private void goToSelected() {
            if (getSelectedValue() != null) {
                goTo(getSelectedValue());
            }
        }

        // The lines are as wide as the popup, and the code that does not fit ends in dots
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            final Dimension size = super.getPreferredScrollableViewportSize();
            return new Dimension(Math.clamp(size.width, JBUI.scale(MIN_WIDTH), JBUI.scale(MAX_WIDTH)), size.height);
        }
    }

    /// `+3  if (a > b && c)    if, 2 for nesting · line 120`: the amounts aligned to the right, the code in the font of
    /// the editor and the rest muted.
    private static final class PartRenderer extends JPanel implements ListCellRenderer<MetricBreakdown.Part> {

        private final JBLabel amount = new JBLabel("", SwingConstants.RIGHT);
        private final JBLabel code = literal(new JBLabel());
        private final JBLabel reason = literal(new JBLabel());

        PartRenderer(List<MetricBreakdown.Part> parts) {
            super(new BorderLayout(JBUI.scale(12), 0));
            setBorder(JBUI.Borders.empty(3, SIDE));
            final Font font = amount.getFont();
            amount.setFont(font.deriveFont(Font.BOLD));
            code.setFont(EditorFontType.getGlobalPlainFont().deriveFont(font.getSize2D()));
            // the digits are not all as wide as the others, so the largest amount may not be the widest
            final FontMetrics metrics = amount.getFontMetrics(amount.getFont());
            final int widest = parts.stream().mapToInt(part -> metrics.stringWidth(amountOf(part.amount())))
                    .max().orElse(0);
            amount.setPreferredSize(new Dimension(widest, amount.getPreferredSize().height));
            add(amount, BorderLayout.WEST);
            add(code, BorderLayout.CENTER);
            add(reason, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends MetricBreakdown.Part> list,
                                                      MetricBreakdown.Part part, int index, boolean selected,
                                                      boolean focused) {
            amount.setText(amountOf(part.amount()));
            code.setText(part.code());
            // as text: the line 1220 is not the 1,220
            reason.setText(MetroBundle.message("breakdown.part", part.reason(), String.valueOf(part.line())));
            final Color foreground = UIUtil.getListForeground(selected, list.hasFocus());
            setBackground(selected ? UIUtil.getListSelectionBackground(list.hasFocus()) : list.getBackground());
            amount.setForeground(foreground);
            code.setForeground(foreground);
            reason.setForeground(selected ? foreground : UIUtil.getContextHelpForeground());
            AccessibleContextUtil.setName(this, String.join(", ", amount.getText(), code.getText(), reason.getText()));
            return this;
        }
    }

    /// `+3`
    static @NotNull String amountOf(int amount) {
        return "+" + amount;
    }
}
