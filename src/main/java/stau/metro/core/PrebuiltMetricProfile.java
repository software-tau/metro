package stau.metro.core;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetricHelpBundle;

import java.util.*;

/// A ready-made set of metrics that a provider offers as a profile (see [MetricProvider#getPrebuiltProfiles()]),
/// so that a user can start from a meaningful selection. It holds only the id of the profile and the ids of its
/// metrics; the user-facing name and question come from `MetricHelpBundle`.
///
/// A provider builds it and then it is only read, though a provider may build a new instance on every call; it is
/// not thread-safe while being built.
public class PrebuiltMetricProfile {

    public static final @NonNls String QUICK_HEALTH_CHECK = "quick-health-check";

    /// The order of the prebuilt profiles in the profile selector: from a first overview to the specialised
    /// families. A profile not in the list goes after all of them.
    public static final List<String> DISPLAY_ORDER = List.of(QUICK_HEALTH_CHECK, "complexity", "lines-of-code",
            "dependencies", "junit-testing", "javadoc-coverage", "martin-packaging", "chidamber-kemerer",
            "design-smells", "exception-handling", "mood", "kotlin-idioms", "class-count", "file-count");

    private final String id;
    private final Set<String> metricIds = new HashSet<>();

    /// @param id the stable id of the profile; it names the keys `profile.<id>.name` and `profile.<id>.question` in
    ///           `MetricHelpBundle`
    public PrebuiltMetricProfile(@NotNull @NonNls String id) {
        this.id = id;
    }

    /// A profile with the given metrics.
    ///
    /// @param id      the stable id of the profile, as in [#PrebuiltMetricProfile(String)]
    /// @param metrics the metrics that the same provider returns from [MetricProvider#getMetrics()]
    /// @throws AssertionError if a metric is repeated (see [#addMetric(String)])
    public static @NotNull PrebuiltMetricProfile of(@NotNull @NonNls String id, @NotNull Metric... metrics) {
        final PrebuiltMetricProfile profile = new PrebuiltMetricProfile(id);
        for (final Metric metric : metrics) {
            profile.addMetric(metric.getId());
        }
        return profile;
    }

    /// Adds a metric to the profile.
    ///
    /// @param metricId the id of a metric that the same provider returns from [MetricProvider#getMetrics()]
    /// @throws AssertionError if the profile already has it (always, not only with assertions enabled)
    public void addMetric(@NotNull @NonNls String metricId) {
        if (!metricIds.add(metricId)) {
            throw new AssertionError("Profile already contains '" + metricId + '\'');
        }
    }

    /// The stable id of the profile. Profiles with the same id from several providers are merged into one.
    public @NotNull @NonNls String getId() {
        return id;
    }

    /// The name of the profile in the language of the plugin: the id itself if the bundle has no name for it.
    public @NotNull @Nls String getProfileName() {
        return nameFor(id);
    }

    public static @NotNull @Nls String nameFor(@NotNull @NonNls String id) {
        final String name = MetricHelpBundle.find("profile." + id + ".name");
        return name != null ? name : id;
    }

    /// The name of the profile in the given language, whatever the language of the plugin: the id itself if the
    /// bundle has no name for it.
    public static @NotNull @Nls String nameFor(@NotNull @NonNls String id, @NotNull Locale locale) {
        final String name = MetricHelpBundle.find("profile." + id + ".name", locale);
        return name != null ? name : id;
    }

    /// The position of the profile in [#DISPLAY_ORDER], or the size of the list for an unknown id or `null`.
    public static int displayRank(@Nullable String id) {
        final int index = id == null ? -1 : DISPLAY_ORDER.indexOf(id);
        return index < 0 ? DISPLAY_ORDER.size() : index;
    }

    /// The question the profile answers, in the language of the plugin, or `null` if it has none.
    public static @Nullable @Nls String questionFor(@NotNull @NonNls String id) {
        return MetricHelpBundle.find("profile." + id + ".question");
    }

    /// The ids of the metrics added so far, as an unmodifiable view with no defined order.
    public Set<String> getMetricIds() {
        return Collections.unmodifiableSet(metricIds);
    }
}
