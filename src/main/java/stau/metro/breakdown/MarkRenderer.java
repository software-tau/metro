package stau.metro.breakdown;

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorCustomElementRenderer;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.util.ui.GraphicsUtil;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;

/// A mark of [BreakdownMarks] at the end of a line, in the colors of the hints of the IDE.
@SuppressWarnings("rawtypes")   // the interface has the inlays without their type
final class MarkRenderer implements EditorCustomElementRenderer {

    private static final int GAP = 8;
    private static final int PADDING = 6;
    private static final int ARC = 8;

    private final String text;

    MarkRenderer(@NotNull String text) {
        this.text = text;
    }

    @NotNull String text() {
        return text;
    }

    private static Font fontOf(Editor editor) {
        final Font font = editor.getColorsScheme().getFont(EditorFontType.BOLD);
        return font.deriveFont(Math.max(1f, font.getSize2D() - 1));
    }

    @Override
    public int calcWidthInPixels(@NotNull Inlay inlay) {
        final Editor editor = inlay.getEditor();
        return editor.getContentComponent().getFontMetrics(fontOf(editor)).stringWidth(text)
                + JBUI.scale(GAP) + 2 * JBUI.scale(PADDING);
    }

    @Override
    public void paint(@NotNull Inlay inlay, @NotNull Graphics graphics, @NotNull Rectangle target,
                      @NotNull TextAttributes textAttributes) {
        final Editor editor = inlay.getEditor();
        final TextAttributes colors = editor.getColorsScheme()
                .getAttributes(DefaultLanguageHighlighterColors.INLAY_DEFAULT);
        final Graphics2D g = (Graphics2D) graphics.create();
        try {
            GraphicsUtil.setupAAPainting(g);
            final int x = target.x + JBUI.scale(GAP);
            final Color background = colors == null ? null : colors.getBackgroundColor();
            if (background != null) {
                g.setColor(background);
                g.fillRoundRect(x, target.y + 1, target.width - JBUI.scale(GAP), target.height - 2, JBUI.scale(ARC),
                        JBUI.scale(ARC));
            }
            final Color foreground = colors == null ? null : colors.getForegroundColor();
            g.setColor(foreground != null ? foreground : editor.getColorsScheme().getDefaultForeground());
            g.setFont(fontOf(editor));
            final FontMetrics metrics = g.getFontMetrics();
            g.drawString(text, x + JBUI.scale(PADDING),
                    target.y + (target.height + metrics.getAscent() - metrics.getDescent()) / 2);
        } finally {
            g.dispose();
        }
    }
}
