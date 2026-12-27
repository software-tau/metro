package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.scope.ScopeName;

/// Says that there is nothing to measure because the project excludes from the metrics the code there is
/// ([stau.metro.settings.ExcludedCode]), as the IDE and the CI command say it. In plain text.
public final class ExcludedTexts {

    private ExcludedTexts() {
    }

    /// @param scope the scope, or the one of its changed files
    /// @param files how many source files of it the project excludes ([TraversedFiles#countExcluded])
    public static @NotNull @Nls String nothingLeft(@NotNull AnalysisScope scope, int files) {
        return scope instanceof ChangedFilesScope changed
                ? MetroBundle.message("scope.excluded.changed-files", changed.getReference(),
                NumberTexts.formatCount(files))
                : MetroBundle.message("scope.excluded", ScopeName.of(scope), NumberTexts.formatCount(files));
    }
}
