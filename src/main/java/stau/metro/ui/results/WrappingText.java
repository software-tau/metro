package stau.metro.ui.results;

import com.intellij.ui.components.JBLabel;

import javax.swing.Icon;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import java.awt.Dimension;
import java.awt.Insets;

/// A label whose HTML text wraps to the width it is given, as a notice at the top of a narrow tool window, and that asks
/// for the height of its wrapped lines; a label asks for that of its lines unwrapped, so the rest would be cut. It asks
/// for the width of its text in one line, unlike [stau.metro.ui.WrappingLabel], so that something can go beside it.
///
/// The height follows the width from the layout after the one that changed it, which a change of width asks for once that
/// one has ended: it marks its containers valid at its end, and a request made in it was lost, so that the last lines
/// were over the counts below. It asks for a pixel more than its lines, whose width is not a whole number: with less than
/// it, the last word would go to a line of its own.
/// [JBLabel#setAllowAutoWrapping] wraps only a copyable label, which shows its text in an editor pane.
final class WrappingText extends JBLabel {

    @Override
    public Dimension getPreferredSize() {
        if (isPreferredSizeSet() || !(getClientProperty(BasicHTML.propertyKey) instanceof View view)) {
            return super.getPreferredSize();
        }
        // The size of the lines unwrapped, which the view gives once laid out at their width again. Asked of the
        // view of the document: the one of the label answers the width it was last laid out at
        final float unwrappedWidth = view.getViewCount() == 0 ? view.getPreferredSpan(View.X_AXIS)
                : view.getView(0).getPreferredSpan(View.X_AXIS);
        view.setSize(unwrappedWidth, 0);
        final Dimension size = super.getPreferredSize();
        final Insets insets = getInsets();
        final Icon icon = getIcon();
        final int textWidth = getWidth() - insets.left - insets.right
                - (icon == null ? 0 : icon.getIconWidth() + getIconTextGap());
        if (textWidth <= 0 || textWidth >= unwrappedWidth) {
            return new Dimension(size.width + 1, size.height);
        }
        view.setSize(textWidth, 0);
        final int textHeight = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS));
        final int iconHeight = icon == null ? 0 : icon.getIconHeight();
        return new Dimension(size.width + 1, Math.max(textHeight, iconHeight) + insets.top + insets.bottom);
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        final boolean otherWidth = width != getWidth();
        super.setBounds(x, y, width, height);
        if (otherWidth && getClientProperty(BasicHTML.propertyKey) != null) {
            SwingUtilities.invokeLater(this::revalidate);
        }
    }
}
