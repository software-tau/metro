package stau.metro.changes;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;

import java.util.Set;

/// Which metrics of the editor tell, by comparing two versions of an element, whether its code got worse. Left out, as
/// they would raise false alarms:
///
/// - those that depend on what the names of the code stand for, whose value for the version before the changes is read
///   among the files as they are now: a class renamed in another file would change it. They are the Halstead metrics,
///   what comes from them (the Maintainability Index, the QCP metrics), the lack of cohesion, and the ones that ask
///   for the types of the expressions;
/// - the averages and the maximums of the methods of a class, which change when a method is removed or comes from
///   another class: the methods themselves are compared.
///
/// The others have the same value for the same text, in the project and in a copy of it (`TextCopyTest`). In Kotlin, a
/// `when` counts one branch less if the IDE knows that it covers every case, so its complexity can still change by one
/// with the class that it is about; for that an element with the same code is never compared ([ChangesCheck]).
public final class ComparableMetrics {

    private static final Set<String> LEFT_OUT = Set.of(
            "method.halstead-length", "method.halstead-vocabulary", "method.halstead-volume",
            "method.halstead-difficulty", "method.halstead-effort", "method.halstead-bugs",
            "method.qcp-correctness", "method.qcp-maintainability", "method.qcp-reliability", "method.mi",
            "method.expressions",
            "class.halstead-length", "class.halstead-vocabulary", "class.halstead-volume",
            "class.halstead-difficulty", "class.halstead-effort", "class.halstead-bugs",
            "class.mi-avg", "class.mi-min", "class.commands", "class.queries", "class.lcom",
            "class.ocavg", "class.ocmax", "class.npath-max", "class.osavg", "class.osmax", "class.opavg");

    private static final Set<String> TOTALS = Set.of(
            "class.wmc", "class.loc", "class.ncloc", "class.statements", "interface.loc", "interface.ncloc");

    private ComparableMetrics() {
    }

    /// Whether the metric is compared.
    public static boolean contains(@NotNull Metric metric) {
        return !LEFT_OUT.contains(metric.getId());
    }

    /// Whether the metric adds up the methods of a class or an interface, so that it grows with each new one, also with
    /// one that is taken out of another to make that one simpler.
    static boolean isTotal(@NotNull Metric metric) {
        return TOTALS.contains(metric.getId());
    }
}
