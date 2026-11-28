package stau.metro.catalog;

import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The metrics catalog: metadata of every metric concept. Loaded once from {@code catalog/metrics-catalog.xml}.
 */
public final class MetricCatalog {

    private static final Logger LOG = Logger.getInstance(MetricCatalog.class);

    @NonNls
    private static final String RESOURCE = "/catalog/metrics-catalog.xml";

    private static final class Holder {
        static final MetricCatalog BUNDLED = new MetricCatalog(loadBundledCatalog());
    }

    private final List<MetricConcept> concepts;
    private final Map<String, MetricConcept> byMetricId = new HashMap<>();
    private final Set<String> reportedMissing = ConcurrentHashMap.newKeySet();

    MetricCatalog(@NotNull List<MetricConcept> concepts) {
        this.concepts = List.copyOf(concepts);
        for (MetricConcept concept : concepts) {
            for (String metricId : concept.metricIds()) {
                byMetricId.put(metricId, concept);
            }
        }
    }

    public static @NotNull MetricCatalog getInstance() {
        return Holder.BUNDLED;
    }

    private static List<MetricConcept> loadBundledCatalog() {
        try (InputStream in = MetricCatalog.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                LOG.error("Metrics catalog not found: " + RESOURCE);
                return List.of();
            }
            return MetricCatalogLoader.load(in);
        } catch (IOException | CatalogFormatException e) {
            LOG.error(e);
            return List.of();
        }
    }

    public @NotNull List<MetricConcept> concepts() {
        return concepts;
    }

    /**
     * @return the concept of the metric, or null (logged once) if the catalog does not know it, e.g. a metric
     * contributed by another plugin
     */
    public @Nullable MetricConcept conceptFor(@NotNull Metric metric) {
        final MetricConcept concept = byMetricId.get(metric.getId());
        if (concept == null && reportedMissing.add(metric.getId())) {
            LOG.warn("No catalog entry for metric " + metric.getId());
        }
        return concept;
    }

    public @Nullable MetricConcept conceptFor(@NotNull String metricId) {
        return byMetricId.get(metricId);
    }

    public @Nullable Thresholds thresholdsFor(@NotNull Metric metric) {
        final MetricConcept concept = byMetricId.get(metric.getId());
        return concept == null ? null : concept.thresholdsFor(metric.getId());
    }

    public @NotNull Map<QualityAspect, List<MetricConcept>> conceptsByAspect() {
        final Map<QualityAspect, List<MetricConcept>> result = new EnumMap<>(QualityAspect.class);
        for (MetricConcept concept : concepts) {
            result.computeIfAbsent(concept.aspect(), aspect -> new ArrayList<>()).add(concept);
        }
        result.replaceAll((aspect, list) -> Collections.unmodifiableList(list));
        return Collections.unmodifiableMap(result);
    }
}
