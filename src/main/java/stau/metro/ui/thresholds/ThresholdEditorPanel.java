package stau.metro.ui.thresholds;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.PopupMenuListenerAdapter;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import org.jetbrains.annotations.TestOnly;
import stau.metro.core.Metric;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.MetricsResult;
import stau.metro.thresholds.ThresholdResolver;
import stau.metro.ui.LiteralText;
import stau.metro.ui.WrappingLabel;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.PopupMenuEvent;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Edits the four thresholds of a metric in a profile: warning and error, above and below. Each one inherits the
 * reference value of the catalog, uses its own value or is switched off. Under them, what the thresholds would flag
 * in a run: see {@link ThresholdPreview}.
 */
public final class ThresholdEditorPanel extends JPanel {

    enum Mode {
        REFERENCE("threshold.editor.mode.reference"),
        CUSTOM("threshold.editor.mode.custom"),
        OFF("threshold.editor.mode.off");

        private final String key;

        Mode(@PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key) {
            this.key = key;
        }

        @Nls
        String text() {
            return MetroBundle.message(key);
        }
    }

    private record Slot(Side side, ThresholdLevel level) {
    }

    // Once "Custom" is chosen in the list, the value is what comes next. When the list closes, not when the mode
    // changes: the arrow keys change it on their way to "Off"
    private static final class CustomValueFocus extends PopupMenuListenerAdapter {

        private final ComboBox<Mode> mode;
        private final JBTextField field;
        private @Nullable Object before;

        CustomValueFocus(ComboBox<Mode> mode, JBTextField field) {
            this.mode = mode;
            this.field = field;
        }

        @Override
        public void popupMenuWillBecomeVisible(PopupMenuEvent event) {
            before = mode.getSelectedItem();
        }

        @Override
        public void popupMenuWillBecomeInvisible(PopupMenuEvent event) {
            if (before != Mode.CUSTOM && mode.getSelectedItem() == Mode.CUSTOM) {
                field.requestFocusInWindow();
            }
        }
    }

    @NonNls
    private static final String NO_VALUE = "—";
    @NonNls
    private static final String OUTLINE = "JComponent.outline";
    @NonNls
    private static final String OUTLINE_ERROR = "error";

    private static final int CELL_GAP = 4;
    private static final int FOCUS_RING = 3;

    private final Runnable onChange;
    // Which metric the fields are of. Cut when it does not fit, instead of making the editor wider
    private final JBLabel metricName = new JBLabel() {
        @Override
        public Dimension getPreferredSize() {
            return new Dimension(0, super.getPreferredSize().height);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }
    };
    private final Map<Slot, ComboBox<Mode>> modes = new HashMap<>();
    private final Map<Slot, JBTextField> fields = new HashMap<>();
    private final List<JBLabel> percentLabels = new ArrayList<>();
    private final JBLabel incoherence = new JBLabel();
    // The reference limit that does not apply because it contradicts one of the profile. It blocks nothing
    private final JPanel discardedLine = new JPanel(new BorderLayout(JBUI.scale(4), 0));
    private final ThresholdPreview preview;
    // Custom texts that do not parse, per metric: they keep blocking OK and Apply after another metric is shown
    private final Map<MetricInstance, Map<Slot, String>> invalidTexts = new IdentityHashMap<>();
    // Metrics whose thresholds were changed here: if they end up contradicting themselves they block OK and Apply too
    private final Set<MetricInstance> changedInstances = Collections.newSetFromMap(new IdentityHashMap<>());
    private Function<MetricInstance, @Nullable String> lockedReason = locked -> null;
    private @Nullable MetricInstance instance;
    private boolean editable;
    private boolean updating;

    /** An editor with no run to preview the thresholds on. */
    public ThresholdEditorPanel(@NotNull Runnable onChange) {
        this(onChange, null, null);
    }

    /**
     * @param run    the whole run of the level of the metrics edited, which the thresholds are previewed on; null
     *               when there is none
     * @param parent what the preview is disposed with; needed with a run
     */
    public ThresholdEditorPanel(@NotNull Runnable onChange, @Nullable MetricsResult run, @Nullable Disposable parent) {
        super(new GridBagLayout());
        this.onChange = onChange;
        preview = new ThresholdPreview(run, parent);
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.insets = JBUI.insets(2, 4);
        constraints.anchor = GridBagConstraints.WEST;
        constraints.gridy = 0;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        add(metricName, constraints);
        constraints.gridwidth = 1;
        constraints.fill = GridBagConstraints.NONE;
        constraints.gridy++;
        for (ThresholdLevel level : ThresholdLevel.values()) {
            constraints.gridx = level == ThresholdLevel.WARNING ? 1 : 2;
            final JBLabel header = new JBLabel(levelText(level));
            // over the list of its cell, which starts after the gap of the cell and the ring of the focus of the list
            header.setBorder(JBUI.Borders.emptyLeft(CELL_GAP + FOCUS_RING));
            add(header, constraints);
        }
        for (Side side : Side.values()) {
            constraints.gridy++;
            constraints.gridx = 0;
            add(new JBLabel(sideText(side)), constraints);
            for (ThresholdLevel level : ThresholdLevel.values()) {
                constraints.gridx = level == ThresholdLevel.WARNING ? 1 : 2;
                add(createCell(new Slot(side, level)), constraints);
            }
        }
        constraints.gridy++;
        constraints.gridx = 0;
        constraints.gridwidth = 3;
        incoherence.setIcon(AllIcons.General.Warning);
        incoherence.setVisible(false);
        add(incoherence, constraints);
        constraints.gridy++;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        discardedLine.setVisible(false);
        add(discardedLine, constraints);
        constraints.gridy++;
        constraints.weighty = 1;
        constraints.fill = GridBagConstraints.BOTH;
        add(preview, constraints);
        setMetricInstance(null, false);
    }

    private static String levelText(ThresholdLevel level) {
        return MetroBundle.message(
                level == ThresholdLevel.WARNING ? "threshold.editor.warning" : "threshold.editor.error");
    }

    private static String sideText(Side side) {
        return MetroBundle.message(side == Side.ABOVE ? "threshold.editor.above" : "threshold.editor.below");
    }

    private JComponent createCell(Slot slot) {
        final ComboBox<Mode> mode = new ComboBox<>(Mode.values());
        mode.setRenderer(new SimpleListCellRenderer<>() {
            @Override
            public void customize(@NotNull JList<? extends Mode> list, Mode value, int index, boolean selected,
                                  boolean hasFocus) {
                setText(value == null ? "" : value.text());
            }
        });
        mode.addActionListener(event -> modeChanged(slot));
        mode.setToolTipText(MetroBundle.message("threshold.editor.mode.hint"));
        final JBTextField field = new JBTextField(6);
        mode.addPopupMenuListener(new CustomValueFocus(mode, field));
        field.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent event) {
                valueChanged(slot);
            }
        });
        final String level = levelText(slot.level());
        final String side = sideText(slot.side());
        mode.getAccessibleContext().setAccessibleName(
                MetroBundle.message("threshold.editor.accessible.mode", level, side));
        field.getAccessibleContext().setAccessibleName(
                MetroBundle.message("threshold.editor.accessible.value", level, side));
        final JBLabel percent = new JBLabel("%");
        percentLabels.add(percent);
        modes.put(slot, mode);
        fields.put(slot, field);
        // The least a cell takes is the room of its mode, its value and the sign of the ratios, shown or not: with the
        // little its parts say they can do with, an editor given less width than it asks for put the value under the
        // mode, out of view, and a splitter gave it that width. The sign counts always, so that the editor does not
        // change its width from a metric to the next.
        final int gap = JBUI.scale(CELL_GAP);
        final JPanel cell = new JPanel(new FlowLayout(FlowLayout.LEFT, gap, 0)) {
            @Override
            public Dimension getPreferredSize() {
                final Dimension size = super.getPreferredSize();
                if (!percent.isVisible()) {
                    size.width += percent.getPreferredSize().width + gap;
                }
                return size;
            }

            @Override
            public Dimension getMinimumSize() {
                return getPreferredSize();
            }
        };
        cell.add(mode);
        cell.add(field);
        cell.add(percent);
        return cell;
    }

    /**
     * @param reason what to tell, in the place of the preview, of a metric whose thresholds are shown but cannot be
     *               edited; null for nothing
     */
    public void setLockedReason(@NotNull Function<MetricInstance, @Nullable String> reason) {
        lockedReason = reason;
    }

    @TestOnly
    @NotNull String metricNameText() {
        return metricName.isVisible() ? metricName.getText() : "";
    }

    public void setMetricInstance(@Nullable MetricInstance instance, boolean editable) {
        this.instance = instance;
        this.editable = editable && instance != null;
        final String name = instance == null ? null : MetroBundle.message("threshold.editor.metric",
                MetricHelpRenderer.nameWithAbbreviation(instance.getMetric()));
        metricName.setText(name);
        LiteralText.setToolTip(metricName, name);
        metricName.setVisible(name != null);
        updating = true;
        try {
            final boolean ratio = instance != null && ThresholdInput.isRatio(instance.getMetric());
            percentLabels.forEach(label -> label.setVisible(ratio));
            for (Map.Entry<Slot, ComboBox<Mode>> entry : modes.entrySet()) {
                final Slot slot = entry.getKey();
                final ThresholdSetting setting = instance == null
                        ? ThresholdSetting.INHERIT : instance.getThreshold(slot.side(), slot.level());
                entry.getValue().setSelectedItem(modeOf(setting));
                entry.getValue().setEnabled(this.editable);
                showValue(slot, setting);
                final String invalidText = instance == null || !(setting instanceof ThresholdSetting.Custom)
                        ? null : invalidTexts.getOrDefault(instance, Map.of()).get(slot);
                if (invalidText != null) {
                    fields.get(slot).setText(invalidText);
                    fields.get(slot).putClientProperty(OUTLINE, OUTLINE_ERROR);
                }
            }
        } finally {
            updating = false;
        }
        refreshIncoherence();
        refreshDiscarded();
        preview.show(instance, instance == null || this.editable ? null : lockedReason.apply(instance));
    }

    /** Shows the thresholds of the metric again, after they were changed from outside. */
    public void refresh() {
        setMetricInstance(instance, editable);
    }

    private void modeChanged(Slot slot) {
        if (updating || instance == null) {
            return;
        }
        final Mode mode = (Mode) modes.get(slot).getSelectedItem();
        final ThresholdSetting setting = switch (mode == null ? Mode.REFERENCE : mode) {
            case REFERENCE -> ThresholdSetting.INHERIT;
            case OFF -> ThresholdSetting.OFF;
            case CUSTOM -> {
                // Starts from the reference value, so choosing "Custom" changes nothing until the value is edited
                final Double reference = referenceInUiUnits(slot);
                yield new ThresholdSetting.Custom(reference == null ? 0.0 : reference);
            }
        };
        instance.setThreshold(slot.side(), slot.level(), setting);
        forgetInvalid(instance, slot);
        updating = true;
        try {
            showValue(slot, setting);
        } finally {
            updating = false;
        }
        if (setting instanceof ThresholdSetting.Custom) {
            fields.get(slot).selectAll();   // what is typed replaces the value it starts from
        }
        changed();
    }

    private void valueChanged(Slot slot) {
        if (updating || instance == null || modes.get(slot).getSelectedItem() != Mode.CUSTOM) {
            return;
        }
        final JBTextField field = fields.get(slot);
        final Double value = ThresholdInput.parseAllowed(instance.getMetric(), field.getText());
        // The instance keeps the last valid value; the outline tells that the text is not it
        field.putClientProperty(OUTLINE, value == null ? OUTLINE_ERROR : null);
        if (value == null) {
            invalidTexts.computeIfAbsent(instance, key -> new HashMap<>()).put(slot, field.getText());
            // An invalid text is an edit that is still unresolved: the profile counts as modified
            onChange.run();
            return;
        }
        forgetInvalid(instance, slot);
        instance.setThreshold(slot.side(), slot.level(), new ThresholdSetting.Custom(value));
        changed();
    }

    private void forgetInvalid(MetricInstance owner, Slot slot) {
        final Map<Slot, String> texts = invalidTexts.get(owner);
        if (texts != null) {
            texts.remove(slot);
            if (texts.isEmpty()) {
                invalidTexts.remove(owner);
            }
        }
    }

    /** Forgets the invalid texts of metrics whose profile is no longer edited. */
    public void discardInvalidValues(@NotNull Collection<MetricInstance> metrics) {
        metrics.forEach(invalidTexts::remove);
        metrics.forEach(changedInstances::remove);
    }

    private void changed() {
        if (instance != null) {
            changedInstances.add(instance);
        }
        refreshInheritedValues();
        refreshIncoherence();
        refreshDiscarded();
        preview.thresholdsChanged();
        onChange.run();
    }

    private void showValue(Slot slot, ThresholdSetting setting) {
        final JBTextField field = fields.get(slot);
        field.putClientProperty(OUTLINE, null);
        if (setting instanceof ThresholdSetting.Custom custom) {
            field.setText(ThresholdInput.formatNumber(custom.value()));
            field.setEnabled(editable);
            field.setToolTipText(null);
        } else {
            final Double reference = referenceInUiUnits(slot);
            final boolean discarded = setting instanceof ThresholdSetting.Inherit && reference != null
                    && isReferenceDiscarded(slot);
            field.setText(setting instanceof ThresholdSetting.Off || instance == null ? ""
                    : reference == null || discarded ? NO_VALUE : ThresholdInput.formatNumber(reference));
            field.setToolTipText(discarded ? MetroBundle.message("threshold.editor.reference.discarded",
                    ThresholdInput.formatNumber(reference))
                    : editable && reference == null && setting instanceof ThresholdSetting.Inherit
                    ? MetroBundle.message("threshold.editor.reference.none") : null);
            field.setEnabled(false);
        }
    }

    // The reference of the catalog is dropped when it contradicts a limit set in the profile
    private boolean isReferenceDiscarded(Slot slot) {
        return instance != null && ThresholdResolver.effectiveLimits(instance).stream()
                .noneMatch(limit -> limit.side() == slot.side() && limit.level() == slot.level());
    }

    // Said in a line of its own, as nobody looks for a reason in the tooltip of a disabled field
    private void refreshDiscarded() {
        discardedLine.removeAll();
        final String notice = discardedNotice();
        if (notice != null) {
            final JBLabel icon = new JBLabel(AllIcons.General.Information);
            icon.setVerticalAlignment(SwingConstants.TOP);
            discardedLine.add(icon, BorderLayout.WEST);
            discardedLine.add(new WrappingLabel(notice, false), BorderLayout.CENTER);
        }
        discardedLine.setVisible(notice != null);
        revalidate();
        repaint();
    }

    // The reference of a metric is on one side, so at most one of its two limits is discarded
    private @Nullable @Nls String discardedNotice() {
        if (instance == null || !editable) {
            return null;
        }
        for (Slot slot : modes.keySet()) {
            final Double reference = referenceInUiUnits(slot);
            if (reference != null
                    && instance.getThreshold(slot.side(), slot.level()) instanceof ThresholdSetting.Inherit
                    && isReferenceDiscarded(slot)) {
                final boolean noneLeft = ThresholdResolver.effectiveLimits(instance).stream()
                        .noneMatch(limit -> limit.level() == slot.level());
                return MetroBundle.message(slot.level() == ThresholdLevel.WARNING
                                ? "threshold.editor.reference.discarded.warning"
                                : "threshold.editor.reference.discarded.error",
                        ThresholdInput.formatNumber(reference), noneLeft ? 1 : 0);
            }
        }
        return null;
    }

    // Setting one limit can discard the inherited one next to it, or bring it back
    private void refreshInheritedValues() {
        if (instance == null) {
            return;
        }
        updating = true;
        try {
            for (Map.Entry<Slot, ComboBox<Mode>> entry : modes.entrySet()) {
                if (entry.getValue().getSelectedItem() == Mode.REFERENCE) {
                    showValue(entry.getKey(), ThresholdSetting.INHERIT);
                }
            }
        } finally {
            updating = false;
        }
    }

    // The profile keeps ratio thresholds as percentages, the catalog as fractions
    private @Nullable Double referenceInUiUnits(Slot slot) {
        if (instance == null) {
            return null;
        }
        final Metric metric = instance.getMetric();
        final Double reference = ThresholdResolver.referenceValue(metric, slot.side(), slot.level());
        if (reference == null || !ThresholdInput.isRatio(metric)) {
            return reference;
        }
        return ThresholdInput.toPercent(reference);
    }

    private void refreshIncoherence() {
        final Incoherence found = incoherenceOf(instance);
        incoherence.setText(found == null ? "" : found.message());
        incoherence.setVisible(found != null);
    }

    // A disabled metric has no effect, so its thresholds cannot contradict anything
    private static @Nullable Incoherence incoherenceOf(@Nullable MetricInstance metric) {
        return metric == null || !metric.isEnabled() ? null
                : ThresholdInput.incoherence(ThresholdResolver.effectiveLimits(metric));
    }

    private static Mode modeOf(ThresholdSetting setting) {
        return switch (setting) {
            case ThresholdSetting.Inherit _ -> Mode.REFERENCE;
            case ThresholdSetting.Custom _ -> Mode.CUSTOM;
            case ThresholdSetting.Off _ -> Mode.OFF;
        };
    }

    public @Nullable ValidationInfo validateThresholds() {
        return validateThresholds(instance -> null);
    }

    /**
     * The first mistake in the thresholds, or null. One in a metric other than the shown one is on no component, so
     * that the dialog writes it: a component shows its mistake only with the focus or under the mouse, and the panel
     * never has the focus.
     *
     * @param otherProfileName the name of the profile that holds a metric instance other than the shown one, or null
     */
    public @Nullable ValidationInfo validateThresholds(
            @NotNull Function<MetricInstance, @Nullable String> otherProfileName) {
        return validateThresholds(otherProfileName, false);
    }

    /**
     * As {@link #validateThresholds(Function)}, without the mistakes in the metrics of other profiles, those that the
     * function names.
     */
    public @Nullable ValidationInfo validateShownProfile(
            @NotNull Function<MetricInstance, @Nullable String> otherProfileName) {
        return validateThresholds(otherProfileName, true);
    }

    private @Nullable ValidationInfo validateThresholds(Function<MetricInstance, @Nullable String> otherProfileName,
                                                        boolean onlyShownProfile) {
        for (Side side : Side.values()) {
            for (ThresholdLevel level : ThresholdLevel.values()) {
                final Slot slot = new Slot(side, level);
                final JBTextField field = fields.get(slot);
                if (modes.get(slot).getSelectedItem() == Mode.CUSTOM && field.isEnabled()
                        && instance != null
                        && ThresholdInput.parseAllowed(instance.getMetric(), field.getText()) == null) {
                    final String key = ThresholdInput.invalidKey(instance.getMetric(), field.getText());
                    return new ValidationInfo(MetroBundle.message(key), field);
                }
            }
        }
        final Incoherence shown = incoherenceOf(instance);
        if (shown != null) {
            return new ValidationInfo(shown.message(), this);
        }
        for (Map.Entry<MetricInstance, Map<Slot, String>> entry : invalidTexts.entrySet()) {
            // The text of a disabled metric is kept, but it has no effect and does not block
            if (entry.getKey() != instance && entry.getKey().isEnabled() && !entry.getValue().isEmpty()) {
                final String profileName = otherProfileName.apply(entry.getKey());
                if (onlyShownProfile && profileName != null) {
                    continue;
                }
                final String abbreviation = entry.getKey().getMetric().getAbbreviation();
                return new ValidationInfo(profileName == null
                        ? MetroBundle.message("threshold.invalid.other.metric", abbreviation)
                        : MetroBundle.message("threshold.invalid.other.profile", abbreviation, profileName));
            }
        }
        for (MetricInstance other : changedInstances) {
            final Incoherence found = other == instance ? null : incoherenceOf(other);
            if (found != null) {
                final String profileName = otherProfileName.apply(other);
                if (onlyShownProfile && profileName != null) {
                    continue;
                }
                final String abbreviation = other.getMetric().getAbbreviation();
                return new ValidationInfo(profileName == null
                        ? MetroBundle.message("threshold.incoherent.other.metric", abbreviation, found.message())
                        : MetroBundle.message("threshold.incoherent.other.profile", abbreviation, profileName,
                        found.message()));
            }
        }
        return null;
    }

    @TestOnly
    ComboBox<Mode> modeBox(Side side, ThresholdLevel level) {
        return modes.get(new Slot(side, level));
    }

    @TestOnly
    JBTextField valueField(Side side, ThresholdLevel level) {
        return fields.get(new Slot(side, level));
    }

    @TestOnly
    ThresholdPreview preview() {
        return preview;
    }

    @TestOnly
    boolean isIncoherenceShown() {
        return incoherence.isVisible();
    }

    @TestOnly
    String incoherenceText() {
        return incoherence.getText();
    }

    /** The notice of a reference limit that does not apply, or null when there is none */
    @TestOnly
    @Nullable String discardedText() {
        return discardedLine.isVisible() && discardedLine.getComponent(1) instanceof WrappingLabel label
                ? label.getPlainText() : null;
    }

    @TestOnly
    boolean isPercentShown() {
        return percentLabels.get(0).isVisible();
    }
}
