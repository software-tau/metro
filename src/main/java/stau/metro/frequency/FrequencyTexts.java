package stau.metro.frequency;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.i18n.StauLocale;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;

/// Texts of the commits and the priority of the hot spots, in the Summary and in the HTML report.
public final class FrequencyTexts {

    private FrequencyTexts() {
    }

    /// The commits of a hot spot, empty when they were not counted.
    public static @NotNull @Nls String commits(@Nullable Integer commits) {
        return commits == null ? "" : NumberTexts.formatCount(commits);
    }

    /// The priority with up to two decimals, "∞" for an infinite one, empty when there is none.
    public static @NotNull @Nls String priority(@Nullable Double priority) {
        if (priority == null) {
            return "";
        }
        return Double.isInfinite(priority) ? MetroBundle.message("summary.infinity")
                : NumberTexts.format(priority, false);
    }

    /// What the commits are, those of the whole file, and since when; null when none were counted.
    public static @Nullable @Nls String commitsMeaning(@NotNull ChangeFrequency frequency) {
        final LocalDate since = frequency.since();
        return since == null ? null : MetroBundle.message("summary.commits.meaning", day(since));
    }

    /// The day that the commits are counted from, in the language of the plugin.
    public static @NotNull @Nls String day(@NotNull LocalDate since) {
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(StauLocale.current()).format(since);
    }

    /// "Excess × commits: +150% × 12", or "3 × 12" with the plain excess over a threshold of 0; null when the commits of
    /// the hot spot were not counted.
    public static @Nullable @Nls String priorityOf(@NotNull HotSpot hotSpot, @NotNull ChangeFrequency frequency) {
        final Integer commits = frequency.commitsOf(hotSpot);
        if (commits == null) {
            return null;
        }
        final Crossing worst = hotSpot.mostExceeded();
        return MetroBundle.message("summary.priority.values", worst.isRelative() ? HotSpotTexts.excess(worst)
                : priority(worst.excess()), commits(commits));
    }
}
