package stau.metro.testutil;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.dependency.DependencyCycles;
import stau.metro.metrics.dependency.DependencyCycles.ClassUse;
import stau.metro.metrics.dependency.DependencyCycles.Dependency;
import stau.metro.metrics.dependency.DependencyCycles.Node;
import stau.metro.metrics.dependency.DependencyCycles.Place;
import stau.metro.metrics.dependency.DependencyPlaces;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.kotlin.KotlinFixtures;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/// Checks the dependency cycles that a run keeps against the values that it gives.
public final class KeptCycles {

    public static final List<Metric> METRICS = List.of(ClassMetrics.NUM_CYCLIC_DEPENDENCIES,
            InterfaceMetrics.NUM_CYCLIC_DEPENDENCIES, PackageMetrics.NUM_CYCLIC_DEPENDENCIES);

    private KeptCycles() {
    }

    public static @NotNull MetricsRun calculate(@NotNull Project project, @NotNull AnalysisScope scope) {
        return BackgroundRun.calculate(project, scope, BackgroundRun.enabledProfile("cycles", METRICS), 120_000);
    }

    /// Where the element of a row is in the cycles of the run, as the menus of the results look for it.
    public static @Nullable Place placeOf(@NotNull MetricsRun run, @NotNull Metric metric, @NotNull String element) {
        final DependencyCycles cycles = run.getDependencyCycles();
        assertNotNull("no cycles kept", cycles);
        if (DependencyCycles.ofPackages(metric)) {
            return cycles.ofPackage(element);
        }
        final SmartPsiElementPointer<?> pointer =
                run.getResults(metric.getLevel()).getElementPointerForMeasuredObject(element);
        final VirtualFile file = pointer == null ? null : pointer.getVirtualFile();
        return cycles.ofClass(element.replaceAll(" \\[.*]$", ""), file);
    }

    /// Runs the three metrics over the scope and checks every value: the group has as many others as it says, the
    /// shortest cycle of the element is one, and each dependency between two elements of the group has its code.
    ///
    /// @return how many elements are in some cycle
    public static int check(@NotNull Project project, @NotNull AnalysisScope scope) {
        final MetricsRun run = calculate(project, scope);
        int inCycles = 0;
        final Set<ClassUse> uses = new LinkedHashSet<>();
        for (final Metric metric : METRICS) {
            final MetricsResult results = run.getResults(metric.getLevel());
            for (final Map.Entry<String, Double> value : results.getValuesByElement(metric).entrySet()) {
                final Place place = placeOf(run, metric, value.getKey());
                if (value.getValue() == 0) {
                    assertNull(value.getKey(), place);
                    continue;
                }
                inCycles++;
                assertNotNull(value.getKey(), place);
                assertEquals(value.getKey(), value.getValue(), place.group().nodes().size() - 1, 0);
                checkCycle(place.node(), place.group().shortestCycle(place.node()));
                for (final Node other : place.group().nodes()) {
                    if (other != place.node()) {
                        final List<Dependency> way = place.group().thereAndBack(place.node(), other);
                        checkWay(place.node(), way);
                        way.forEach(dependency -> uses.addAll(dependency.uses()));
                    }
                }
            }
        }
        for (final ClassUse use : uses) {
            final int places = KotlinFixtures.inBackground(() -> DependencyPlaces.of(project, use).size());
            assertTrue("no code of " + use, places > 0);
        }
        return inCycles;
    }

    private static void checkCycle(Node start, List<Dependency> cycle) {
        checkWay(start, cycle);
        final Set<Node> seen = new HashSet<>();
        cycle.forEach(dependency -> assertTrue("twice in " + cycle, seen.add(dependency.from())));
    }

    // Each dependency starts where the one before ends, and the last one ends at the start
    private static void checkWay(Node start, List<Dependency> way) {
        Node at = start;
        for (final Dependency dependency : way) {
            assertSame(way.toString(), at, dependency.from());
            assertTrue(dependency.toString(), !dependency.uses().isEmpty());
            at = dependency.to();
        }
        assertSame(way.toString(), start, at);
    }
}
