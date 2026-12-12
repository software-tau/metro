package stau.metro.cli;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.util.Set;
import java.util.TreeSet;

/// The prebuilt profile `exception-handling` (MTR-171): its metrics, enabled, and the `--profile` argument that names
/// it.
public class ExceptionHandlingProfileTest extends BasePlatformTestCase {

    public void testTheProfileEnablesTheCatchBlockAndExceptionMetrics() {
        final MetricsProfile profile = MetricsProfileRepository.getInstance().getPrebuiltProfile("exception-handling");
        assertNotNull(profile);
        final Set<String> enabled = new TreeSet<>();
        for (final MetricInstance instance : profile.getMetricInstances()) {
            if (instance.isEnabled()) {
                enabled.add(instance.getMetric().getId());
            }
        }
        assertEquals(new TreeSet<>(Set.of("method.empty-catches", "class.empty-catches", "method.log-only-catches",
                "class.log-only-catches", "method.rethrows-without-cause", "class.rethrows-without-cause",
                "method.exceptions-caught", "method.exceptions-thrown")), enabled);
    }

    public void testTheCommandResolvesTheProfileByIdAndByName() {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile profile = repository.getPrebuiltProfile("exception-handling");
        assertNotNull(profile);
        assertSame(profile, ProfileArgument.resolve("exception-handling", repository, null));
        assertSame(profile, ProfileArgument.resolve("Exception handling", repository, null));
        assertSame(profile, ProfileArgument.resolve("Manejo de excepciones", repository, null));
    }
}
