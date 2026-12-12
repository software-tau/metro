package stau.metro.metrics.classes;

import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.DefaultLightProjectDescriptor;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/**
 * The depth of inheritance and the root classes in a module without a JDK, where {@code java.lang.Object} does not
 * resolve.
 */
public class ClassHierarchyWithoutJdkTest extends MetricTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return new DefaultLightProjectDescriptor() {
            @Override
            public Sdk getSdk() {
                return null;
            }
        };
    }

    // getSuperClass() gives Object for a class that extends nothing or a class that does not resolve, and without a
    // JDK there is no Object: such a class has depth 0, not the 1 that the help gives to a class that extends nothing,
    // and the chain counts only the classes of the project. A and C are root classes, B is not
    public void testWithoutJdkTheDepthCountsOnlyTheClassesOfTheProject() {
        final List<PsiFile> files = addClasses(
                "package p; class A extends Unresolved {}",
                "package p; class B extends A {}",
                "package p; class C {}");
        final Map<String, Double> depth = calculate(ClassMetrics.DEPTH_OF_INHERITANCE, files);
        assertEquals(0.0, depth.get("p.A"));
        assertEquals(1.0, depth.get("p.B"));
        assertEquals(0.0, depth.get("p.C"));
        assertEquals(2.0, calculate(ProjectMetrics.NUM_ROOT_CLASSES, files).get("project"));
    }
}
