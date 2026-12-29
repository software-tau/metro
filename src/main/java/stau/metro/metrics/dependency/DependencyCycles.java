package stau.metro.metrics.dependency;

import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.packages.PackageMetrics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/// The dependency cycles that a run found, which the metric Cyclic Dependencies only counts: the groups of classes and
/// those of packages whose elements all depend on each other, directly or through others, with the dependencies between
/// them. The value of the metric for an element is the number of the others of its group.
///
/// Kept with the results of a run, so it holds names and files and no PSI: the code of a dependency is looked for when
/// it is asked for ([DependencyPlaces]). Everything is in the order of the names, so that the same code gives the same
/// cycle in every run. Immutable.
public final class DependencyCycles {

    private static final Comparator<Node> BY_NAME = Comparator.comparing(Node::name)
            .thenComparing(node -> node.files().stream().map(VirtualFile::getPath).sorted().toList().toString());

    /// A package, or a class as the cycles have it: a top-level class with its nested ones, or the functions and
    /// properties of a Kotlin file. Two classes of the same name, in two modules, are two nodes, so a node is only equal
    /// to itself.
    public static final class Node {

        private final String name;
        private final List<VirtualFile> files;

        /// @param files where the code of a class is; none for a package
        public Node(@NotNull String name, @NotNull Collection<VirtualFile> files) {
            this.name = name;
            this.files = List.copyOf(files);
        }

        /// The qualified name; that of the default package is empty.
        public @NotNull String name() {
            return name;
        }

        public @NotNull List<VirtualFile> files() {
            return files;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /// The code of a class uses another class.
    public record ClassUse(@NotNull Node from, @NotNull Node to) {
    }

    /// An element of a group depends on another one of the same group.
    public static final class Dependency {

        private final Node from;
        private final Node to;
        // null between classes, where the only use is that of the two, so that a large group does not hold it for each
        private final @Nullable List<ClassUse> uses;

        /// @param uses between packages, which class of one uses which class of the other; `null` between classes
        public Dependency(@NotNull Node from, @NotNull Node to, @Nullable Collection<ClassUse> uses) {
            this.from = from;
            this.to = to;
            this.uses = uses == null ? null : uses.stream()
                    .sorted(Comparator.comparing(ClassUse::from, BY_NAME).thenComparing(ClassUse::to, BY_NAME)).toList();
        }

        public @NotNull Node from() {
            return from;
        }

        public @NotNull Node to() {
            return to;
        }

        /// The classes that make the dependency: all of them have to go for it to go.
        public @NotNull List<ClassUse> uses() {
            return uses == null ? List.of(new ClassUse(from, to)) : uses;
        }

        @Override
        public String toString() {
            return from + " -> " + to;
        }
    }

    /// Elements that all depend on each other, directly or through others of the group: at least two.
    public static final class Group {

        private final List<Node> nodes;
        private final Map<Node, List<Dependency>> dependencies = new HashMap<>();

        /// @param dependencies all those between the nodes
        public Group(@NotNull Collection<Node> nodes, @NotNull Collection<Dependency> dependencies) {
            this.nodes = nodes.stream().sorted(BY_NAME).toList();
            final Map<Node, Integer> order = new HashMap<>();
            for (final Node node : this.nodes) {
                order.put(node, order.size());
            }
            for (final Dependency dependency : dependencies) {
                this.dependencies.computeIfAbsent(dependency.from(), from -> new ArrayList<>()).add(dependency);
            }
            for (final List<Dependency> ofNode : this.dependencies.values()) {
                ofNode.sort(Comparator.comparing(dependency -> order.get(dependency.to())));
            }
        }

        public @NotNull List<Node> nodes() {
            return nodes;
        }

        /// What the element depends on within the group, by name.
        public @NotNull List<Dependency> dependenciesOf(@NotNull Node node) {
            return Collections.unmodifiableList(dependencies.getOrDefault(node, List.of()));
        }

        /// The shortest cycle that goes through the element: it starts in it and ends in it, and goes through no element
        /// twice. The first one by the names if several are as short.
        public @NotNull List<Dependency> shortestCycle(@NotNull Node start) {
            return path(start, start);
        }

        /// The shortest way from one element to another and the shortest one back. The two can share an element, so it is
        /// not always one cycle, but it shows how each depends on the other.
        public @NotNull List<Dependency> thereAndBack(@NotNull Node start, @NotNull Node other) {
            final List<Dependency> way = new ArrayList<>(path(start, other));
            way.addAll(path(other, start));
            return Collections.unmodifiableList(way);
        }

        // Breadth first, so it gets to each element by the fewest dependencies. There is always a way within a group
        private List<Dependency> path(Node start, Node end) {
            final Map<Node, Dependency> reachedBy = new HashMap<>();
            final Deque<Node> pending = new ArrayDeque<>(List.of(start));
            while (!pending.isEmpty() && !reachedBy.containsKey(end)) {
                for (final Dependency dependency : dependencies.getOrDefault(pending.remove(), List.of())) {
                    if (reachedBy.putIfAbsent(dependency.to(), dependency) == null) {
                        pending.add(dependency.to());
                    }
                }
            }
            final Deque<Dependency> path = new ArrayDeque<>();
            Node node = end;
            do {
                final Dependency dependency = Objects.requireNonNull(reachedBy.get(node), "not a group");
                path.addFirst(dependency);
                node = dependency.from();
            } while (node != start);
            return List.copyOf(path);
        }
    }

    private final Map<String, List<Place>> classes;
    private final Map<String, List<Place>> packages;

    public DependencyCycles(@NotNull Collection<Group> classes, @NotNull Collection<Group> packages) {
        this.classes = byName(classes);
        this.packages = byName(packages);
    }

    // More than one of a name only for classes of the same name
    private static Map<String, List<Place>> byName(Collection<Group> groups) {
        final Map<String, List<Place>> byName = new HashMap<>();
        for (final Group group : groups) {
            for (final Node node : group.nodes()) {
                byName.computeIfAbsent(node.name(), name -> new ArrayList<>(1)).add(new Place(group, node));
            }
        }
        return byName;
    }

    /// Whether the values of the metric are the sizes of these groups.
    public static boolean areCountedBy(@NotNull Metric metric) {
        return ofClasses(metric) || ofPackages(metric);
    }

    /// Whether the metric counts the cycles between classes (and interfaces).
    public static boolean ofClasses(@NotNull Metric metric) {
        return Set.of(ClassMetrics.NUM_CYCLIC_DEPENDENCIES.getId(), InterfaceMetrics.NUM_CYCLIC_DEPENDENCIES.getId())
                .contains(metric.getId());
    }

    /// Whether the metric counts the cycles between packages.
    public static boolean ofPackages(@NotNull Metric metric) {
        return PackageMetrics.NUM_CYCLIC_DEPENDENCIES.getId().equals(metric.getId());
    }

    /// Where an element is.
    ///
    /// @param node the element or, for a nested class, its top-level class
    public record Place(@NotNull Group group, @NotNull Node node) {
    }

    /// The group of a package; `null` if it is in no cycle.
    public @Nullable Place ofPackage(@NotNull String name) {
        return place(packages, name, null);
    }

    /// The group of a class, whose cycles are those of its top-level class; `null` if it is in none.
    ///
    /// @param name its qualified name
    /// @param file where it is declared, which tells it from another of the same name; `null` if it is not known
    public @Nullable Place ofClass(@NotNull String name, @Nullable VirtualFile file) {
        String topLevel = name;
        while (!classes.containsKey(topLevel)) {
            final int dot = topLevel.lastIndexOf('.');
            if (dot < 0) {
                return null;
            }
            topLevel = topLevel.substring(0, dot);
        }
        return place(classes, topLevel, file);
    }

    private static @Nullable Place place(Map<String, List<Place>> places, String name, @Nullable VirtualFile file) {
        final List<Place> ofName = places.getOrDefault(name, List.of());
        return ofName.stream().filter(place -> file != null && place.node().files().contains(file)).findFirst()
                .orElse(ofName.isEmpty() ? null : ofName.getFirst());
    }
}
