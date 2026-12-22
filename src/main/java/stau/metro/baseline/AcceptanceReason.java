package stau.metro.baseline;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import java.util.Collection;

/// Why some values are accepted, as the user is asked for it, whether they accept them in the results or in the
/// editor.
public final class AcceptanceReason {

    private AcceptanceReason() {
    }

    /// Asks for the reason of accepting an element, with a dialog. In the EDT.
    ///
    /// @param name    the element as the user sees it
    /// @param current the reason to offer, or `null`
    /// @return the reason, empty if the user gave none; `null` if they cancelled
    public static @Nullable String ask(@NotNull Project project, @NotNull String name, @Nullable String current) {
        return show(project, MetroBundle.message("baseline.accept.prompt", name), current);
    }

    /// Asks for the one reason of accepting several values, as [#ask] does for an element.
    public static @Nullable String askForSeveral(@NotNull Project project, int values, @Nullable String current) {
        return show(project, MetroBundle.message("baseline.accept.prompt.several", values), current);
    }

    private static @Nullable String show(Project project, @Nls String prompt, @Nullable String current) {
        return Messages.showInputDialog(project, prompt, MetroBundle.message("baseline.accept.title"), null, current,
                null);
    }

    /// The reason that the acceptances of all the metrics and elements share, to offer it again; `null` when they have
    /// none or differ.
    public static @Nullable String sharedBy(@NotNull Acceptances acceptances,
                                            @NotNull Collection<Acceptance.Key> keys) {
        String reason = null;
        for (final Acceptance.Key key : keys) {
            final Acceptance acceptance = acceptances.get(key);
            final String each = acceptance == null ? null : acceptance.reason();
            if (each == null || reason != null && !reason.equals(each)) {
                return null;
            }
            reason = each;
        }
        return reason;
    }
}
