package stau.metro.hotspots;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetricShortNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Severity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/// The Explanation of a row of the Summary as its cell shows it, beside the icon with the severity of the row:
/// `Weighted complexity 184 > 47 · CBO 21 > 20 · RFC 93 > warning 50`. A value has the word of its severity only when it
/// is not that of the icon. The row of a class that is there, or is that bad, because of a method starts with the value
/// of that method, as those of the class would not say why.
///
/// A cell without room for all shows as many whole parts as fit and an ellipsis: a number that is cut reads as another
/// one, and a value without its limit does not say what is wrong. [HotSpotTexts.Explanation] has the whole text, which
/// is the one that is copied, searched and read aloud.
public final class ShortExplanation {

    private static final String MORE = " …";

    /// A value beyond a threshold, or a count of what the row has inside, which is the same in both texts
    ///
    /// @param inWords     with the name of the metric in words
    /// @param abbreviated with its abbreviation
    private record Part(@Nls String inWords, @Nls String abbreviated) {

        private static Part of(@Nls String text) {
            return new Part(text, text);
        }
    }

    /// What a cell shows
    ///
    /// @param ofMethod whether it is the value of a method in the row of its class and the text has no room to say so
    public record Shown(@NotNull @Nls String text, boolean ofMethod) {
    }

    private final List<Part> parts = new ArrayList<>();
    // The position of the first value, the only one in words; 0 when there is none
    private final int named;
    // The first part without its acceptance, whose reason may be long
    private final Part first;
    // The least that says what is wrong: the first part by the abbreviation of its metric and with nothing else
    private final Shown shortest;

    private ShortExplanation(Severity icon, List<String> before, @Nullable HotSpot method, @Nullable HotSpot own,
                             List<String> after) {
        before.stream().map(Part::of).forEach(parts::add);
        named = method == null && own == null ? 0 : parts.size();
        if (method != null) {
            final Part value = valueOf(icon, method, method.mostExceeded(), true);
            parts.add(new Part(HotSpotTexts.inMethod(value.inWords()), HotSpotTexts.inMethod(value.abbreviated())));
        }
        if (own != null) {
            own.crossings().forEach(crossing -> parts.add(valueOf(icon, own, crossing, true)));
        }
        after.stream().map(Part::of).forEach(parts::add);

        final HotSpot placing = method != null ? method : own;
        if (named > 0 || placing == null) {
            first = parts.getFirst();
            shortest = new Shown(first.abbreviated(), false);
        } else {
            final Part value = valueOf(icon, placing, placing.mostExceeded(), false);
            first = method == null ? value : new Part(HotSpotTexts.inMethod(value.inWords()),
                    HotSpotTexts.inMethod(value.abbreviated()));
            shortest = new Shown(value.abbreviated(), method != null);
        }
    }

    private static Part valueOf(Severity icon, HotSpot hotSpot, Crossing crossing, boolean withAcceptance) {
        final String inWords = HotSpotTexts.crossingBeside(icon, crossing, MetricShortNames.of(crossing.metric()));
        final String abbreviated = HotSpotTexts.crossingBeside(icon, crossing, crossing.metric().getAbbreviation());
        return !withAcceptance ? new Part(inWords, abbreviated)
                : new Part(HotSpotTexts.withAcceptance(inWords, crossing, hotSpot.acceptanceOf(crossing)),
                HotSpotTexts.withAcceptance(abbreviated, crossing, hotSpot.acceptanceOf(crossing)));
    }

    /// @param entry the element of the row, with what it has inside
    /// @param shown the hot spot whose severity and excess the row shows: its own or one inside
    public static @NotNull ShortExplanation of(@NotNull HotSpotEntry entry, @NotNull HotSpot shown) {
        final HotSpot own = entry.hotSpot();
        return switch (entry) {
            case HotSpotGroup group -> new ShortExplanation(iconOf(own, shown), List.of(), methodThatPlaces(own, shown),
                    own, HotSpotTexts.countsOf(group));
            // The counts first, as in the whole text: they are what the row is there for
            case HotSpotSection section -> new ShortExplanation(iconOf(own, shown), HotSpotTexts.countsOf(section),
                    null, own, HotSpotTexts.modulesOf(section));
        };
    }

    /// @param method that of a row inside the one of its class
    public static @NotNull ShortExplanation of(@NotNull HotSpot method) {
        return new ShortExplanation(method.severity(), List.of(), null, method, List.of());
    }

    /// @return the method that the row of a class starts with, the one whose severity and excess it shows; null when it
    /// shows its own ones, or a severity worse than that of the method
    public static @Nullable HotSpot methodThatPlaces(@Nullable HotSpot own, @NotNull HotSpot shown) {
        return shown == own || own != null && shown.severity().compareTo(own.severity()) < 0 ? null : shown;
    }

    // The worst of both, which is the one that the row shows
    private static Severity iconOf(@Nullable HotSpot own, HotSpot shown) {
        return own != null && own.severity().compareTo(shown.severity()) > 0 ? own.severity() : shown.severity();
    }

    /// @param room    the width for the text
    /// @param widthOf gives the width of a text in the font of the cell
    /// @return the longest text that fits: the first metric in words while its value and its limit fit too, and then by
    /// its abbreviation. The shortest one, which the cell has to cut, when not even that one fits
    public @NotNull Shown fit(int room, @NotNull ToIntFunction<String> widthOf) {
        final Stream<Shown> whole = Stream.concat(
                IntStream.iterate(parts.size(), count -> count > named, count -> count - 1)
                        .mapToObj(count -> text(count, true)),
                IntStream.iterate(parts.size(), count -> count > 0, count -> count - 1)
                        .mapToObj(count -> text(count, false))).map(text -> new Shown(text, false));
        final Stream<Shown> less = Stream.of(new Shown(first.inWords() + MORE, false),
                new Shown(first.abbreviated() + MORE, false),
                new Shown(shortest.text() + MORE, shortest.ofMethod()), shortest);
        return Stream.concat(whole, less).filter(shown -> widthOf.applyAsInt(shown.text()) <= room)
                .findFirst().orElse(shortest);
    }

    /// @return all of it, which a cell with room enough shows
    public @NotNull @Nls String whole() {
        return text(parts.size(), true);
    }

    /// @return up to the first value, with its metric in words
    public @NotNull @Nls String upToFirstValue() {
        return text(named + 1, true);
    }

    /// @return the least that says what is wrong: `WMC 184 > 47`
    public @NotNull Shown shortest() {
        return shortest;
    }

    /// @return the same and, when it is not all, that there is more: `WMC 184 > 47 …`
    public @NotNull @Nls String shortestCut() {
        return parts.size() > 1 ? shortest.text() + MORE : shortest.text();
    }

    private @Nls String text(int count, boolean inWords) {
        final String text = IntStream.range(0, count)
                .mapToObj(i -> inWords && i == named ? parts.get(i).inWords() : parts.get(i).abbreviated())
                .reduce((start, part) -> MetroBundle.message("summary.joined", start, part)).orElse("");
        return count < parts.size() ? text + MORE : text;
    }
}
