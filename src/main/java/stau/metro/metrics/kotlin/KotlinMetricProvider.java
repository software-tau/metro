package stau.metro.metrics.kotlin;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.core.PrebuiltMetricProfile;

import java.util.List;

public class KotlinMetricProvider implements MetricProvider {

    private static PrebuiltMetricProfile createCodeSizeProfile() {
        return PrebuiltMetricProfile.of("lines-of-code",
                KotlinMetrics.LINES_OF_KOTLIN_PROJECT, KotlinMetrics.LINES_OF_KOTLIN_MODULE);
    }

    private static PrebuiltMetricProfile createFileCountProfile() {
        return PrebuiltMetricProfile.of("file-count",
                KotlinMetrics.NUM_KOTLIN_FILES_PROJECT, KotlinMetrics.NUM_KOTLIN_FILES_MODULE);
    }

    /// The Kotlin idioms: null-safety operators, scope functions, lambdas, `suspend` and extension functions, the
    /// risky uses of coroutines, nested implicit `it`, public mutable state and the `when` over each sealed or enum
    /// type.
    private static PrebuiltMetricProfile createKotlinIdiomsProfile() {
        return PrebuiltMetricProfile.of("kotlin-idioms", KotlinMetrics.IDIOMS.toArray(Metric[]::new));
    }

    @NotNull
    @Override
    public List<Metric> getMetrics() {
        return List.copyOf(KotlinMetrics.ALL);
    }

    @NotNull
    @Override
    public List<PrebuiltMetricProfile> getPrebuiltProfiles() {
        return List.of(createCodeSizeProfile(), createFileCountProfile(), createKotlinIdiomsProfile());
    }
}
