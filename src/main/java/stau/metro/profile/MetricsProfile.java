package stau.metro.profile;

import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.StauLocale;

import java.io.File;
import java.util.*;

/// A named set of metric instances: which metrics are enabled and how their thresholds are set. A profile is a
/// prebuilt one, defined by a provider, whose name follows the language of the plugin; an IDE profile, stored in a file
/// of its own in the configuration of the IDE; or a project profile, stored with the project ([ProjectProfiles]). See
/// [ProfileOrigin].
///
/// The instances are listed in the order of [MetricInstance#compareTo]. The settings of the metrics whose provider is
/// not loaded are kept apart, as the XML elements they were read from, and come back with the provider.
public final class MetricsProfile {

    public static final MetricsProfile[] EMPTY_ARRAY = new MetricsProfile[0];

    private String name;
    private @Nullable String prebuiltId = null;
    private @Nullable File storedFile = null;
    // the store of a project profile; null for the other origins
    private @Nullable ProjectProfiles projectStore = null;
    // by metric id
    private final Map<String, MetricInstance> instances = new LinkedHashMap<>();
    // the elements of the metrics that no provider offers now, by metric id
    private final Map<String, Element> unloaded = new LinkedHashMap<>();
    // what was not read as it is written in the XML the profile comes from
    private final List<ProfileProblem> problems = new ArrayList<>();
    // the instances in order; computed when asked for and dropped when they change, or the language does
    private @Nullable List<MetricInstance> sorted = null;
    private @Nullable Locale sortedIn = null;

    public MetricsProfile(String name, Collection<MetricInstance> metrics) {
        this.name = name;
        for (MetricInstance metric : metrics) {
            instances.put(metric.getMetric().getId(), metric);
        }
    }

    MetricsProfile(String name, Collection<MetricInstance> metrics, Map<String, Element> unloadedMetrics,
                   Collection<ProfileProblem> problems) {
        this(name, metrics);
        unloaded.putAll(unloadedMetrics);
        this.problems.addAll(problems);
    }

    /// A copy that shares nothing with the original. It is not stored: it has no file and is not in a project, so
    /// the copy of a project profile is an IDE profile until it is added to a project.
    public MetricsProfile(MetricsProfile copy) {
        name = copy.name;
        prebuiltId = copy.prebuiltId;
        for (MetricInstance instance : copy.instances.values()) {
            instances.put(instance.getMetric().getId(), new MetricInstance(instance));
        }
        copy.unloaded.forEach((id, element) -> unloaded.put(id, element.clone()));
    }

    /// Adds the instance, replacing the one of the same metric. The saved settings of the metric, if the profile was
    /// keeping any apart, are dropped: the instance has the current ones.
    public void addMetricInstance(@NotNull MetricInstance metricInstance) {
        final String id = metricInstance.getMetric().getId();
        instances.put(id, metricInstance);
        unloaded.remove(id);
        sorted = null;
    }

    /// Removes the instance of the metric, for a metric whose provider has gone. Its settings are kept apart, to
    /// be restored when the provider comes back and to be saved meanwhile.
    public void removeMetricInstance(@NotNull String metricId) {
        final MetricInstance removed = instances.remove(metricId);
        if (removed != null) {
            unloaded.put(metricId, MetricsProfileXml.metricElement(removed));
            sorted = null;
        }
    }

    /// Brings back the metrics kept apart that the repository knows now, with the settings they had.
    public void restoreUnloadedMetrics(MetricRepository metrics) {
        for (Element element : new ArrayList<>(unloaded.values())) {
            final MetricInstance instance = MetricsProfileXml.parseMetric(element, metrics);
            if (instance != null) {
                addMetricInstance(instance);
            }
        }
    }

    /// Equal profiles have the same name and origin: an IDE profile and a project profile of the same name differ.
    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof MetricsProfile other
                && name.equals(other.name) && Objects.equals(prebuiltId, other.prebuiltId)
                && projectStore == other.projectStore;
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, prebuiltId, getOrigin());
    }

    /// Makes the settings of this profile those of the given instances, in place: the instances it has keep their
    /// identity. A metric of the list the profile lacks is added as a copy; the other metrics of the profile are left
    /// alone.
    public void copyFrom(List<MetricInstance> metricInstances) {
        for (MetricInstance source : metricInstances) {
            final MetricInstance own = instances.get(source.getMetric().getId());
            if (own != null) {
                own.copyFrom(source);
            } else {
                addMetricInstance(new MetricInstance(source));
            }
        }
    }

    /// What the XML that the profile was read from has and the profile does not follow, such as a threshold that is not a
    /// number, in the order of the XML, until the profile is saved; empty for a profile made otherwise, a copy too. A
    /// metric whose provider came later is no longer unknown.
    public @NotNull List<ProfileProblem> getProblems() {
        return problems.stream().filter(problem -> problem.kind() != ProfileProblem.Kind.UNKNOWN_METRIC
                || !instances.containsKey(problem.metricId())).toList();
    }

    /// The profile was saved, so its XML no longer has what was not read, but for the metrics that are not known, which
    /// are written as they were.
    void written() {
        problems.removeIf(problem -> problem.kind() != ProfileProblem.Kind.UNKNOWN_METRIC);
    }

    public boolean isPrebuilt() {
        return prebuiltId != null;
    }

    /// Whether the profile is stored with a project, for everyone who opens it.
    public boolean isProjectProfile() {
        return projectStore != null;
    }

    public @NotNull ProfileOrigin getOrigin() {
        if (prebuiltId != null) {
            return ProfileOrigin.PREBUILT;
        }
        return projectStore != null ? ProfileOrigin.PROJECT : ProfileOrigin.IDE;
    }

    /// The store of a project profile, `null` for the other origins.
    @Nullable ProjectProfiles projectStore() {
        return projectStore;
    }

    void setProjectStore(@Nullable ProjectProfiles projectStore) {
        this.projectStore = projectStore;
    }

    @Nullable
    public String getPrebuiltId() {
        return prebuiltId;
    }

    public void setPrebuiltId(@Nullable String prebuiltId) {
        this.prebuiltId = prebuiltId;
    }

    /// The name shown: that of a prebuilt profile follows the language of the plugin.
    public String getName() {
        return prebuiltId != null ? PrebuiltMetricProfile.nameFor(prebuiltId) : name;
    }

    public void setName(String newProfileName) {
        name = newProfileName;
    }

    @Nullable
    File getStoredFile() {
        return storedFile;
    }

    void setStoredFile(@Nullable File storedFile) {
        this.storedFile = storedFile;
    }

    /// The instances, by level (the project first) and name. An unmodifiable list; it does not follow later changes
    /// of the profile.
    public List<MetricInstance> getMetricInstances() {
        final Locale locale = StauLocale.current();
        List<MetricInstance> list = sorted;
        if (list == null || !locale.equals(sortedIn)) {
            list = instances.values().stream().sorted().toList();
            sorted = list;
            sortedIn = locale;
        }
        return list;
    }

    @Nullable
    public MetricInstance getMetricInstance(Metric metric) {
        return instances.get(metric.getId());
    }

    @Nullable
    public MetricInstance getMetricInstance(String metricId) {
        return instances.get(metricId);
    }

    // The name as stored: the one of the file, not the one the language of the plugin gives a prebuilt profile
    String storedName() {
        return name;
    }

    Collection<Element> unloadedMetricElements() {
        return unloaded.values();
    }

    @SuppressWarnings("HardCodedStringLiteral")
    @Override
    public String toString() {
        return getName();
    }
}
