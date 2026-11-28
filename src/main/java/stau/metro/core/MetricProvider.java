package stau.metro.core;

import com.intellij.openapi.extensions.ExtensionPointName;
import org.jetbrains.annotations.NotNull;
import java.util.List;

public interface MetricProvider {

    ExtensionPointName<MetricProvider> EXTENSION_POINT_NAME = ExtensionPointName.create("stau.metro.metricProvider");

    @NotNull
    List<Metric> getMetrics();

    @NotNull
    List<PrebuiltMetricProfile> getPrebuiltProfiles();
}
