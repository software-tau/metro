package stau.metro.ui.results;

import com.intellij.ide.ui.LafManager;
import com.intellij.ide.ui.LafManagerListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.scale.JBUIScale;
import com.intellij.util.IJSwingUtilities;

import javax.swing.JComponent;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import java.awt.Font;

/// Changes the scale and the font of the IDE while a component is shown, as Zoom IDE and Settings do.
final class IdeLook {

    private static final String TABLE_FONT = "Table.font";

    private IdeLook() {
    }

    /// Runs the action with the scale, and puts the one of before back.
    static void withScale(float scale, Runnable action) {
        final float before = JBUIScale.scale(1f);
        JBUIScale.setUserScaleFactorForTest(scale);
        try {
            action.run();
        } finally {
            JBUIScale.setUserScaleFactorForTest(before);
        }
    }

    /// Runs the action with the scale and with the font of the tables made larger, once the component follows them, and
    /// puts those of before back, which the component does not follow.
    ///
    /// @param fontRatio how many times larger the font is: 1 for the same one, as in another theme
    static void change(float scale, float fontRatio, JComponent shown, Runnable action) {
        final Object font = UIManager.getLookAndFeelDefaults().getFont(TABLE_FONT);
        withScale(scale, () -> {
            if (fontRatio != 1) {
                final Font larger = UIManager.getFont(TABLE_FONT);
                // A font of the look, as the IDE puts: a component keeps any other one when the look changes again. The
                // font of macOS gives one of the look when it is derived, that of Linux does not
                UIManager.getLookAndFeelDefaults().put(TABLE_FONT,
                        new FontUIResource(larger.deriveFont(larger.getSize2D() * fontRatio)));
            }
            try {
                follow(shown);
                action.run();
            } finally {
                UIManager.getLookAndFeelDefaults().put(TABLE_FONT, font);
            }
        });
    }

    /// Tells the look of now in the order of the platform (`LafManagerImpl`): first its listeners, and then the
    /// components, which take their fonts.
    static void follow(JComponent shown) {
        ApplicationManager.getApplication().getMessageBus().syncPublisher(LafManagerListener.TOPIC)
                .lookAndFeelChanged(LafManager.getInstance());
        IJSwingUtilities.updateComponentTreeUI(shown);
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
    }
}
