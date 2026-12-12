package stau.metro.cli;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.util.Set;
import java.util.TreeSet;

/// The prebuilt profile `design-smells` (MTR-170, MTR-171): its metrics, enabled, and the `--profile` argument that
/// names it.
public class DesignSmellsProfileTest extends BasePlatformTestCase {

    public void testTheProfileEnablesTheMetricsOfTheDetectionStrategies() {
        final MetricsProfile profile = MetricsProfileRepository.getInstance().getPrebuiltProfile("design-smells");
        assertNotNull(profile);
        final Set<String> enabled = new TreeSet<>();
        for (final MetricInstance instance : profile.getMetricInstances()) {
            if (instance.isEnabled()) {
                enabled.add(instance.getMetric().getId());
            }
        }
        assertEquals(new TreeSet<>(Set.of("class.atfd", "class.wmc", "class.tcc", "method.atfd", "method.laa",
                "method.fdp", "method.loc", "method.cc", "method.nbd", "method.noav", "method.cint", "method.cdisp",
                "method.type-dispatch", "class.type-dispatch", "class.mutable-field-ratio",
                "class.mutable-static-fields")),
                enabled);
    }

    public void testTheCommandResolvesTheProfileByIdAndByName() {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile profile = repository.getPrebuiltProfile("design-smells");
        assertNotNull(profile);
        assertSame(profile, ProfileArgument.resolve("design-smells", repository, null));
        assertSame(profile, ProfileArgument.resolve("Design smells", repository, null));
        assertSame(profile, ProfileArgument.resolve("Defectos de diseño", repository, null));
    }
}
