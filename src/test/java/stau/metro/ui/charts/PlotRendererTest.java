package stau.metro.ui.charts;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.impl.LaterInvocator;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import javax.swing.*;
import java.awt.*;
import java.util.Map;

import static stau.metro.ui.charts.SpecSupport.*;

public class PlotRendererTest extends BasePlatformTestCase {

    private static Map<String, Object> steps() {
        return steps(list(0.0, 50.0, 100.0));
    }

    private static Map<String, Object> steps(Object breaks) {
        final Map<String, Object> layer = map("geom", "step", "direction", "hv",
                "data", map("x", list(1.0, 2.0, 4.0), "y", list(25.0, 75.0, 100.0)),
                "mapping", map("x", "x", "y", "y"));
        return plot(list(layer), list(map("aesthetic", "y", "name", "%", "limits", list(0.0, 100.0),
                "breaks", breaks, "labels", list("0%", "50%", "100%"))));
    }

    public void testValidSpecIsBuiltInTheBackground() {
        final Disposable parent = Disposer.newDisposable(getTestRootDisposable(), "plot");
        final JComponent plot = PlotRenderer.render(steps(), parent);
        final JPanel host = new JPanel(new BorderLayout());
        host.add(plot, BorderLayout.CENTER);
        host.setSize(600, 400);
        host.doLayout();

        PlatformTestUtil.waitWithEventsDispatching("the plot panel built no component",
                () -> plot.getComponentCount() > 0, 20);

        assertTrue("the plot panel built no component", plot.getComponentCount() > 0);
        assertNull(PlotRenderer.validate(steps()));
    }

    // The preview of the threshold editor, a modal dialog, stayed empty on 2026.3: the panel of the charts module only
    // builds its plot outside modal dialogs there
    public void testThePlotForAModalDialogIsBuiltWhileOneIsOpen() {
        final Object dialog = new Object();
        LaterInvocator.enterModal(dialog);
        try {
            final JComponent plot = PlotRenderer.renderInModalDialog(steps(), getTestRootDisposable());
            final JPanel host = new JPanel(new BorderLayout());
            host.add(plot, BorderLayout.CENTER);
            host.setSize(600, 400);
            host.doLayout();

            PlatformTestUtil.waitWithEventsDispatching("the plot was not built in the modal dialog",
                    () -> plot.getComponentCount() > 0, 20);
        } finally {
            LaterInvocator.leaveModal(dialog);
        }
    }

    public void testInvalidSpecForAModalDialogShowsTheReason() {
        final JComponent component = PlotRenderer.renderInModalDialog(plot(list(map("geom", "no_such_geom")), list()),
                getTestRootDisposable());

        assertTrue(component instanceof JLabel);
        assertTrue(((JLabel) component).getText(), ((JLabel) component).getText().contains("no_such_geom"));
    }

    public void testInvalidSpecShowsTheReason() {
        final Map<String, Object> spec = plot(list(map("geom", "no_such_geom")), list());

        final JComponent component = PlotRenderer.render(spec, getTestRootDisposable());

        assertTrue(component instanceof JLabel);
        assertTrue(((JLabel) component).getText(), ((JLabel) component).getText().contains("no_such_geom"));
        assertNotNull(PlotRenderer.validate(spec));
    }

    public void testIntegerBreaksAreRejectedByValidation() {
        final Map<String, Object> spec = steps(list(0, 50, 100));

        assertNotNull(PlotRenderer.validate(spec));
    }
}
