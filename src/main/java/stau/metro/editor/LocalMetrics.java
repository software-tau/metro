package stau.metro.editor;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;

import java.util.List;
import java.util.Set;

/// The metrics that the editor computes: the method, class and interface metrics whose value for an element comes
/// from the code of the element itself, so that computing them for one file is cheap and needs nothing of the rest
/// of the project. Names inside the element may be resolved, as highlighting does anyway; but no run input other than
/// the per-file caches is read, and there are no searches for callers or inheritors, no dependency map and no walk of
/// the inheritance tree.
///
/// Left out, and left to Calculate Metrics:
///
/// - callers and overriding methods: `method.times-called*`, `method.overrides`, `method.implementations`;
/// - the inheritance tree: depth of inheritance, children, subclasses, implemented interfaces, the inherited and
///   overridden operations and attributes, the implementations and subinterfaces of an interface;
/// - the test metrics of a class, which judge a class by its superclasses;
/// - coupling and dependencies: `cbo`, `rfc`, `mpc`, the dependency, dependent, cyclic, package and level-order metrics;
/// - every package, module, file type and project metric.
///
/// The list is plain data: it is used from any thread.
public final class LocalMetrics {

    /// The ids of the local metrics, in the order the editor reports them: methods, classes, interfaces; complexity,
    /// nesting, size, comments, statements, then the rest.
    public static final List<String> IDS = List.of(
            // methods
            "method.cc", "method.ev", "method.iv", "method.cognitive-complexity", "method.npath",
            "method.nbd", "method.conditional-nesting-depth", "method.loop-nesting-depth", "method.control-density",
            "method.loc", "method.ncloc", "method.cloc", "method.jloc", "method.rloc",
            "method.comment-ratio", "method.true-comment-ratio", "method.todo-comments",
            "method.statements", "method.executable-statements", "method.branch-statements",
            "method.control-statements", "method.loop-statements", "method.return-points",
            "method.exceptions-caught", "method.exceptions-thrown", "method.null-checks", "method.type-casts",
            "method.assert-statements", "method.method-calls", "method.expressions", "method.parameters",
            "method.type-parameters",
            "method.halstead-length", "method.halstead-vocabulary", "method.halstead-volume",
            "method.halstead-difficulty", "method.halstead-effort", "method.halstead-bugs",
            "method.qcp-correctness", "method.qcp-maintainability", "method.qcp-reliability", "method.mi",
            // classes
            "class.wmc", "class.ocavg", "class.ocmax", "class.npath-max", "class.osavg", "class.osmax", "class.opavg",
            "class.loc", "class.ncloc", "class.cloc", "class.jloc",
            "class.comment-ratio", "class.true-comment-ratio", "class.todo-comments",
            "class.statements", "class.constructors", "class.inner-classes", "class.type-parameters",
            "class.commands", "class.queries", "class.naac", "class.lcom",
            "class.javadoc-field-coverage", "class.javadoc-method-coverage",
            "class.halstead-length", "class.halstead-vocabulary", "class.halstead-volume",
            "class.halstead-difficulty", "class.halstead-effort", "class.halstead-bugs",
            "class.mi-avg", "class.mi-min",
            // interfaces
            "interface.loc", "interface.ncloc", "interface.cloc", "interface.jloc",
            "interface.comment-ratio", "interface.true-comment-ratio", "interface.todo-comments",
            "interface.commands", "interface.queries", "interface.type-parameters", "interface.isa",
            "interface.javadoc-field-coverage", "interface.javadoc-method-coverage");

    private static final Set<String> ID_SET = Set.copyOf(IDS);

    private LocalMetrics() {
    }

    /// Whether the editor computes the metric.
    public static boolean isLocal(@NotNull Metric metric) {
        return isLocal(metric.getId());
    }

    /// Whether the editor computes the metric with this id.
    public static boolean isLocal(@NotNull @NonNls String metricId) {
        return ID_SET.contains(metricId);
    }
}
