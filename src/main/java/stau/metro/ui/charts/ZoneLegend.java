package stau.metro.ui.charts;

import com.intellij.ui.components.JBLabel;
import com.intellij.ui.scale.JBUIScale;
import com.intellij.util.ui.ColorIcon;
import com.intellij.util.ui.JBUI;
import stau.metro.thresholds.Severity;
import stau.metro.ui.ChartColors;

import javax.swing.*;
import java.awt.*;
import java.util.List;

/// The colors of the zones with their names, below a table whose bars have them.
final class ZoneLegend extends JPanel {

    private static final int SWATCH = 10;

    ZoneLegend() {
        super(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), JBUI.scale(2)));
        for (Severity zone : List.of(Severity.OK, Severity.WARNING, Severity.ERROR)) {
            add(new JBLabel(ChartTexts.zone(zone),
                    JBUIScale.scaleIcon(new ColorIcon(SWATCH, ChartColors.zone(zone))), SwingConstants.LEFT));
        }
    }
}
