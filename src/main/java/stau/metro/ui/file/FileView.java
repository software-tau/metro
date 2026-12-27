package stau.metro.ui.file;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CommonShortcuts;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.DropDownLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.LiveValue;
import stau.metro.editor.MeasuredElement;
import stau.metro.i18n.MetroBundle;
import stau.metro.newcode.NewCode;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.LiteralText;
import stau.metro.ui.MeasureProject;
import stau.metro.ui.WrappingLabel;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// A file with its values: what there is to say of it in a line, its elements on the left and the metrics of the selected
/// one on the right, or under them when the tool window is narrow and tall. With the option Only New Code a line says how
/// many elements it leaves out. The last line says with which thresholds they are judged, which metrics these are and how
/// to get the others.
final class FileView extends JPanel {

    /// Under this width the metrics go under the elements, if there is more height than width.
    private static final int SIDE_BY_SIDE_WIDTH = 620;
    /// Under this width what is beside something goes under it.
    private static final int ONE_LINE_WIDTH = 460;

    /// The order of the elements, by its name.
    enum Order {
        WORST_FIRST, CODE;

        @Override
        public @Nls String toString() {
            return MetroBundle.message(this == WORST_FIRST ? "file.order.worst" : "file.order.code");
        }
    }

    private final Project project;
    private final Runnable everyMetricAsked;
    private final StauMetroConfig config = StauMetroConfig.getInstance();

    private final JBLabel fileName = new CutLabel();
    private final JBLabel summary = new CutLabel();
    private final JPanel title = new JPanel();
    private final JPanel header = new JPanel(new BorderLayout(JBUI.scale(12), JBUI.scale(2)));
    private final DropDownLink<Order> order;
    private final JBCheckBox onlyNewCode = new JBCheckBox(MetroBundle.message("new-code.option"));
    private final JBLabel newCode = new CutLabel();
    private final ElementList elements = new ElementList();
    private final JBLabel elementName = new CutLabel();
    private final ActionLink everyMetric = new ActionLink("", (ActionListener) event -> toggleEveryMetric());
    private final MetricList metrics = new MetricList();
    private final JBLabel noMetrics = new JBLabel(MetroBundle.message("file.element.no-thresholds"));
    private final OnePixelSplitter splitter = new OnePixelSplitter(false, "stau.metro.current-file", 0.45f);
    private final JPanel footer = new JPanel(new BorderLayout(JBUI.scale(12), JBUI.scale(2)));
    private final ActionLink measure = new ActionLink(MeasureProject.text(), (ActionListener) event -> measureProject());
    private final ActionLink checkChanges = new ActionLink(
            MetroBundle.message("action.StauMetro.CheckMyChanges.text"), (ActionListener) event -> checkMyChanges());
    private boolean hasChangesToCheck = false;
    // the last file shown, which stays while the values of the next one are read
    private @Nullable FileState shown = null;
    private boolean narrow = false;
    // while the rows are replaced the selection goes and comes back
    private boolean replacing = false;

    /// @param everyMetricAsked called when the user asks for the metrics without thresholds, which may not be known
    FileView(@NotNull Project project, @NotNull Runnable everyMetricAsked) {
        super(new BorderLayout());
        this.project = project;
        this.everyMetricAsked = everyMetricAsked;
        order = new DropDownLink<>(config.isCurrentFileInCodeOrder() ? Order.CODE : Order.WORST_FIRST,
                List.of(Order.values()), this::changeOrder);
        order.getAccessibleContext().setAccessibleDescription(MetroBundle.message("file.order"));
        add(header(), BorderLayout.NORTH);
        splitter.setFirstComponent(elements.inScrollPane());
        splitter.setSecondComponent(detail());
        add(splitter, BorderLayout.CENTER);
        footer.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineTop(JBColor.border()),
                JBUI.Borders.empty(4, 8)));
        add(footer, BorderLayout.SOUTH);
        elements.addListSelectionListener(event -> {
            if (!replacing) {
                showSelected();
            }
        });
        installElementActions();
        installMetricActions();
    }

    private JComponent header() {
        fileName.setFont(JBFont.label().asBold());
        title.setLayout(new BoxLayout(title, BoxLayout.X_AXIS));
        title.setOpaque(false);
        title.add(fileName);
        summary.setBorder(JBUI.Borders.emptyLeft(12));
        header.setOpaque(false);
        onlyNewCode.setOpaque(false);
        LiteralText.setToolTip(onlyNewCode, MetroBundle.message("new-code.option.tooltip"));
        onlyNewCode.addActionListener(event -> NewCode.setOn(onlyNewCode.isSelected()));
        newCode.setForeground(UIUtil.getContextHelpForeground());
        newCode.setBorder(JBUI.Borders.emptyTop(2));
        final JPanel top = new JPanel(new BorderLayout());
        top.setBorder(JBUI.Borders.compound(JBUI.Borders.customLineBottom(JBColor.border()),
                JBUI.Borders.empty(4, 8)));
        top.add(header, BorderLayout.CENTER);
        top.add(newCode, BorderLayout.SOUTH);
        placeHeader();
        return top;
    }

    // Beside the name of the file, or under it when there is no room
    private void placeHeader() {
        header.removeAll();
        final JPanel options = new JPanel();
        options.setLayout(new BoxLayout(options, BoxLayout.X_AXIS));
        options.setOpaque(false);
        if (narrow) {
            final JPanel under = new JPanel(new BorderLayout());
            under.setOpaque(false);
            under.add(summary, BorderLayout.CENTER);
            under.add(onlyNewCode, BorderLayout.SOUTH);
            header.add(under, BorderLayout.SOUTH);
        } else {
            title.add(summary);
            options.add(onlyNewCode);
            options.add(Box.createHorizontalStrut(JBUI.scale(12)));
        }
        options.add(order);
        header.add(title, BorderLayout.CENTER);
        header.add(options, BorderLayout.EAST);
        header.revalidate();
    }

    private JComponent detail() {
        elementName.setFont(JBFont.label().asBold());
        noMetrics.setForeground(UIUtil.getContextHelpForeground());
        noMetrics.setBorder(JBUI.Borders.empty(4, 8));
        final JPanel top = new JPanel(new BorderLayout(JBUI.scale(12), 0));
        top.setBackground(UIUtil.getListBackground());
        top.setBorder(JBUI.Borders.empty(4, 8));
        top.add(elementName, BorderLayout.CENTER);
        top.add(everyMetric, BorderLayout.EAST);
        final JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(top, BorderLayout.NORTH);
        head.add(noMetrics, BorderLayout.SOUTH);
        final JPanel detail = new JPanel(new BorderLayout());
        detail.setBackground(UIUtil.getListBackground());
        detail.add(head, BorderLayout.NORTH);
        detail.add(ScrollPaneFactory.createScrollPane(metrics, true), BorderLayout.CENTER);
        return detail;
    }

    @NotNull JComponent getPreferredFocus() {
        return elements;
    }

    // ---------- what is shown

    /// Shows the values of a file, or new ones of the file shown.
    ///
    /// @param state one with values
    /// @param caret where the caret is in the file, or -1
    void show(@NotNull FileState state, int caret) {
        final FileMetrics measured = Objects.requireNonNull(state.metrics());
        final VirtualFile file = Objects.requireNonNull(state.file());
        final boolean sameFile = shown != null && file.equals(shown.file());
        final boolean checkable = MyChangesTab.isAvailable(project);
        final boolean sameFooter = shown != null && shown.inRuns() == state.inRuns()
                && Objects.equals(profileOf(shown), profileOf(state)) && hasChangesToCheck == checkable;
        hasChangesToCheck = checkable;
        shown = state;
        fileName.setText(file.getName());
        fileName.setIcon(file.getFileType().getIcon());
        LiteralText.setToolTip(fileName, file.getPresentableUrl());
        final boolean nothingNew = measured.elements().isEmpty();
        // the list says it when there is nothing new
        summary.setText(nothingNew ? "" : FileTexts.summary(measured));
        final boolean beyond = FileTexts.severity(measured).isProblem();
        summary.setIcon(beyond ? ElementList.iconOf(FileTexts.severity(measured)) : null);
        LiteralText.setToolTip(summary, measured.profileName() == null ? null
                : MetroBundle.message("editor.hint.tooltip.profile", measured.profileName()));
        everyMetric.setVisible(measured.hasThresholds() && !nothingNew);
        showNewCode(state);
        showElements(measured, sameFile, caret);
        if (!sameFooter) {
            fillFooter();
        }
    }

    private static @Nullable @Nls String profileOf(FileState state) {
        return state.metrics() == null ? null : state.metrics().profileName();
    }

    private void showNewCode(FileState state) {
        final String text = FileTexts.changed(state);
        onlyNewCode.setSelected(NewCode.isOn());
        onlyNewCode.setVisible(NewCode.isAvailable() || text != null);
        newCode.setVisible(text != null);
        newCode.setText(text);
        LiteralText.setToolTip(newCode, text);
        elements.getEmptyText().setText(FileTexts.summary(state));
    }

    private void showElements(FileMetrics measured, boolean sameFile, int caret) {
        replacing = true;
        try {
            elements.show(measured.elements(), !config.isCurrentFileInCodeOrder(), sameFile, caret);
        } finally {
            replacing = false;
        }
        showSelected();
    }

    /// Selects the element that the caret is in.
    void followCaret(int caret) {
        elements.followCaret(caret);
    }

    private void showSelected() {
        final MeasuredElement element = elements.getSelectedValue();
        final boolean every = shown != null && shown.metrics() != null
                && (config.isCurrentFileEveryMetric() || !shown.metrics().hasThresholds());
        final List<LiveValue> values = element == null ? List.of()
                : element.worstFirst().stream().filter(value -> every || value.isJudged()).toList();
        elementName.setIcon(element == null ? null : element.icon());
        elementName.setText(element == null ? "" : elements.nameOf(element));
        LiteralText.setToolTip(elementName, element == null ? null : element.key());
        everyMetric.setText(MetroBundle.message(config.isCurrentFileEveryMetric()
                ? "file.metrics.judged" : "file.metrics.every"));
        noMetrics.setVisible(element != null && values.isEmpty());
        metrics.show(values);
    }

    private void fillFooter() {
        final boolean inRuns = shown != null && shown.inRuns();
        final String profile = shown == null ? null : profileOf(shown);
        final String which = MetroBundle.message(inRuns ? "file.live" : "file.not-in-runs");
        final WrappingLabel note = new WrappingLabel(
                profile == null ? which : MetroBundle.message("changes.thresholds", profile) + ' ' + which, false);
        note.setForeground(UIUtil.getContextHelpForeground());
        note.setFont(JBFont.small());
        final JPanel links = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        links.setOpaque(false);
        if (hasChangesToCheck) {
            links.add(checkChanges);
        }
        if (inRuns) {
            measure.setBorder(JBUI.Borders.emptyLeft(hasChangesToCheck ? 12 : 0));
            links.add(measure);
        }
        for (final ActionLink link : List.of(checkChanges, measure)) {
            link.setFont(JBFont.small());
        }
        footer.removeAll();
        footer.add(note, BorderLayout.CENTER);
        footer.add(links, narrow ? BorderLayout.SOUTH : BorderLayout.EAST);
        footer.revalidate();
        footer.repaint();
    }

    private void changeOrder(Order chosen) {
        config.setCurrentFileInCodeOrder(chosen == Order.CODE);
        final FileState state = shown;
        if (state != null) {
            showElements(Objects.requireNonNull(state.metrics()), true, elements.getLastCaret());
            elements.ensureIndexIsVisible(elements.getSelectedIndex());
        }
    }

    private void toggleEveryMetric() {
        config.setCurrentFileEveryMetric(!config.isCurrentFileEveryMetric());
        showSelected();
        everyMetricAsked.run();
    }

    private void measureProject() {
        MeasureProject.start(project, this);
    }

    private void checkMyChanges() {
        MyChangesTab.check(project);
    }

    // The tool window is wide and low at the bottom, where the two lists go side by side, and narrow and tall at a side
    @Override
    public void doLayout() {
        final int width = getWidth();
        final boolean stacked = width < JBUI.scale(SIDE_BY_SIDE_WIDTH) && getHeight() > width;
        if (splitter.getOrientation() != stacked) {
            splitter.setOrientation(stacked);
        }
        final boolean tight = width < JBUI.scale(ONE_LINE_WIDTH);
        if (tight != narrow) {
            narrow = tight;
            // the whole width for the sentence of the file, in a line of its own
            summary.setBorder(JBUI.Borders.emptyLeft(tight ? 0 : 12));
            placeHeader();
            fillFooter();
        }
        super.doLayout();
    }

    // ---------- what the rows do

    private void openSelectedMetric() {
        final MeasuredElement element = elements.getSelectedValue();
        final LiveValue value = metrics.getSelectedValue();
        if (element != null && value != null && shown != null && shown.metrics() != null) {
            ValueDetails.open(shown.metrics(), element, value, metrics);
        }
    }

    /// Takes the editor to the element.
    void goToSelected(boolean focus) {
        final MeasuredElement element = elements.getSelectedValue();
        final VirtualFile file = shown == null ? null : shown.file();
        if (element != null && file != null && file.isValid()) {
            new OpenFileDescriptor(project, file, element.offset()).navigate(focus);
        }
    }

    private void installElementActions() {
        final AnAction jump = new RowAction(MetroBundle.message("column.jump-to-source"),
                () -> elements.getSelectedValue() != null, () -> goToSelected(true));
        jump.registerCustomShortcutSet(new CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)), elements);
        final AnAction jumpAsEditSource = new RowAction(MetroBundle.message("column.jump-to-source"),
                () -> elements.getSelectedValue() != null, () -> goToSelected(true));
        jumpAsEditSource.registerCustomShortcutSet(CommonShortcuts.getEditSource(), elements);
        final AnAction copy = RowAction.copy(elements, () -> {
            final MeasuredElement element = elements.getSelectedValue();
            return element == null ? null : String.join("\n", linesOf(element));
        });
        elements.addMouseListener(new RowMouse(elements) {
            @Override
            void clicked(MouseEvent event) {
                goToSelected(event.getClickCount() > 1);
            }

            @Override
            DefaultActionGroup menu() {
                final MeasuredElement element = elements.getSelectedValue();
                final DefaultActionGroup group = new DefaultActionGroup(jumpAsEditSource);
                final List<LiveValue> marked = new ArrayList<>(element.beyond());
                marked.addAll(element.accepted());
                addAcceptances(group, element, marked);
                final FileMetrics measured = shown == null ? null : shown.metrics();
                final boolean withDetails = measured != null && !marked.isEmpty();
                if (withDetails) {
                    group.addSeparator();
                    marked.forEach(value -> ValueDetails.addTo(group, measured, element, value, elements));
                }
                group.addSeparator();
                group.add(copy);
                if (withDetails) {
                    ValueDetails.addPromptTo(group, measured, element, elements);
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
            final MeasuredElement element = elements.getSelectedValue();
            final LiveValue value = metrics.getSelectedValue();
            return element == null || value == null ? null : element.key() + '\n' + FileTexts.sentence(value);
        });
        metrics.addMouseListener(new RowMouse(metrics) {
            @Override
            void clicked(MouseEvent event) {
                final MeasuredElement element = elements.getSelectedValue();
                if (element != null && shown != null && shown.metrics() != null) {
                    ValueDetails.clicked(shown.metrics(), element, metrics, event);
                }
            }

            @Override
            DefaultActionGroup menu() {
                final MeasuredElement element = elements.getSelectedValue();
                final LiveValue value = metrics.getSelectedValue();
                final DefaultActionGroup group = new DefaultActionGroup();
                if (shown != null && shown.metrics() != null) {
                    ValueDetails.addTo(group, shown.metrics(), element, value, metrics);
                }
                addAcceptances(group, element, List.of(value));
                group.addSeparator();
                group.add(copy);
                return group;
            }
        });
    }

    // Accept... for the values beyond a threshold and Remove Acceptance for the accepted ones, as in the results. Not for
    // a file that no run measures: there is nobody to accept them for
    private void addAcceptances(DefaultActionGroup group, MeasuredElement element, List<LiveValue> values) {
        final FileState state = shown;
        if (state == null || state.metrics() == null || !state.inRuns() || !FileMetrics.canAccept(project)) {
            return;
        }
        final List<LiveValue> beyond = values.stream().filter(LiveValue::isBeyond).toList();
        final List<LiveValue> accepted = values.stream().filter(value -> value.acceptance() != null).toList();
        if (!beyond.isEmpty() || !accepted.isEmpty()) {
            group.addSeparator();
        }
        if (!beyond.isEmpty()) {
            group.add(new RowAction(MetroBundle.message("baseline.accept.action"), () -> true,
                    () -> state.metrics().accept(element, beyond.stream().map(LiveValue::metric).toList())));
        }
        if (!accepted.isEmpty()) {
            group.add(new RowAction(MetroBundle.message("baseline.remove.action"), () -> true,
                    () -> state.metrics().removeAcceptances(accepted)));
        }
    }

    // The element and the metrics shown of it, a line for each
    private List<String> linesOf(MeasuredElement element) {
        final List<String> lines = new ArrayList<>();
        lines.add(element.key());
        element.values().stream().filter(LiveValue::isJudged).forEach(value -> lines.add(FileTexts.sentence(value)));
        return lines;
    }

    // ---------- for tests

    @NotNull ElementList getElements() {
        return elements;
    }

    @NotNull MetricList getMetrics() {
        return metrics;
    }

    @NotNull JBLabel getSummary() {
        return summary;
    }

    @NotNull JBCheckBox getOnlyNewCode() {
        return onlyNewCode;
    }

    /// What the option Only New Code leaves out, or `null` without it.
    @Nullable String getNewCode() {
        return newCode.isVisible() ? newCode.getText() : null;
    }

    @NotNull DropDownLink<Order> getOrder() {
        return order;
    }

    @NotNull ActionLink getEveryMetricLink() {
        return everyMetric;
    }

    @NotNull OnePixelSplitter getSplitter() {
        return splitter;
    }
}
