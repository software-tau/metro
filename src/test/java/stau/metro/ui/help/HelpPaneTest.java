package stau.metro.ui.help;

import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Metric;
import stau.metro.metrics.methods.MethodMetrics;

import javax.swing.text.html.HTMLEditorKit;

public class HelpPaneTest extends BasePlatformTestCase {

    public void testTheExplanationPaneUsesThePlatformHtmlKit() {
        final ExplanationDialog dialog = new ExplanationDialog(getProject());
        try {
            final Metric metric = MethodMetrics.CYCLOMATIC_COMPLEXITY;
            HelpPane.loadDescription(metric, dialog.descriptionPane());

            assertFalse(HTMLEditorKit.class == dialog.descriptionPane().getEditorKit().getClass());
            assertTrue(dialog.descriptionPane().getText().contains(metric.getDisplayName()));
        } finally {
            Disposer.dispose(dialog.getDisposable());
        }
    }
}
