package stau.metro.ui.results;

import com.intellij.ui.components.ActionLink;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.MetricsRun;
import stau.metro.settings.ExcludedCode;

import java.util.List;

/// Says above the tabs, in one line, that something is to be done about the code that the project excludes from the
/// metrics ([ExcludedCode]): that the list is another one since the run, beside the link that calculates again, or that
/// a text of the list excludes nothing, as it is not a path, beside the link to the list. The first one goes before, as
/// a new run judges the list again. How many files are left out is no notice: the Summary has it
/// ([SummaryPanel#showExcluded]).
final class ExcludedCodeNotice {

    private final NoticeStrip strip = new NoticeStrip();
    private final ActionLink listLink;
    private final ActionLink recalculateLink;

    /// @param showList    opens the list in the settings
    /// @param recalculate calculates the metrics of the view again
    ExcludedCodeNotice(@NotNull Runnable showList, @NotNull Runnable recalculate) {
        recalculateLink = strip.addLink(recalculate);
        listLink = strip.addLink(showList);
    }

    @NotNull NoticeStrip getComponent() {
        return strip;
    }

    /// Follows the results shown and the list of the project, in the language of the plugin.
    ///
    /// @param run the results shown, null without any
    /// @param now the list of the project now
    void refresh(@Nullable MetricsRun run, @NotNull ExcludedCode now) {
        final List<String> wrong = run == null ? List.of() : run.getExcludedCode().invalid();
        if (run != null && !now.equals(run.getExcludedCode())) {
            show(false, MetroBundle.message("results.excluded.changed"), recalculateLink,
                    MetroBundle.message("action.StauMetro.Recalculate.text"));
        } else if (!wrong.isEmpty()) {
            show(true, MetroBundle.message("results.excluded.invalid", String.join(", ", wrong)),
                    listLink, MetroBundle.message("results.excluded.show-list"));
        } else {
            strip.beSilent();
        }
    }

    private void show(boolean warning, @NotNull @Nls String said, @NotNull ActionLink link,
                      @NotNull @Nls String linkText) {
        link.setText(linkText);
        recalculateLink.setVisible(link == recalculateLink);
        listLink.setVisible(link == listLink);
        strip.say(warning, List.of(said));
    }

    // For tests: what it says, null when it has nothing to say
    @Nullable String text() {
        return strip.hasToSay() ? strip.lines().getFirst() : null;
    }

    // For tests: the link beside the text
    @NotNull ActionLink link() {
        return listLink.isVisible() ? listLink : recalculateLink;
    }
}
