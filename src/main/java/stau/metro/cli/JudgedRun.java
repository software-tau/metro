package stau.metro.cli;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.export.MarkdownSummaryExporter;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

import java.util.Locale;

/// A run of the headless command as its outputs are written from it: the run, the profile and the acceptances it was
/// judged with, the options of the command, and what the Summary ([HotSpotReport]) and the [QualityGate] made of it.
///
/// @param baseline the snapshot the run was compared with, or `null`
/// @param report   the hot spots of the run, compared with the baseline, as the command reports them
/// @param verdict  the values that fail, with the same baseline, acceptances and options
public record JudgedRun(@NotNull MetricsRun run, @Nullable MetricsRun baseline, @NotNull MetricsProfile profile,
                        @NotNull Acceptances acceptances, @NotNull CommandOptions options,
                        @NotNull HotSpotReport report, @NotNull QualityGate.Verdict verdict) {

    /// What was measured, in English for the Markdown summary: the scope as the command line gave it (the command
    /// always measures the test sources), and the English name of an included profile, as the name the run keeps is in
    /// the language of the plugin.
    @NotNull MarkdownSummaryExporter.Origin origin() {
        final String prebuilt = profile.getPrebuiltId();
        return new MarkdownSummaryExporter.Origin(options.scope().argument(), options.changedSince(),
                prebuilt == null ? profile.getName() : PrebuiltMetricProfile.nameFor(prebuilt, Locale.ENGLISH));
    }

    /// Whether some value fails and another version of the plugin took the acceptances of the project
    /// ([Acceptances#isOfOtherVersion]): it may fail only for that, although the code has not changed.
    boolean failsWithBaselineOfOtherVersion() {
        return !verdict.failures().isEmpty() && acceptances.isOfOtherVersion();
    }

    /// The verdict as the Markdown summary takes it: the failing values listed at most are those the command lists,
    /// and with `--update-baseline` whether the baseline of the project was updated, as [HeadlessRun] decides it.
    @NotNull MarkdownSummaryExporter.Gate gate() {
        final MarkdownSummaryExporter.BaselineUpdate update = !options.updateBaseline()
                ? MarkdownSummaryExporter.BaselineUpdate.NOT_ASKED
                : HeadlessRun.updatesBaseline(options, run) ? MarkdownSummaryExporter.BaselineUpdate.UPDATED
                : MarkdownSummaryExporter.BaselineUpdate.NOT_UPDATED;
        return new MarkdownSummaryExporter.Gate(verdict.failures(), HeadlessRun.MAX_LISTED, verdict.accepted(),
                verdict.notCompared(), options.failOnWarnings(), options.failOnIncomplete(), update,
                failsWithBaselineOfOtherVersion()
                        ? new MarkdownSummaryExporter.OtherVersion(acceptances.getPluginVersion()) : null);
    }
}
