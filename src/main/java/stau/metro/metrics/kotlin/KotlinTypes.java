package stau.metro.metrics.kotlin;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.analysis.api.session.AnalyzeKt;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtWhenExpression;

/// The only questions of types that the Kotlin metrics ask, through the Analysis API. Everything else is read from the
/// tree, or resolved by [KotlinTargets].
///
/// Never on the EDT: the Analysis API refuses it there and throws `ProhibitedAnalysisException`, an
/// `IllegalStateException`. A run of the plugin computes in a background thread; were it called on the EDT, the
/// exception would drop the metric for that file and mark the run partial, rather than give a wrong value.
final class KotlinTypes {

    private KotlinTypes() {
    }

    /// Whether the inferred return type of a function with an expression body and no written type is `Unit`; `false`
    /// when the type cannot be inferred (an error type is not `Unit`).
    static boolean returnsUnit(@NotNull KtNamedFunction function) {
        return AnalyzeKt.analyze(function, session -> session.isUnitType(session.getReturnType(function)));
    }

    /// Whether the entries of the `when` cover every value of its subject, as the compiler sees it: a `when` over an
    /// `enum`, a sealed type or a `Boolean` with a branch for each, or one with an `else`; not a `when` over an `Int`
    /// or a `String` without `else`.
    static boolean isExhaustive(@NotNull KtWhenExpression expression) {
        return AnalyzeKt.analyze(expression, session -> session.computeMissingCases(expression).isEmpty());
    }
}
