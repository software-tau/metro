package stau.metro.ui.thresholds;

import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;

import javax.swing.*;

/**
 * Test-side access to the package-private controls of {@link ThresholdEditorPanel}, so that the tests of other packages
 * do not need the production API to be public. Modes are named by their constant: REFERENCE, CUSTOM or OFF.
 */
public final class ThresholdEditorAccess {

    private ThresholdEditorAccess() {
    }

    public static void selectMode(ThresholdEditorPanel panel, Side side, ThresholdLevel level, String mode) {
        panel.modeBox(side, level).setSelectedItem(ThresholdEditorPanel.Mode.valueOf(mode));
    }

    public static String mode(ThresholdEditorPanel panel, Side side, ThresholdLevel level) {
        return ((ThresholdEditorPanel.Mode) panel.modeBox(side, level).getSelectedItem()).name();
    }

    public static JComboBox<?> modeBox(ThresholdEditorPanel panel, Side side, ThresholdLevel level) {
        return panel.modeBox(side, level);
    }

    public static JTextField valueField(ThresholdEditorPanel panel, Side side, ThresholdLevel level) {
        return panel.valueField(side, level);
    }

    /** The sentence in the place of the preview, or null when there is none. */
    public static String previewText(ThresholdEditorPanel panel) {
        return panel.preview().holeText();
    }

    /** The line of the preview of the dialog that counts the elements beyond the warning, or null if it is hidden. */
    public static String warningCountText(ThresholdDialog dialog) {
        return dialog.editor().preview().warningCountText();
    }
}
