package stau.metro.ui;

import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.Balloon;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.awt.RelativePoint;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;

/// A warning over a point of a component, which goes away by itself.
public final class WarningBalloon {

    private static final int FADEOUT_MS = 3000;

    private WarningBalloon() {
    }

    public static void show(@NotNull RelativePoint where, @NotNull @Nls String text) {
        JBPopupFactory.getInstance()
                .createHtmlTextBalloonBuilder(text, MessageType.WARNING, null)
                .setFadeoutTime(FADEOUT_MS)
                .createBalloon()
                .show(where, Balloon.Position.above);
    }
}
