package stau.metro.breakdown;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Ref;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.ui.UiInterceptors;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.popup.AbstractPopup;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ui.help.ShownExplanation;

import javax.swing.JLabel;
import javax.swing.ListModel;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/// The popup of what adds up to a value ([BreakdownPopup]) that an action of the plugin opens, for the tests: it is not
/// shown, and it is disposed once read.
///
/// @param title   the title of the popup: the metric and its value
/// @param element the name of the element
/// @param parts   the lines of the popup: `+3, if (a > b), if, 2 for nesting · line 12`
public record ShownBreakdown(@NotNull String title, @NotNull String element, @NotNull List<String> parts) {

    /// @return the breakdown that the action opens, once its parts are read; `null` when it opens none
    public static @Nullable ShownBreakdown of(@NotNull Runnable action) {
        return of(action, panel -> {
        });
    }

    /// @return the help of the metric that Explain This Metric opens in the breakdown that the action opens
    public static @Nullable ShownExplanation about(@NotNull Runnable action) {
        final Ref<ShownExplanation> help = new Ref<>();
        of(action, panel -> help.set(ShownExplanation.of(
                () -> UIUtil.findComponentsOfType(panel, ActionLink.class).getLast().doClick())));
        return help.get();
    }

    /// @return what the breakdown that the action opens says under the name of the element
    public static @NotNull List<String> notesOf(@NotNull Runnable action) {
        final List<String> texts = new ArrayList<>();
        of(action, panel -> UIUtil.findComponentsOfType(panel, JLabel.class).stream().skip(1)
                .map(JLabel::getText).forEach(texts::add));
        return texts;
    }

    /// @param reader what the reader does in the popup before it is read
    static @Nullable ShownBreakdown of(@NotNull Runnable action, @NotNull Consumer<BreakdownPanel> reader) {
        final Ref<ShownBreakdown> shown = new Ref<>();
        final Disposable scope = Disposer.newDisposable();
        UiInterceptors.registerPossible(scope, new UiInterceptors.UiInterceptor<>(AbstractPopup.class) {
            @Override
            protected void doIntercept(@NotNull AbstractPopup popup) {
                shown.set(read(popup, reader));
            }
        });
        try {
            action.run();
            waitForPopup();
        } finally {
            Disposer.dispose(scope);
        }
        return shown.get();
    }

    /// Waits until what a click or an action started has opened its window. It takes up to two reads, and the second one
    /// starts when the first one is over, in an event of its own: that of the value that was clicked and that of its parts.
    public static void waitForPopup() {
        for (int i = 0; i < 3; i++) {
            NonBlockingReadActionImpl.waitForAsyncTaskCompletion();
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue();
        }
    }

    /// Reads the popup and disposes it.
    public static @NotNull ShownBreakdown read(@NotNull AbstractPopup popup) {
        return read(popup, panel -> {
        });
    }

    // What the reader does may close the popup, which has no content then
    private static ShownBreakdown read(AbstractPopup popup, Consumer<BreakdownPanel> reader) {
        final String title = UIUtil.findComponentOfType(popup.getTitle(), JLabel.class).getText();
        final BreakdownPanel panel = UIUtil.findComponentOfType(popup.getContent(), BreakdownPanel.class);
        reader.accept(panel);
        final String element = UIUtil.findComponentOfType(panel, JLabel.class).getText();
        Disposer.dispose(popup);
        return new ShownBreakdown(title, element, partsOf(panel));
    }

    private static List<String> partsOf(BreakdownPanel panel) {
        final ListModel<MetricBreakdown.Part> model = panel.parts().getModel();
        return IntStream.range(0, model.getSize()).mapToObj(i -> panel.parts().getCellRenderer()
                .getListCellRendererComponent(panel.parts(), model.getElementAt(i), i, false, false)
                .getAccessibleContext().getAccessibleName()).toList();
    }
}
