package stau.metro.profile;

import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;

public interface MetricRepository {

    @Nullable
    Metric getMetric(String id);
}
