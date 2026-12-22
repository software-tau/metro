package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.scope.ChangedFilesScope;

/// Tells the runs with nothing to show, for whoever calculates one: such a run opens no tab, does not replace the
/// results of one, has nothing to compare and stays out of the history, where it would push out a run with values.
public final class NoResults {

    private NoResults() {
    }

    /// Why a run has nothing to show, or `null` when it has something: the profile blames itself only when no metric
    /// was calculated at all, and a scope of changed files that listed none, or none to measure (only a `README.md`,
    /// say), says that nothing has changed.
    ///
    /// @param scope the scope the run measured; for a scope of changed files, the one with the files listed for the run
    public static @Nullable @Nls String reason(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                               @NotNull AnalysisScope scope) {
        if (run.hasResults() && !isWithoutFiles(scope)) {
            return null;
        }
        final var calculated = run.getCalculatedMetrics();
        if (calculated != null && calculated.isEmpty()) {
            return MetroBundle.message("profile.has.no.enabled.metrics", profile.getName());
        }
        return scope instanceof ChangedFilesScope changed && (isWithoutFiles(changed) || run.getSourceFiles() == 0)
                ? MetroBundle.message("scope.changed-files.nothing", changed.getReference())
                : MetroBundle.message("profile.metrics.got.no.values", profile.getName());
    }

    // A scope of changed files that listed none: the project measures as zero files, which is not worth a tab
    private static boolean isWithoutFiles(AnalysisScope scope) {
        return scope instanceof ChangedFilesScope changed && changed.getFiles().isEmpty();
    }
}
