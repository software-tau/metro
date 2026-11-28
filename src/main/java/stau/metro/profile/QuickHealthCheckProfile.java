package stau.metro.profile;

import org.jetbrains.annotations.NotNull;
import stau.metro.catalog.MetricCatalog;
import stau.metro.catalog.MetricConcept;
import stau.metro.core.Metric;
import stau.metro.core.PrebuiltMetricProfile;

import java.util.List;

/**
 * The Quick health check profile: the metrics of the essential concepts of the catalog. Each provider contributes the
 * ones it registers; profiles with the same id are merged.
 */
public final class QuickHealthCheckProfile {

    private QuickHealthCheckProfile() {
    }

    public static @NotNull PrebuiltMetricProfile create(@NotNull List<Metric> providerMetrics) {
        final PrebuiltMetricProfile profile = new PrebuiltMetricProfile(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        final MetricCatalog catalog = MetricCatalog.getInstance();
        for (Metric metric : providerMetrics) {
            final MetricConcept concept = catalog.conceptFor(metric.getId());
            if (concept != null && concept.essential()) {
                profile.addMetric(metric.getId());
            }
        }
        return profile;
    }
}
