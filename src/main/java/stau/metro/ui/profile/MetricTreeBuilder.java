package stau.metro.ui.profile;

import org.jetbrains.annotations.NotNull;
import stau.metro.catalog.AspectSelection;
import stau.metro.catalog.QualityAspect;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * Builds the metrics tree of the profile editor: one group per level, as before, or per quality
 * aspect ("Other" last).
 */
final class MetricTreeBuilder {

    private MetricTreeBuilder() {
    }

    /**
     * @param instances the profile's metrics, in the order the leaves keep inside each group
     * @return an invisible root with one group node per level or aspect that has accepted metrics
     */
    static @NotNull MetricTreeNode build(@NotNull List<MetricInstance> instances, boolean byAspect,
                                         @NotNull Predicate<Metric> accepted) {
        final MetricTreeNode root =
                new MetricTreeNode(new MetricTreeGroup(MetroBundle.message("ui.tree.root"), null), true);
        final Map<Integer, MetricTreeNode> aspects = new TreeMap<>();
        final Map<MetricLevel, MetricTreeNode> levels = new LinkedHashMap<>();
        for (MetricInstance instance : instances) {
            final Metric metric = instance.getMetric();
            if (!accepted.test(metric)) {
                continue;
            }
            final MetricTreeNode group = byAspect
                    ? aspects.computeIfAbsent(AspectSelection.rank(metric), rank -> aspectGroup(metric))
                    : levels.computeIfAbsent(metric.getLevel(), MetricTreeBuilder::levelGroup);
            group.add(new MetricTreeNode(instance, instance.isEnabled()));
        }
        final Collection<MetricTreeNode> groups = byAspect ? aspects.values() : levels.values();
        for (MetricTreeNode group : groups) {
            root.add(group);
        }
        return root;
    }

    private static MetricTreeNode aspectGroup(Metric metric) {
        final QualityAspect aspect = AspectSelection.aspectOf(metric);
        final String label = aspect == null
                ? MetroBundle.message("summary.aspect.other") : aspect.displayName();
        return new MetricTreeNode(new MetricTreeGroup(label, AspectSelection.of(aspect)), true);
    }

    private static MetricTreeNode levelGroup(MetricLevel level) {
        return new MetricTreeNode(
                new MetricTreeGroup(LevelNames.longName(level), null), true);
    }
}
