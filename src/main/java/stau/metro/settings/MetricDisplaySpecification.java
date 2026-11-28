package stau.metro.settings;

import com.intellij.util.xmlb.annotations.Tag;
import com.intellij.util.xmlb.annotations.XMap;
import stau.metro.core.MetricLevel;
import java.util.HashMap;
import java.util.Map;

@Tag("metrics_layout")
public final class MetricDisplaySpecification {

    @XMap(propertyElementName = "tables", keyAttributeName = "category", entryTagName = "table")
    private final Map<String, MetricTableSpecification> specs = new HashMap<>();

    /// The layout of the table of the level; it is created, with the default values, the first time it is asked for.
    public MetricTableSpecification getSpecification(MetricLevel level) {
        synchronized (StauMetroConfig.LOCK) {
            return specs.computeIfAbsent(level.exportName(), key -> new MetricTableSpecification());
        }
    }

    /// A copy that shares nothing with this layout, made under [StauMetroConfig#LOCK].
    MetricDisplaySpecification copy() {
        synchronized (StauMetroConfig.LOCK) {
            final MetricDisplaySpecification copy = new MetricDisplaySpecification();
            specs.forEach((level, table) -> copy.specs.put(level, table.copy()));
            return copy;
        }
    }
}
