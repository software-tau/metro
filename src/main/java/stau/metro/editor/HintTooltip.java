package stau.metro.editor;

import com.intellij.openapi.util.text.HtmlBuilder;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.ui.ColorUtil;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.breakdown.MetricBreakdown;
import stau.metro.core.Metric;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.thresholds.Assessment;

import java.util.List;
import java.util.stream.Collectors;

/// The tooltip of a hint, as the HTML that the platform reads. The values beyond a threshold go first, each with what its
/// metric measures; then the others in one quiet line, and at the end, quiet too, whose thresholds they are and what a
/// click does ([HintMouseListener]). When none is beyond a threshold, each value says how far it may go.
///
/// The platform takes only this text: the place of the tooltip, over the hint, is its own.
final class HintTooltip {

    private static final int GAP = 4;

    private HintTooltip() {
    }

    /// The value of a metric for the element of the hint.
    record Part(@NotNull Metric metric, double value, @NotNull Assessment assessment) {

        boolean isBeyond() {
            return assessment.crossed() != null;
        }
    }

    /// @param profileName the profile whose thresholds judge the values, or `null` if there is none
    static @NotNull @Nls String html(@NotNull List<Part> parts, @Nullable String profileName) {
        final List<Part> beyond = parts.stream().filter(Part::isBeyond).toList();
        final List<Part> others = parts.stream().filter(part -> !part.isBeyond()).toList();
        final HtmlBuilder html = new HtmlBuilder();
        for (final Part part : beyond) {
            final String summary = EditorTexts.summary(part.metric());
            html.append(paragraph(sentence(part)));
            if (summary != null) {
                html.append(HtmlChunk.div().addText(summary));
            }
        }
        if (beyond.isEmpty()) {
            others.forEach(part -> html.append(HtmlChunk.div().child(sentence(part))));
        } else if (!others.isEmpty()) {
            html.append(paragraph(quiet(others.stream().map(HintTooltip::nameAndValue)
                    .collect(Collectors.joining(EditorTexts.separator())))));
        }
        html.append(paragraph(quiet(profileName == null ? MetroBundle.message("editor.hint.tooltip.no-profile")
                : MetroBundle.message("editor.hint.tooltip.profile", profileName))));
        final boolean breakdown = parts.stream().anyMatch(part -> MetricBreakdown.supports(part.metric()));
        html.append(HtmlChunk.div().child(quiet(MetroBundle.message(
                breakdown ? "editor.hint.tooltip.breakdown" : "editor.hint.tooltip.explain"))));
        return html.wrapWith("html").toString();
    }

    private static HtmlChunk paragraph(HtmlChunk content) {
        final @NonNls String gap = "margin-top: " + JBUI.scale(GAP) + "px";
        return HtmlChunk.div(gap).child(content);
    }

    // The color is that of the theme of now; after a change of theme it is still between the text and the background
    private static HtmlChunk quiet(@Nls String text) {
        final @NonNls String color = "color: " + ColorUtil.toHtmlColor(JBUI.CurrentTheme.Tooltip.shortcutForeground());
        return HtmlChunk.span(color).addText(text);
    }

    // "▲ Cyclomatic Complexity (v(G)) 12: beyond the warning threshold (> 10)", up to the value in bold
    private static HtmlChunk sentence(Part part) {
        final String said = ThresholdTexts.valueSentence(part.metric(), part.value(), part.assessment());
        final String value = shown(part);
        final String name = MetricHelpRenderer.nameWithAbbreviation(part.metric());
        // in both languages the sentence begins with the value
        final int bold = said.startsWith(value) ? value.length() : 0;
        final String fact = MetroBundle.message("editor.hint.tooltip.value", name, said.substring(0, bold));
        return HtmlChunk.span().child(HtmlChunk.text(EditorTexts.marked(fact, part.assessment())).bold())
                .addText(said.substring(bold));
    }

    private static @Nls String nameAndValue(Part part) {
        return MetroBundle.message("editor.hint.tooltip.value", part.metric().getDisplayName(), shown(part));
    }

    private static @Nls String shown(Part part) {
        return MetricValueFormat.formatInText(part.metric(), part.value());
    }
}
