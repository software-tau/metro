package stau.metro.ui.help;

import com.intellij.util.ui.HTMLEditorKitBuilder;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.help.MetricHelpRenderer;

import javax.swing.*;

public final class HelpPane {

    private static final String EMPTY_PAGE = "<html><body></body></html>";

    private HelpPane() {
    }

    // The platform kit applies the IDE font and colours; setContentType would replace it, so it is not called again.
    public static void configure(@NotNull JEditorPane pane) {
        pane.setEditorKit(new HTMLEditorKitBuilder().build());
        pane.setEditable(false);
        pane.setText(EMPTY_PAGE);
    }

    public static void clear(@NotNull JEditorPane pane) {
        pane.setText(EMPTY_PAGE);
    }

    public static void loadDescription(@NotNull Metric metric, @NotNull JEditorPane pane) {
        pane.setText(MetricHelpRenderer.explanation(metric));
        pane.setCaretPosition(0);
    }
}
