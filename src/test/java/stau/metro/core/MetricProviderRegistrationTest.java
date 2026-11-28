package stau.metro.core;

import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;

public class MetricProviderRegistrationTest extends BasePlatformTestCase {

    public void testAllProvidersAreRegisteredOnce() {
        final List<String> providers = MetricProvider.EXTENSION_POINT_NAME.getExtensionList().stream()
                .map(provider -> provider.getClass().getSimpleName())
                .sorted()
                .toList();
        assertEquals(List.of("DefaultMetricProvider", "JavaMetricProvider", "KotlinMetricProvider"), providers);
    }
}
