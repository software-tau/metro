package stau.metro.ui.results;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.ExcludedTexts;
import stau.metro.run.MetricsRun;
import stau.metro.run.UnmeasuredLanguages;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.scope.ScopeName;
import stau.metro.settings.ProjectPageName;

/// Tells the runs with nothing to show, for whoever calculates one: such a run opens no tab, does not replace the
/// results of one, has nothing to compare and stays out of the history, where it would push out a run with values.
public final class NoResults {

    private NoResults() {
    }

    /// Why a run has nothing to show, or `null` when it has something: the profile blames itself only when no metric
    /// was calculated at all, a scope of changed files that listed none, or none to measure (only a `README.md`,
    /// say), says that nothing has changed, and any other scope without a file to measure (the resources, say) says so.
    /// Both say also that Kotlin files are not measured when the Kotlin plugin is disabled and there may be some
    /// ([UnmeasuredLanguages#mayLackKotlin]), and that the project excludes from the metrics the files there are
    /// ([MetricsRun#getExcludedFiles]). Each says what to do next. The balloons that show it read HTML, so the names go
    /// escaped.
    ///
    /// @param scope the scope the run measured; for a scope of changed files, the one with the files listed for the run
    public static @Nullable @Nls String reason(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                                               @NotNull AnalysisScope scope) {
        if (run.hasResults() && !isWithoutFiles(scope)) {
            return null;
        }
        final var calculated = run.getCalculatedMetrics();
        if (calculated != null && calculated.isEmpty()) {
            return MetroBundle.message("profile.has.no.enabled.metrics.hint",
                    MetroBundle.message("profile.has.no.enabled.metrics", nameOf(profile)));
        }
        if (run.getSourceFiles() == 0 && run.getExcludedFiles() > 0) {
            return MetroBundle.message("scope.excluded.hint", StringUtil.escapeXmlEntities(
                    ExcludedTexts.nothingLeft(scope, run.getExcludedFiles())), ProjectPageName.get());
        }
        if (scope instanceof ChangedFilesScope changed && (isWithoutFiles(changed) || run.getSourceFiles() == 0)) {
            final String reference = StringUtil.escapeXmlEntities(changed.getReference());
            return !isWithoutFiles(changed) && UnmeasuredLanguages.mayLackKotlin(run)
                    ? MetroBundle.message("scope.changed-files.nothing.without-kotlin", reference)
                    : MetroBundle.message("scope.changed-files.nothing.hint",
                            MetroBundle.message("scope.changed-files.nothing", reference));
        }
        // -1 when it is not known
        if (run.getSourceFiles() == 0) {
            return MetroBundle.message(UnmeasuredLanguages.mayLackKotlin(run)
                            ? "scope.no-sources.without-kotlin" : "scope.no-sources",
                    StringUtil.escapeXmlEntities(ScopeName.of(scope)));
        }
        return MetroBundle.message("profile.metrics.got.no.values.hint",
                MetroBundle.message("profile.metrics.got.no.values", nameOf(profile)));
    }

    private static String nameOf(MetricsProfile profile) {
        return StringUtil.escapeXmlEntities(profile.getName());
    }

    // A scope of changed files that listed none: the project measures as zero files, which is not worth a tab
    private static boolean isWithoutFiles(AnalysisScope scope) {
        return scope instanceof ChangedFilesScope changed && changed.getFiles().isEmpty();
    }
}
