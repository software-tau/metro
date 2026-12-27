package stau.metro.ui.help;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Ref;
import com.intellij.ui.UiInterceptors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.help.MetricLinks;

import javax.swing.JEditorPane;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import java.util.function.Consumer;

/// The explanation of a metric that an action of the plugin opens, for the tests: the dialog is not shown, and it is
/// disposed once read.
///
/// @param title the title of the dialog
/// @param html  the page of the dialog, as its pane gives it back
/// @param text  the text of that page without its markup, a line for each paragraph
public record ShownExplanation(@NotNull String title, @NotNull String html, @NotNull String text) {

    /// @return the explanation that the action opens; `null` when it opens none
    public static @Nullable ShownExplanation of(@NotNull Runnable action) {
        return of(action, dialog -> {
        });
    }

    /// @return the explanation that takes the place of the one that the action opens when the reader follows its link
    ///         to the metric; `null` when it opens none
    public static @Nullable ShownExplanation linked(@NotNull Runnable action, @NotNull Metric metric) {
        return of(action, dialog -> {
            final JEditorPane pane = dialog.descriptionPane();
            pane.fireHyperlinkUpdate(new HyperlinkEvent(pane, HyperlinkEvent.EventType.ACTIVATED, null,
                    MetricLinks.SCHEME + ":" + metric.getId()));
        });
    }

    // What the reader does in the dialog before it is read
    private static @Nullable ShownExplanation of(Runnable action, Consumer<ExplanationDialog> reader) {
        final Ref<ShownExplanation> shown = new Ref<>();
        final Disposable scope = Disposer.newDisposable();
        UiInterceptors.registerPossible(scope, new UiInterceptors.UiInterceptor<>(ExplanationDialog.class) {
            @Override
            protected void doIntercept(@NotNull ExplanationDialog dialog) {
                reader.accept(dialog);
                shown.set(read(dialog));
            }
        });
        try {
            action.run();
        } finally {
            Disposer.dispose(scope);
        }
        return shown.get();
    }

    /// Reads the dialog and disposes it.
    public static @NotNull ShownExplanation read(@NotNull ExplanationDialog dialog) {
        final JEditorPane pane = dialog.descriptionPane();
        final ShownExplanation shown = new ShownExplanation(dialog.getTitle(), pane.getText(), plainText(pane));
        Disposer.dispose(dialog.getDisposable());
        return shown;
    }

    /// The text of a help pane without its markup.
    public static @NotNull String plainText(@NotNull JEditorPane pane) {
        final Document document = pane.getDocument();
        try {
            return document.getText(0, document.getLength());
        } catch (BadLocationException e) {
            throw new AssertionError(e);
        }
    }
}
