package stau.metro.catalog;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetricHelpBundle;

import java.util.Locale;

/**
 * The quality aspect a metric concept belongs to; the "what question does it answer" view of the metrics.
 */
public enum QualityAspect {
    SIZE, COMPLEXITY, COUPLING, COHESION, INHERITANCE, ENCAPSULATION, DOCUMENTATION, TESTING, PACKAGE_DESIGN;

    /**
     * @return the key of this aspect in MetricHelpBundle ({@code aspect.<key>.name}), e.g. {@code package_design}
     */
    public @NotNull @NonNls String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public @NotNull @Nls String displayName() {
        final String name = MetricHelpBundle.find("aspect." + key() + ".name");
        return name != null ? name : key();
    }

    public @NotNull @Nls String description() {
        final String description = MetricHelpBundle.find("aspect." + key() + ".description");
        return description != null ? description : "";
    }
}
