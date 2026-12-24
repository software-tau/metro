package stau.metro.testutil;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JLabel;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import javax.swing.text.Element;
import javax.swing.text.ElementIterator;

/// What the user reads in the tooltips and messages that the platform takes as HTML.
public final class Tooltips {

    private Tooltips() {
    }

    /// The text that the platform shows for a tooltip or a message, its lines separated by `\n`. It puts the text raw
    /// inside its own HTML, whether it begins with `<html>` or not, so what looks like a tag is not shown.
    public static @Nullable String shown(@Nullable String html) {
        return html == null ? null : rendered(html);
    }

    private static String rendered(@NotNull String html) {
        final Document document = BasicHTML.createHTMLView(new JLabel(), "<html><div>" + html + "</div></html>")
                .getDocument();
        final StringBuilder text = new StringBuilder();
        final ElementIterator elements = new ElementIterator(document.getDefaultRootElement());
        for (Element element = elements.next(); element != null; element = elements.next()) {
            if (element.isLeaf()) {
                text.append(element.getName().equals("br") ? "\n" : textOf(document, element));
            }
        }
        return text.toString().strip();
    }

    private static String textOf(Document document, Element element) {
        try {
            return document.getText(element.getStartOffset(), Math.min(element.getEndOffset(), document.getLength())
                    - element.getStartOffset());
        } catch (BadLocationException e) {
            throw new AssertionError(e);
        }
    }
}
