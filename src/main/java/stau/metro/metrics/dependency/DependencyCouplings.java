package stau.metro.metrics.dependency;

import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.dependency.DependencyCycles.Node;
import stau.metro.metrics.interfaces.InterfaceMetrics;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The classes that each class of a run is coupled to, which the metric Coupling Between Objects only counts: those that
/// it uses and those that use it. A nested class is a class of its own here, unlike in [DependencyCycles].
///
/// Kept with the results of a run, so it holds names and files and no PSI: the code of a dependency is looked for when
/// it is asked for ([DependencyPlaces#ofNamed]). Immutable.
public final class DependencyCouplings {

    private static final Comparator<Node> BY_NAME = Comparator.comparing(Node::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(Node::name);

    /// What a class is coupled to: each of the others is in one of the lists, by name.
    ///
    /// @param uses   those that the class uses and that do not use it
    /// @param usedBy those that use the class and that it does not use
    /// @param both   those that use the class and that it uses
    public record Coupling(@NotNull Node aClass, @NotNull List<Node> uses, @NotNull List<Node> usedBy,
                           @NotNull List<Node> both) {

        /// The value of the metric.
        public int size() {
            return uses.size() + usedBy.size() + both.size();
        }
    }

    /// The dependencies of a class, as the map has them; `dependentsWithTests` has the dependents and those of test code.
    static final class Dependencies {

        private final Node aClass;
        private final List<Node> dependencies;
        private final List<Node> dependents;
        private final List<Node> dependentsWithTests;
        // the values of the two metrics, which are asked for each time that a table is painted
        private final int coupled;
        private final int coupledWithTests;

        Dependencies(@NotNull Node aClass, @NotNull List<Node> dependencies, @NotNull List<Node> dependents,
                     @NotNull List<Node> dependentsWithTests) {
            this.aClass = aClass;
            this.dependencies = dependencies;
            this.dependents = dependents;
            // a run without tests has the same in both
            this.dependentsWithTests = dependentsWithTests.equals(dependents) ? dependents : dependentsWithTests;
            coupled = union(dependencies, dependents);
            coupledWithTests = union(dependencies, dependentsWithTests);
        }

        private static int union(List<Node> dependencies, List<Node> dependents) {
            final Set<Node> union = new HashSet<>(dependencies);
            union.addAll(dependents);
            return union.size();
        }
    }

    // More than one of a name only for classes of the same name, in two modules
    private final Map<String, List<Dependencies>> classes = new HashMap<>();

    DependencyCouplings(@NotNull Collection<Dependencies> classes) {
        for (final Dependencies ofClass : classes) {
            this.classes.computeIfAbsent(ofClass.aClass.name(), name -> new ArrayList<>(1)).add(ofClass);
        }
    }

    /// Whether the values of the metric are the sizes of these couplings.
    public static boolean areCountedBy(@NotNull Metric metric) {
        return Set.of(ClassMetrics.COUPLING_BETWEEN_OBJECTS.getId(), InterfaceMetrics.COUPLING_BETWEEN_OBJECTS.getId())
                .contains(metric.getId()) || areCountedWithTestsBy(metric);
    }

    private static boolean areCountedWithTestsBy(Metric metric) {
        return ClassMetrics.COUPLING_BETWEEN_OBJECTS_WITH_TESTS.getId().equals(metric.getId());
    }

    /// How many classes a class is coupled to: the value of the metric.
    ///
    /// @param metric one of those of [#areCountedBy]
    /// @param name   the qualified name of the class
    /// @param file   where it is declared, which tells it from another of the same name; `null` if it is not known
    /// @return the number of classes; `null` if the class is not known
    public @Nullable Integer size(@NotNull Metric metric, @NotNull String name, @Nullable VirtualFile file) {
        final Dependencies found = find(name, file);
        return found == null ? null : areCountedWithTestsBy(metric) ? found.coupledWithTests : found.coupled;
    }

    /// The classes that [#size] counts, with the same parameters; `null` if the class is not known.
    public @Nullable Coupling of(@NotNull Metric metric, @NotNull String name, @Nullable VirtualFile file) {
        final Dependencies found = find(name, file);
        if (found == null) {
            return null;
        }
        final Set<Node> dependencies = new HashSet<>(found.dependencies);
        final Set<Node> dependents =
                new HashSet<>(areCountedWithTestsBy(metric) ? found.dependentsWithTests : found.dependents);
        return new Coupling(found.aClass,
                dependencies.stream().filter(node -> !dependents.contains(node)).sorted(BY_NAME).toList(),
                dependents.stream().filter(node -> !dependencies.contains(node)).sorted(BY_NAME).toList(),
                dependencies.stream().filter(dependents::contains).sorted(BY_NAME).toList());
    }

    // The companion object of Kotlin has a row and is no class here, but part of its class
    private @Nullable Dependencies find(String name, @Nullable VirtualFile file) {
        final int dot = name.lastIndexOf('.');
        final List<Dependencies> ofName = classes.containsKey(name) || dot < 0 ? classes.getOrDefault(name, List.of())
                : classes.getOrDefault(name.substring(0, dot), List.of());
        return ofName.stream().filter(ofClass -> file != null && ofClass.aClass.files().contains(file)).findFirst()
                .orElse(ofName.isEmpty() ? null : ofName.getFirst());
    }
}
