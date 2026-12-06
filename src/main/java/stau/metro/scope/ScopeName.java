package stau.metro.scope;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ReadAction;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// The name of a scope as the tab of a run, the history, the exports and the CI command show it: the one the
/// platform gives ([AnalysisScope#getDisplayName()]), which does not say whether the test sources are included, with
/// a note for a scope that leaves them out. Runs with and without them are not of the same series ([ScopeKey]), and
/// their names tell them apart too.
public final class ScopeName {

    private ScopeName() {
    }

    /// The name of the scope, asked in a read action.
    public static @NotNull @Nls String of(@NotNull AnalysisScope scope) {
        return ReadAction.computeBlocking(() -> {
            // its name says it of the scope it is within
            if (scope instanceof ChangedFilesScope) {
                return scope.getDisplayName();
            }
            return withTestsNote(scope, scope.getDisplayName());
        });
    }

    /// The name, with the note that the scope leaves out the test sources if it does.
    static @NotNull @Nls String withTestsNote(@NotNull AnalysisScope scope, @NotNull @Nls String name) {
        return scope.isIncludeTestSource() ? name : MetroBundle.message("scope.without-tests", name);
    }
}
