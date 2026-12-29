package stau.metro.breakdown;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.dependency.DependencyCycles.ClassUse;
import stau.metro.metrics.dependency.DependencyCycles.Dependency;
import stau.metro.metrics.dependency.DependencyCycles.Node;
import stau.metro.metrics.dependency.DependencyPlaces;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// What [CyclePanel] shows of the cycles of an element: one of them, step by step, with the code of each step, and the
/// other elements of its group.
///
/// @param request the element
/// @param through the element of the group that was chosen to see how the two depend on each other; `null` for the
///                shortest cycle
/// @param steps   the way from the element back to it
/// @param others  the elements of the group that are in no step
record CycleView(@NotNull CycleRequest request, @Nullable Node through, @NotNull List<Step> steps,
                 @NotNull List<Node> others) {

    /// @param lines the code that makes a dependency between two classes: none if it has gone since the run; `null`
    ///              between packages, whose classes can be many: their code is looked for when one is chosen
    record Step(@NotNull Dependency dependency, @Nullable List<CodeLine> lines) {
    }

    /// To be called inside a read action, off the EDT and with the indexes ready.
    static @NotNull CycleView read(@NotNull Project project, @NotNull CycleRequest request, @Nullable Node through) {
        final Node start = request.place().node();
        final List<Dependency> way = through == null ? request.place().group().shortestCycle(start)
                : request.place().group().thereAndBack(start, through);
        final Set<Node> shown = new HashSet<>();
        way.forEach(dependency -> shown.add(dependency.from()));
        return new CycleView(request, through, way.stream().map(dependency -> new Step(dependency,
                        request.ofPackages() ? null : linesOf(project, dependency.uses().getFirst()))).toList(),
                request.place().group().nodes().stream().filter(node -> !shown.contains(node)).toList());
    }

    /// The lines where the code of a class uses the other, each once, in order. To be called as [#read].
    static @NotNull List<CodeLine> linesOf(@NotNull Project project, @NotNull ClassUse use) {
        return CodeLine.of(DependencyPlaces.of(project, use));
    }

    /// How each element of the group, or each class of its packages, is named: a class without its package unless another
    /// one has the same name, and a package without what is before it in the names of all.
    static @NotNull Map<Node, String> namesOf(@NotNull CycleRequest request) {
        final Set<Node> classes = new HashSet<>();
        final Map<Node, String> names = new HashMap<>();
        final List<Node> nodes = request.place().group().nodes();
        if (!request.ofPackages()) {
            classes.addAll(nodes);
        } else {
            final int common = commonPrefix(nodes);
            for (final Node node : nodes) {
                names.put(node, node.name().isEmpty() ? MetroBundle.message("map.default.package")
                        : node.name().substring(common));
                for (final Dependency dependency : request.place().group().dependenciesOf(node)) {
                    dependency.uses().forEach(use -> classes.addAll(List.of(use.from(), use.to())));
                }
            }
        }
        final Map<String, Integer> uses = new HashMap<>();
        classes.forEach(node -> uses.merge(shortName(node), 1, Integer::sum));
        classes.forEach(node -> names.put(node, uses.get(shortName(node)) > 1 ? node.name() : shortName(node)));
        return names;
    }

    // How long is what comes before in the names of all the packages: of `org.shop.cart` and `org.shop.cart.api`, the
    // `org.shop.`, so that each one keeps a name
    private static int commonPrefix(List<Node> packages) {
        final String first = packages.getFirst().name();
        int common = first.lastIndexOf('.') + 1;
        for (final Node node : packages) {
            while (!node.name().startsWith(first.substring(0, common))) {
                common = first.lastIndexOf('.', common - 2) + 1;
            }
        }
        return common;
    }

    private static String shortName(Node node) {
        return node.name().substring(node.name().lastIndexOf('.') + 1);
    }

    /// The package of a class; empty for the default one.
    static @NotNull String packageOf(@NotNull Node node) {
        return node.name().substring(0, Math.max(0, node.name().lastIndexOf('.')));
    }
}
