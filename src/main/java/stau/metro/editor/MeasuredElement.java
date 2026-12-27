package stau.metro.editor;

import com.intellij.openapi.util.TextRange;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.Crossing;
import stau.metro.thresholds.Severity;

import javax.swing.Icon;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/// A class, an interface or a method of a file with its values as the code is now ([FileMetrics]). It holds no PSI: the
/// element is found again by its key.
///
/// @param level          the level of its row in the results
/// @param key            the key of its row there: `p.Shop.sell(int)`
/// @param name           its short name: `sell(int)`
/// @param initialization whether it is the initialization of a Kotlin class, which is measured as a method
/// @param ofFile         whether it is the class that Java sees in a Kotlin file for the functions and the properties
///                       at its top (`UtilKt`), which has no declaration of its own
/// @param owner          the class or interface it is in, or `null` for one at the top of the file
/// @param icon           the icon that the IDE gives it, or `null`
/// @param offset         where its name is in the file; for the class of a file, the beginning
/// @param range          the text of the whole element; for the class of a file, all of it
/// @param code           the parts of the range that are its code: all of it but for the class of a file, which has
///                       only what is at the top of the file and not the classes declared there
/// @param values         a value for each metric that has one: those that the profile judges, in the order of
///                       [LocalMetrics#IDS], and then the others if they were asked for
public record MeasuredElement(@NotNull MetricLevel level, @NotNull String key, @NotNull @Nls String name,
                              boolean initialization, boolean ofFile, @Nullable MeasuredElement owner,
                              @Nullable Icon icon, int offset, @NotNull TextRange range,
                              @NotNull List<TextRange> code, @NotNull List<LiveValue> values) {

    /// By the worst value beyond a threshold that is not accepted; the elements without one go last, and are equal, so
    /// that a sort keeps their order.
    public static final Comparator<MeasuredElement> WORST_FIRST =
            Comparator.comparing(MeasuredElement::worst, Comparator.nullsLast(Crossing.WORST_FIRST));

    private static final Comparator<LiveValue> WORST_VALUE_FIRST =
            Comparator.comparing(LiveValue::crossing, Comparator.nullsLast(Crossing.WORST_FIRST));

    /// The values beyond a threshold that the project has not accepted, the worst first.
    public @NotNull List<LiveValue> beyond() {
        return values.stream().filter(LiveValue::isBeyond).sorted(WORST_VALUE_FIRST).toList();
    }

    /// The values beyond a threshold that the project has accepted, the worst first.
    public @NotNull List<LiveValue> accepted() {
        return values.stream().filter(LiveValue::accepted).sorted(WORST_VALUE_FIRST).toList();
    }

    /// All its values: those that [#beyond] has, in its order, and then the others in their own.
    public @NotNull List<LiveValue> worstFirst() {
        return Stream.concat(beyond().stream(), values.stream().filter(value -> !value.isBeyond())).toList();
    }

    private @Nullable Crossing worst() {
        final List<LiveValue> beyond = beyond();
        return beyond.isEmpty() ? null : beyond.getFirst().crossing();
    }

    /// The severity of its worst value, leaving aside the accepted ones; [Severity#NONE] if the profile judges none.
    public @NotNull Severity severity() {
        Severity worst = Severity.NONE;
        for (final LiveValue value : values) {
            final Severity each = value.accepted() ? Severity.OK : value.assessment().severity();
            worst = each.compareTo(worst) > 0 ? each : worst;
        }
        return worst;
    }

    /// Its name without the parameters: `sell`.
    public @NotNull @Nls String shortName() {
        final int parameters = name.indexOf('(');
        return parameters < 0 ? name : name.substring(0, parameters);
    }

    /// Whether both are the same element, perhaps in two versions of the file with other values.
    public boolean isSameAs(@Nullable MeasuredElement other) {
        return other != null && level == other.level && key.equals(other.key);
    }

    /// Whether the offset of the file is in its code.
    public boolean contains(int offset) {
        return code.stream().anyMatch(part -> part.containsOffset(offset));
    }

    /// Its code in the text of the file.
    public @NotNull String codeIn(@NotNull String text) {
        return code.stream().map(part -> part.substring(text)).collect(Collectors.joining("\n"));
    }

    /// How many classes and interfaces it is in.
    public int depth() {
        return owner == null ? 0 : owner.depth() + 1;
    }
}
