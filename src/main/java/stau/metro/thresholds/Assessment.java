package stau.metro.thresholds;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The severity of a value, the limit it crosses (the most severe one) and every effective limit of its metric.
 */
public record Assessment(@NotNull Severity severity, @Nullable Limit crossed, @NotNull List<Limit> limits) {

    public static final Assessment NONE = new Assessment(Severity.NONE, null, List.of());
}
