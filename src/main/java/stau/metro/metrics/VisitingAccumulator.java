package stau.metro.metrics;

import com.intellij.psi.JavaElementVisitor;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.RunAccumulator;
import stau.metro.core.RowContribution;
import stau.metro.core.RowTally;
import stau.metro.core.RunContext;
import stau.metro.metrics.dependency.DependencyMap;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/// A [RunAccumulator] that walks each file of the run with a visitor of its own and reports what the visitor
/// gathered in [#finish]. The subclass supplies the visitor ([#createVisitor]), which is created the first time a
/// file is processed and reused for every file of the run.
///
/// A Java visitor ([JavaElementVisitor]) only visits Java files; any other visitor visits every file the run hands
/// over. [#acceptsFile] narrows the files further.
///
/// An accumulator with rows ([#tally] is not `null`) hands a file of a [LanguageSupport] that has a [RowContribution]
/// for its metric to that contribution instead of its visitor; without one, the file goes to the visitor as above, or,
/// for a Java visitor, to [#processSupportFile] if Java sees its classes ([LanguageSupport#hasJavaView]).
///
/// **State.** Whatever a subclass gathers across the files of the run lives in parts created from [#staging] (a
/// [StagedCount], a [StagedSet], a [CountsByKey]), never in plain fields, so that a step that a write action
/// interrupts runs again without counting anything twice: [#commit] and [#rollback] commit or drop them all. A
/// rollback also drops the visitor, which a walk cut in the middle may leave in a bad state (a
/// `JavaRecursiveElementVisitor` keeps a stack of the references it is in); the next file gets a new one. The run
/// rolls back after the commit of a file that failed too, so a walk that an exception cut leaves nothing either.
public abstract class VisitingAccumulator implements RunAccumulator {

    protected final Metric metric;

    /// The context of the run, kept by [#start].
    protected RunContext context;

    /// Where a subclass creates the state it keeps across the files of the run.
    protected final Staging staging = new Staging();

    private PsiElementVisitor visitor = null;

    // the contribution of each language support for the metric, asked once; empty when it has none
    private final Map<LanguageSupport, Optional<RowContribution>> contributions = new HashMap<>();

    protected VisitingAccumulator(Metric metric) {
        this.metric = metric;
    }

    /// Keeps the context of the run. A subclass that overrides it calls `super`.
    @Override
    public void start(@NotNull RunContext context) {
        this.context = context;
    }

    /// Visits the file with the visitor of the accumulator, if [#acceptsFile] accepts it and the visitor can visit
    /// it: a Java visitor visits only Java files. A file of a language support with a contribution for the metric
    /// goes to that contribution instead, if the accumulator has rows ([#tally]); one without, to
    /// [#processSupportFile] for a Java visitor, unless Java does not see its classes.
    @Override
    public final void processFile(@NotNull PsiFile file) {
        if (!acceptsFile(file)) {
            return;
        }
        final LanguageSupport support = LanguageSupport.forFile(file);
        if (support != null) {
            final RowTally tally = tally();
            if (tally != null) {
                final Optional<RowContribution> contribution = contributions.computeIfAbsent(support,
                        s -> Optional.ofNullable(s.rowContribution(metric)));
                if (contribution.isPresent()) {
                    contribution.get().contribute(file, context, tally);
                    return;
                }
            }
            if (visitor() instanceof JavaElementVisitor) {
                if (support.hasJavaView(file)) {
                    processSupportFile(file, support);
                }
                return;
            }
        }
        final PsiElementVisitor fileVisitor = visitor();
        if (fileVisitor instanceof JavaElementVisitor && !(file instanceof PsiJavaFile)) {
            return;
        }
        file.accept(fileVisitor);
    }

    /// Called instead of the visitor for a file that a language support handles and that has no row contribution for
    /// the metric; nothing by default. `support` is the one that handles the file. Only an accumulator with a Java
    /// visitor gets it: that visitor would not visit the file, while any other visitor still visits it as before. A
    /// file whose classes Java does not see ([LanguageSupport#hasJavaView]) never gets here: what a Java accumulator
    /// does with a file of another language is to take the classes of its graph.
    protected void processSupportFile(@NotNull PsiFile file, @NotNull LanguageSupport support) {
    }

    @Override
    public final void commit() {
        staging.commit();
    }

    @Override
    public final void rollback() {
        staging.rollback();
        visitor = null;
    }

    /// Whether the accumulator visits the file at all; every file by default.
    protected boolean acceptsFile(@NotNull PsiFile file) {
        return true;
    }

    /// The rows of the accumulator for a [RowContribution]; `null` (the default) for an accumulator without rows,
    /// whose files always go to its visitor.
    protected @Nullable RowTally tally() {
        return null;
    }

    /// The dependency map of the run; the metric declares `DependencyMap.INPUT`, so that it is built before the
    /// traversal.
    protected DependencyMap dependencyMap() {
        return context.get(DependencyMap.INPUT);
    }

    protected abstract PsiElementVisitor createVisitor();

    private PsiElementVisitor visitor() {
        if (visitor == null) {
            visitor = createVisitor();
        }
        return visitor;
    }
}
