package stau.metro.editor;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProjectProfiles;
import stau.metro.profile.Side;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/// The thresholds of one profile as the editor reads them: a snapshot taken for one pass of the hints or of the
/// inspection, so that the profile is read once and its limits are resolved ([ThresholdResolver]) once per metric.
///
/// A profile is named by a key, as the options of the inspection store it: [#LAST_USED] (the empty string) for the
/// profile selected last, `prebuilt:<id>` for a prebuilt profile, `project:<name>` for a project profile of the project
/// of the file, or the name of an IDE profile (which cannot hold a `:`). A key that names no profile any more falls
/// back to the last used one.
///
/// Calculating once with a profile that has nothing for the editor, such as the one of the dependencies, does not
/// leave the editor without thresholds: the last used profile stands for the Quick health check while it enables no
/// metric that the editor calculates with a threshold. A profile named by its key is used as it is.
///
/// The hints and the inspection judge with the same profile, that of the options of the inspection ([#ofInspection]).
final class ProfileLimits {

    /// The key of the last used profile, the one Calculate Metrics selected last.
    static final @NonNls String LAST_USED = "";

    private static final @NonNls String PREBUILT_PREFIX = "prebuilt:";
    private static final @NonNls String PROJECT_PREFIX = "project:";

    private final @Nullable MetricsProfile profile;
    // of the metrics that the profile has, on or off, by their ids
    private final Map<String, List<Limit>> thresholds = new ConcurrentHashMap<>();

    private ProfileLimits(@Nullable MetricsProfile profile) {
        this.profile = profile;
    }

    /// The thresholds of the profile the key names, or of the last used profile if it names none.
    static @NotNull ProfileLimits of(@NotNull String key) {
        return of(key, null);
    }

    /// The thresholds of the profile the key names in the project, or of the last used profile there if it names
    /// none.
    static @NotNull ProfileLimits of(@NotNull String key, @Nullable Project project) {
        return new ProfileLimits(find(key, project));
    }

    /// The thresholds that the inspection judges the file with, for the hints to judge it with the same: those of the
    /// profile of its options in the current inspection profile of the project, also while it is switched off there.
    static @NotNull ProfileLimits ofInspection(@NotNull PsiFile file) {
        return of(ThresholdInspection.profileKey(file), file.getProject());
    }

    /// The thresholds of the profile.
    static @NotNull ProfileLimits of(@Nullable MetricsProfile profile) {
        return new ProfileLimits(profile);
    }

    /// The profile the key names, or the last used one if it names none; `null` only if there are no profiles.
    static @Nullable MetricsProfile find(@NotNull String key) {
        return find(key, null);
    }

    /// The profile the key names in the project, or the last used one there if it names none; `null` only if there
    /// are no profiles. Without a project, the key of a project profile names none.
    static @Nullable MetricsProfile find(@NotNull String key, @Nullable Project project) {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        MetricsProfile found = null;
        if (key.startsWith(PREBUILT_PREFIX)) {
            found = repository.getPrebuiltProfile(key.substring(PREBUILT_PREFIX.length()));
        } else if (key.startsWith(PROJECT_PREFIX)) {
            found = ProjectProfiles.isAvailable(project)
                    ? ProjectProfiles.getInstance(project).getProfile(key.substring(PROJECT_PREFIX.length()))
                    : null;
        } else if (!key.equals(LAST_USED)) {
            found = repository.getProfileByName(key);
        }
        return found != null ? found : lastUsed(repository, project);
    }

    // The selected profile, or the Quick health check if the inspection would check nothing with it
    private static @Nullable MetricsProfile lastUsed(@NotNull MetricsProfileRepository repository,
                                                     @Nullable Project project) {
        final MetricsProfile selected = repository.getSelectedProfile(project);
        if (selected == null || !of(selected).enabledLocalMetricsWithLimits().isEmpty()) {
            return selected;
        }
        final MetricsProfile quick = repository.getPrebuiltProfile(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        return quick != null ? quick : selected;
    }

    /// The key that names the profile.
    static @NotNull String keyOf(@NotNull MetricsProfile profile) {
        return switch (profile.getOrigin()) {
            case PREBUILT -> PREBUILT_PREFIX + profile.getPrebuiltId();
            case PROJECT -> PROJECT_PREFIX + profile.getName();
            case IDE -> profile.getName();
        };
    }

    /// The name of the profile, in the language of the plugin for a prebuilt one; `null` if there is no profile.
    @Nullable String profileName() {
        return profile == null ? null : profile.getName();
    }

    /// The metric as the profile has it, for its help to give the thresholds in force; with its reference thresholds if
    /// the profile does not have it.
    @NotNull MetricInstance instance(@NotNull Metric metric) {
        final MetricInstance instance = profile == null ? null : profile.getMetricInstance(metric);
        return instance != null ? instance : new MetricInstance(metric);
    }

    /// The effective limits of the metric in the profile; none if the profile does not have the metric or has it switched
    /// off: a run does not judge with it, and neither does the editor.
    @NotNull List<Limit> limits(@NotNull Metric metric) {
        return isEnabled(metric) ? thresholds(metric) : List.of();
    }

    private boolean isEnabled(Metric metric) {
        final MetricInstance instance = profile == null ? null : profile.getMetricInstance(metric.getId());
        return instance != null && instance.isEnabled();
    }

    private List<Limit> thresholds(Metric metric) {
        return thresholds.computeIfAbsent(metric.getId(), id -> {
            final MetricInstance instance = profile == null ? null : profile.getMetricInstance(id);
            return instance == null ? List.of() : ThresholdResolver.effectiveLimits(instance);
        });
    }

    /// How the value compares with the limits of the metric in the profile.
    @NotNull Assessment assess(@NotNull Metric metric, double value) {
        return ThresholdResolver.assess(limits(metric), value);
    }

    /// Whether the value is far from every limit of the metric in the profile: under half of a limit above, over twice
    /// a limit below. A value of a metric without limits is not: there is nothing to be far from. The limits of a metric
    /// that the profile has switched off count here, as they still tell a trivial value from one that is not.
    boolean isFar(@NotNull Metric metric, double value) {
        final List<Limit> of = thresholds(metric);
        return !of.isEmpty() && of.stream().allMatch(limit -> limit.side() == Side.ABOVE
                ? value < limit.value() / 2 : value > limit.value() * 2);
    }

    /// The [LocalMetrics] that the profile enables and that have some limit in it, in the order of [LocalMetrics#IDS]:
    /// what the inspection checks.
    @NotNull List<Metric> enabledLocalMetricsWithLimits() {
        final List<Metric> metrics = new ArrayList<>();
        if (profile == null) {
            return metrics;
        }
        for (final String id : LocalMetrics.IDS) {
            final MetricInstance instance = profile.getMetricInstance(id);
            if (instance != null && instance.isEnabled() && !limits(instance.getMetric()).isEmpty()) {
                metrics.add(instance.getMetric());
            }
        }
        return metrics;
    }
}
