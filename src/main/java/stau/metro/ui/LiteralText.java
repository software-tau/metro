package stau.metro.ui;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.util.List;
import java.util.stream.Collectors;

/// Plain text for the places where the platform reads HTML: tooltips, the hints of the editor and the messages of the
/// dialogs. It reads them as HTML whether they begin with `<html>` or not, so a plain text would lose whatever looks
/// like a tag, as the `<` of a limit below or the `<init>` of a Kotlin class, and a name or a reason that comes from a
/// file of the project could make the IDE load an image from anywhere. What is HTML already, such as the help of a
/// metric, does not go through here: it would show its tags.
public final class LiteralText {

    private LiteralText() {
    }

    /// HTML that shows the text as it is.
    public static @NotNull @Nls String html(@NotNull String text) {
        return html(List.of(text));
    }

    /// HTML that shows the lines as they are, one under another.
    public static @NotNull @Nls String html(@NotNull List<String> lines) {
        return lines.stream().map(StringUtil::escapeXmlEntities)
                .collect(Collectors.joining("<br>", "<html>", "</html>"));
    }

    /// Gives the component a tooltip that shows the text as it is; `null` takes away the one it had.
    public static void setToolTip(@NotNull JComponent component, @Nullable String text) {
        setToolTip(component, text == null ? List.of() : List.of(text));
    }

    /// The same with a line for each text; none takes away the tooltip. The component is also described with the plain
    /// text: without a description of its own, a screen reader would read the markup of the tooltip.
    public static void setToolTip(@NotNull JComponent component, @NotNull List<String> lines) {
        component.setToolTipText(lines.isEmpty() ? null : html(lines));
        component.getAccessibleContext().setAccessibleDescription(lines.isEmpty() ? null : String.join("; ", lines));
    }
}
