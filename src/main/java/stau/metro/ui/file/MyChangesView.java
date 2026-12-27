package stau.metro.ui.file;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.ChangesReport;
import stau.metro.changes.ElementChange;
import stau.metro.changes.ValueChange;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.LiveValue;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.LiteralText;
import stau.metro.ui.WrappingLabel;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import java.awt.BorderLayout;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.List;

/// The elements that the changes made worse or better, on the left, and the values of the selected one that changed, on
/// the right, or under them when the tool window is narrow and tall: as [FileView] shows a file.
final class MyChangesView extends JPanel {

    /// Under this width the values go under the elements, if there is more height than width.
    private static final int SIDE_BY_SIDE_WIDTH = 620;

    private final Project project;
    private final Disposable parent;
    private final ChangeList elements = new ChangeList();
    private final JBLabel elementName = new CutLabel();
    private final JBLabel origin = new CutLabel();
    private final ActionLink accept = new ActionLink(MetroBundle.message("baseline.accept.action"),
            (ActionListener) event -> acceptSelected());
    private final MetricList metrics = new MetricList(this::beforeOf);
    private final OnePixelSplitter splitter = new OnePixelSplitter(false, "stau.metro.my-changes", 0.5f);
    private final JPanel note = new JPanel(new BorderLayout());

    /// @param parent the life of the view
    MyChangesView(@NotNull Project project, @NotNull Disposable parent) {
        super(new BorderLayout());
        this.project = project;
        this.parent = parent;
        splitter.setFirstComponent(ScrollPaneFactory.createScrollPane(elements, true));
        splitter.setSecondComponent(detail());
        add(splitter, BorderLayout.CENTER);
        note.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()), JBUI.Borders.empty(4, 8)));
        add(note, BorderLayout.SOUTH);
        elements.addListSelectionListener(event -> showSelected());
        installElementActions();
        installMetricActions();
    }

    private JComponent detail() {
        elementName.setFont(JBFont.label().asBold());
        origin.setFont(JBFont.small());
        origin.setForeground(UIUtil.getContextHelpForeground());
        final JPanel top = new JPanel(new BorderLayout(JBUI.scale(12), 0));
        top.setBackground(UIUtil.getListBackground());
        top.setBorder(JBUI.Borders.empty(4, 8));
        top.add(elementName, BorderLayout.CENTER);
        top.add(accept, BorderLayout.EAST);
        top.add(origin, BorderLayout.SOUTH);
        final JPanel detail = new JPanel(new BorderLayout());
        detail.setBackground(UIUtil.getListBackground());
        detail.add(top, BorderLayout.NORTH);
        detail.add(ScrollPaneFactory.createScrollPane(metrics, true), BorderLayout.CENTER);
        return detail;
    }

    @NotNull JComponent getPreferredFocus() {
        return elements;
    }

    /// Shows a report with some element.
    void show(@NotNull ChangesReport report) {
        elements.show(report.elements());
        // who comes to the list with a screen reader hears what the header says of all of them
        elements.getAccessibleContext().setAccessibleDescription(ChangesTexts.summary(report));
        showSelected();
        final WrappingLabel text = new WrappingLabel(ChangesTexts.note(report), false);
        text.setForeground(UIUtil.getContextHelpForeground());
        text.setFont(JBFont.small());
        note.removeAll();
        note.add(text, BorderLayout.CENTER);
        note.revalidate();
        note.repaint();
    }

    private void showSelected() {
        final ElementChange change = elements.getSelectedValue();
        elementName.setIcon(change == null ? null : change.element().icon());
        elementName.setText(change == null ? "" : ChangeList.nameOf(change));
        LiteralText.setToolTip(elementName, change == null ? null : change.element().key());
        origin.setText(change == null ? "" : originOf(change));
        LiteralText.setToolTip(origin, change == null ? null : change.file().getPresentableUrl());
        accept.setVisible(change != null && !acceptable(change).isEmpty());
        metrics.show(change == null ? List.of() : change.values().stream().map(ValueChange::after).toList());
    }

    // The file, and what the element was before if it was something else
    private static String originOf(ElementChange change) {
        final String before = ChangesTexts.before(change);
        return before == null ? change.file().getName()
                : MetroBundle.message("summary.joined", change.file().getName(), before);
    }

    // The list of the metrics knows the values after the changes: each is of the selected element
    private String beforeOf(LiveValue value) {
        final ValueChange change = changeOf(value);
        return change == null ? "" : ChangesTexts.valueBefore(change);
    }

    private @Nullable ValueChange changeOf(@Nullable LiveValue value) {
        final ElementChange change = elements.getSelectedValue();
        return change == null ? null
                : change.values().stream().filter(each -> each.after() == value).findFirst().orElse(null);
    }

    // The tool window is wide and low at the bottom, where the two lists go side by side, and narrow and tall at a side
    @Override
    public void doLayout() {
        final boolean stacked = getWidth() < JBUI.scale(SIDE_BY_SIDE_WIDTH) && getHeight() > getWidth();
        if (splitter.getOrientation() != stacked) {
            splitter.setOrientation(stacked);
        }
        super.doLayout();
    }

    // ---------- what the rows do

    /// Takes the editor to the element, where it is in the file now: the code may have changed since it was compared.
    void goToSelected(boolean focus) {
        final ElementChange change = elements.getSelectedValue();
        if (change == null || !change.file().isValid()) {
            return;
        }
        ReadAction.nonBlocking(() -> change.metrics().offsetOf(change.element()))
                .inSmartMode(project)
                .withDocumentsCommitted(project)
                .expireWith(parent)
                .coalesceBy(this)
                .finishOnUiThread(ModalityState.nonModal(), offset -> {
                    if (change.file().isValid()) {
                        new OpenFileDescriptor(project, change.file(), Math.max(0, offset)).navigate(focus);
                    }
                })
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    private void openSelectedMetric() {
        final ElementChange change = elements.getSelectedValue();
        final LiveValue value = metrics.getSelectedValue();
        if (change != null && value != null) {
            ValueDetails.open(change.metrics(), change.element(), value, metrics);
        }
    }

    private void acceptSelected() {
        final ElementChange change = elements.getSelectedValue();
        if (change != null) {
            accept(change, acceptable(change));
        }
    }

    private static void accept(ElementChange change, List<LiveValue> values) {
        change.metrics().accept(change.element(), values.stream().map(LiveValue::metric).toList());
    }

    // The values that got worse, if the project can accept values
    private List<LiveValue> acceptable(ElementChange change) {
        return FileMetrics.canAccept(project)
                ? change.values().stream().filter(ValueChange::worse).map(ValueChange::after).toList() : List.of();
    }

    private void installElementActions() {
        final AnAction jump = new RowAction(MetroBundle.message("column.jump-to-source"),
                () -> elements.getSelectedValue() != null, () -> goToSelected(true));
        jump.registerCustomShortcutSet(new CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)), elements);
        final AnAction jumpAsEditSource = new RowAction(MetroBundle.message("column.jump-to-source"),
                () -> elements.getSelectedValue() != null, () -> goToSelected(true));
        jumpAsEditSource.registerCustomShortcutSet(CommonShortcuts.getEditSource(), elements);
        final AnAction copy = RowAction.copy(elements, () -> {
            final ElementChange change = elements.getSelectedValue();
            return change == null ? null : String.join("\n", ChangesTexts.lines(change));
        });
        elements.addMouseListener(new RowMouse(elements) {
            @Override
            void clicked(@NotNull MouseEvent event) {
                goToSelected(event.getClickCount() > 1);
            }

            @Override
            @NotNull DefaultActionGroup menu() {
                final ElementChange change = elements.getSelectedValue();
                final DefaultActionGroup group = new DefaultActionGroup(jumpAsEditSource);
                addAccept(group, change, acceptable(change));
                group.addSeparator();
                change.values().forEach(value ->
                        ValueDetails.addTo(group, change.metrics(), change.element(), value.after(), elements));
                group.addSeparator();
                group.add(copy);
                if (!change.element().beyond().isEmpty()) {
                    ValueDetails.addPromptTo(group, change.metrics(), change.element(), elements);
                }
                return group;
            }
        });
    }

    private void installMetricActions() {
        new RowAction(MetroBundle.message("ui.explanation.open-action"), () -> metrics.getSelectedValue() != null,
                this::openSelectedMetric)
                .registerCustomShortcutSet(new CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)), metrics);
        final AnAction copy = RowAction.copy(metrics, () -> {
            final ElementChange change = elements.getSelectedValue();
            final ValueChange value = changeOf(metrics.getSelectedValue());
            return change == null || value == null ? null
                    : change.element().key() + '\n' + ChangesTexts.sentence(value);
        });
        metrics.addMouseListener(new RowMouse(metrics) {
            @Override
            void clicked(@NotNull MouseEvent event) {
                final ElementChange change = elements.getSelectedValue();
                if (change != null) {
                    ValueDetails.clicked(change.metrics(), change.element(), metrics, event);
                }
            }

            @Override
            @NotNull DefaultActionGroup menu() {
                final ElementChange change = elements.getSelectedValue();
                final LiveValue value = metrics.getSelectedValue();
                final DefaultActionGroup group = new DefaultActionGroup();
                ValueDetails.addTo(group, change.metrics(), change.element(), value, metrics);
                addAccept(group, change, acceptable(change).contains(value) ? List.of(value) : List.of());
                group.addSeparator();
                group.add(copy);
                return group;
            }
        });
    }

    private static void addAccept(DefaultActionGroup group, ElementChange change, List<LiveValue> values) {
        if (!values.isEmpty()) {
            group.addSeparator();
            group.add(new RowAction(MetroBundle.message("baseline.accept.action"), () -> true,
                    () -> accept(change, values)));
        }
    }

    // ---------- for tests

    @NotNull ChangeList getElements() {
        return elements;
    }

    @NotNull MetricList getMetrics() {
        return metrics;
    }

    @NotNull ActionLink getAcceptLink() {
        return accept;
    }
}
