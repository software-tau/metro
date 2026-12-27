package stau.metro.ai;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;

import java.util.List;

/// What a prompt asks an assistant to improve ([AssistantPrompt]): an element with its code and its values beyond a
/// threshold. It holds no PSI.
public final class PromptSubject {

    private final MetricLevel level;
    private final String element;
    private final ElementSource source;
    private final List<PromptValue> values;
    private final boolean outdated;

    PromptSubject(@NotNull MetricLevel level, @NonNls @NotNull String element, @NotNull ElementSource source,
                  @NotNull List<PromptValue> values, boolean outdated) {
        this.level = level;
        this.element = element;
        this.source = source;
        this.values = List.copyOf(values);
        this.outdated = outdated;
    }

    /// Whether the elements of the level have a code of their own to improve: not a package nor a module, which are
    /// many files.
    public static boolean hasCode(@NotNull MetricLevel level) {
        return level == MetricLevel.METHOD || level == MetricLevel.CLASS || level == MetricLevel.INTERFACE;
    }

    /// Reads the code of an element, in a read action and off the EDT.
    ///
    /// @param level       one with code ([#hasCode])
    /// @param element     the key of the element in the results: `p.Shop.sell(int)`
    /// @param declaration the element
    /// @param values      its values beyond a threshold, the worst first; at least one
    /// @param outdated    whether the code has changed after the values were measured
    /// @return `null` if the element is in no file
    public static @Nullable PromptSubject of(@NotNull MetricLevel level, @NonNls @NotNull String element,
                                             @NotNull PsiElement declaration, @NotNull List<PromptValue> values,
                                             boolean outdated) {
        final ElementSource source = ElementSource.of(declaration);
        return source == null ? null : new PromptSubject(level, element, source,
                values.stream().map(value -> value.withAddedUp(AddedUp.linesOf(declaration, value))).toList(),
                outdated);
    }

    @NotNull MetricLevel level() {
        return level;
    }

    @NonNls @NotNull String element() {
        return element;
    }

    @NotNull ElementSource source() {
        return source;
    }

    @NotNull List<PromptValue> values() {
        return values;
    }

    boolean isOutdated() {
        return outdated;
    }
}
