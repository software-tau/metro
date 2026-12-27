package stau.metro.ui.results;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/// The notices of a view of the results, first the ones that matter most. Of those that have something to say only the
/// first one is shown: at the usual height of the tool window two of them left a single row of results. A link at its end
/// says how many others there are and shows them all, or hides them again.
final class NoticeStack {

    private record Entry(@NotNull NoticeStrip strip, @NotNull BooleanSupplier inSight) {
    }

    private final List<Entry> entries = new ArrayList<>();
    private boolean allShown = false;

    void add(@NotNull NoticeStrip strip) {
        add(strip, () -> true);
    }

    /// @param inSight whether the strip is where the user looks now, as in the selected tab; otherwise it does not count
    void add(@NotNull NoticeStrip strip, @NotNull BooleanSupplier inSight) {
        entries.add(new Entry(strip, inSight));
        strip.setStack(this);
        arrange();
    }

    void toggle() {
        allShown = !allShown;
        arrange();
    }

    /// Shows what there is to show now: after a notice changes what it says, or comes to the sight.
    void arrange() {
        final List<NoticeStrip> said = entries.stream()
                .filter(entry -> entry.strip().hasToSay() && entry.inSight().getAsBoolean()).map(Entry::strip).toList();
        allShown = allShown && said.size() > 1;
        for (final Entry entry : entries) {
            final NoticeStrip strip = entry.strip();
            final int place = said.indexOf(strip);
            strip.setVisible(place == 0 || place > 0 && allShown);
            strip.showOthers(place == 0 ? said.subList(1, said.size()) : List.of(), allShown);
        }
    }
}
