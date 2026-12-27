package stau.metro.ui.map;

import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ui.LiteralText;

import javax.swing.JPanel;
import java.awt.Dimension;

/// The line below the map: what is selected or what the map has and, while the map has the keyboard, what its keys do.
/// The keys are in gray after the text and only where they fit whole: the text is what the line is there for.
final class MapStatusLine extends JPanel {

    private static final int GAP = 16;

    private final JBLabel text = new JBLabel();
    private final JBLabel keys = new JBLabel();

    MapStatusLine() {
        super(null);
        setOpaque(false);
        keys.setForeground(UIUtil.getContextHelpForeground());
        keys.setVisible(false);
        add(text);
        add(keys);
    }

    /// @param selected whether the text is of what is selected and not of the whole map
    /// @param keysText what the keys do, null when the map does not have the keyboard
    void show(@NotNull @Nls String newText, boolean selected, @Nullable @Nls String keysText) {
        text.setText(newText);
        text.setForeground(selected ? UIUtil.getLabelForeground() : UIUtil.getContextHelpForeground());
        LiteralText.setToolTip(text, newText);      // it may be cut
        keys.setText(keysText == null ? "" : keysText);
        keys.setVisible(keysText != null);
        revalidate();
        repaint();
    }

    @NotNull String text() {
        return text.getText();
    }

    /// @return what the keys do as it is shown, null when it is not
    @Nullable String keysShown() {
        return keys.isVisible() && keys.getWidth() > 0 ? keys.getText() : null;
    }

    // The keys ask for no width: they are not a reason to put the line below the legend
    @Override
    public Dimension getPreferredSize() {
        return isPreferredSizeSet() ? super.getPreferredSize() : text.getPreferredSize();
    }

    @Override
    public void doLayout() {
        final Dimension textSize = text.getPreferredSize();
        final int textWidth = Math.min(getWidth(), textSize.width);
        text.setBounds(0, 0, textWidth, getHeight());
        final int start = textWidth + JBUI.scale(GAP);
        final int keysWidth = keys.getPreferredSize().width;
        keys.setBounds(start, 0, start + keysWidth <= getWidth() ? keysWidth : 0, getHeight());
    }
}
