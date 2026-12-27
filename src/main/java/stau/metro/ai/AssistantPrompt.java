package stau.metro.ai;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.help.ThresholdTexts;
import stau.metro.i18n.MetricValueFormat;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.RowKeys;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/// The text that asks an assistant to improve an element, in Markdown and in the language of the plugin: what to do,
/// where the code is, the values beyond a threshold with what each one measures, the code, what to respect and how to
/// check the result. The same subject gives the same text.
///
/// It has nothing of the user nor of the computer, and no code but that of the element.
final class AssistantPrompt {

    private final PromptSubject subject;
    private final boolean withTools;
    private final List<String> blocks = new ArrayList<>();

    private AssistantPrompt(PromptSubject subject, boolean withTools) {
        this.subject = subject;
        this.withTools = withTools;
    }

    /// @param withTools whether the IDE has the tools of [AssistantTools], for the assistant to check its result with
    static @NotNull @Nls String of(@NotNull PromptSubject subject, boolean withTools) {
        return new AssistantPrompt(subject, withTools).text();
    }

    private @Nls String text() {
        final ElementSource source = subject.source();
        blocks.add(goal());
        blocks.add(place(source));
        blocks.add(values());
        if (subject.isOutdated()) {
            blocks.add(MetroBundle.message("ai.prompt.outdated"));
        }
        if (source.cut()) {
            blocks.add(MetroBundle.message("ai.prompt.cut", line(source.codeEnd()), line(source.endLine())));
        }
        blocks.add(MarkdownCode.block(source.language(), source.code()));
        blocks.add(conditions());
        blocks.add(check());
        return String.join("\n\n", blocks) + '\n';
    }

    private @Nls String goal() {
        return MetroBundle.message(switch (subject.level()) {
            case METHOD -> "ai.prompt.goal.method";
            case INTERFACE -> "ai.prompt.goal.interface";
            default -> "ai.prompt.goal.class";
        }, MarkdownCode.span(RowKeys.plain(subject.element())));
    }

    private static @Nls String place(ElementSource source) {
        final String path = MarkdownCode.span(source.path());
        return source.startLine() == source.endLine()
                ? MetroBundle.message("ai.prompt.place.line", path, line(source.startLine()))
                : MetroBundle.message("ai.prompt.place", path, line(source.startLine()), line(source.endLine()));
    }

    // Without the separator of the thousands that a number of the message would have
    private static String line(int number) {
        return Integer.toString(number);
    }

    private @Nls String values() {
        final List<String> lines = new ArrayList<>();
        lines.add(MetroBundle.message("ai.prompt.values"));
        for (final PromptValue value : subject.values()) {
            lines.add("- " + value(value));
            if (!value.addedUp().isEmpty()) {
                lines.add("  " + MetroBundle.message("ai.prompt.added.up"));
                value.addedUp().forEach(part -> lines.add("  - " + part));
            }
        }
        return String.join("\n", lines);
    }

    private static @Nls String value(PromptValue value) {
        final Metric metric = value.metric();
        final String limits = value.limits().stream().map(limit -> ThresholdTexts.limit(metric, limit))
                .collect(Collectors.joining(", "));
        final String shown = MetroBundle.message("ai.prompt.value", metric.getDisplayName(),
                MetricValueFormat.format(metric, value.value()), limits);
        final String summary = summary(metric);
        return summary == null ? shown : shown + ' ' + summary;
    }

    private static @Nullable @Nls String summary(Metric metric) {
        final MetricConcept concept = MetricCatalog.getInstance().conceptFor(metric.getId());
        final String summary = concept == null ? null : concept.summary();
        return summary == null ? null : MetricHelpRenderer.plainText(summary);
    }

    private @Nls String conditions() {
        return String.join("\n", MetroBundle.message("ai.prompt.conditions"),
                "- " + MetroBundle.message("ai.prompt.condition.behavior"),
                "- " + MetroBundle.message(subject.level() == MetricLevel.METHOD
                        ? "ai.prompt.condition.extract.methods" : "ai.prompt.condition.extract.types"),
                "- " + MetroBundle.message("ai.prompt.condition.tests"));
    }

    // The tool measures a file: the values that take the whole project are asked for in any case
    private @Nls String check() {
        final List<PromptValue> withTool =
                subject.values().stream().filter(value -> withTools && value.ofFile()).toList();
        final List<PromptValue> others =
                subject.values().stream().filter(value -> !withTool.contains(value)).toList();
        if (withTool.isEmpty()) {
            return MetroBundle.message("ai.prompt.check", names(others));
        }
        final String check = MetroBundle.message("ai.prompt.check.tool", names(withTool),
                MarkdownCode.span(AssistantTools.FILE_METRICS));
        return others.isEmpty() ? check
                : check + ' ' + MetroBundle.message("ai.prompt.check.project", names(others));
    }

    private static String names(List<PromptValue> values) {
        return values.stream().map(value -> value.metric().getDisplayName()).collect(Collectors.joining(", "));
    }
}
