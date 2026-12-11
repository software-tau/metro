package stau.metro.ui;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.ui.components.JBLabel;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;

import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import java.awt.Dimension;
import java.awt.Insets;

/// A label for a sentence that may not fit on one line: it wraps to the width its container gives it and asks for no
/// more width than its longest word, so that a long sentence neither widens its window nor squeezes what is beside it.
/// Its height follows the lines the sentence takes at its width.
public final class WrappingLabel extends JBLabel {

    private final String plainText;

    /// @param centred whether each line is centred; otherwise the lines start on the left
    public WrappingLabel(@NotNull @Nls String text, boolean centred) {
        super(html(text, centred));
        plainText = text;
    }

    private static @NotNull String html(@NotNull String text, boolean centred) {
        final String escaped = StringUtil.escapeXmlEntities(text);
        return centred ? "<html><div align=\"center\">" + escaped + "</div></html>" : "<html>" + escaped + "</html>";
    }

    /// @return the sentence, without the markup that wraps it
    public @NotNull @Nls String getPlainText() {
        return plainText;
    }

    @Override
    public Dimension getPreferredSize() {
        final Dimension size = super.getPreferredSize();
        if (isPreferredSizeSet()) {
            return size;
        }
        final Dimension minimum = getMinimumSize();
        final View view = (View) getClientProperty(BasicHTML.propertyKey);
        final Insets insets = getInsets();
        final int width = getWidth() - insets.left - insets.right;
        if (view != null && width > 0) {
            view.setSize(width, 0);
            size.height = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS)) + insets.top + insets.bottom;
        }
        size.width = minimum.width;
        return size;
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    // A new width changes the lines, and with them the height the label asks for. The layout that gave the width is
    // still running, and marks its container valid when it ends, so the container is laid out again afterwards.
    @Override
    @SuppressWarnings("deprecation")
    public void reshape(int x, int y, int width, int height) {
        final boolean widthChanged = width != getWidth();
        super.reshape(x, y, width, height);
        if (widthChanged && getPreferredSize().height != height) {
            SwingUtilities.invokeLater(this::revalidate);
        }
    }
}
