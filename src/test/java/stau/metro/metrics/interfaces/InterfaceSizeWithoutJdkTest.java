package stau.metro.metrics.interfaces;

import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.DefaultLightProjectDescriptor;
import org.jetbrains.annotations.NotNull;
import stau.metro.testutil.MetricTestCase;

import java.util.Map;

/**
 * Without a JDK {@code getAllMethods()} of an interface has no {@code java.lang.Object} members to discount.
 */
public class InterfaceSizeWithoutJdkTest extends MetricTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return new DefaultLightProjectDescriptor() {
            @Override
            public Sdk getSdk() {
                return null;
            }
        };
    }

    public void testSizeOperationsWithoutJdk() {
        final Map<String, Double> values = calculate(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS,
                "interface I { void a(); }");
        assertEquals(1.0, values.get("I"));
    }
}
