package stau.metro.catalog;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetricHelpBundle;

import java.util.Locale;

/**
 * Whether higher values of a metric are worse, better, or neither.
 */
public enum Direction {
    HIGHER_IS_WORSE, HIGHER_IS_BETTER, NEUTRAL;

    public @NotNull @NonNls String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public @NotNull @Nls String displayName() {
        final String name = MetricHelpBundle.find("direction." + key());
        return name != null ? name : key();
    }
}
