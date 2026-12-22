package stau.metro.metrics.complexity;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.CurrentFileCache;

/// The Halstead counts of the methods and classes of the file in progress, worked out by one traversal per element and
/// shared by everything that reads them: the six Halstead measures of methods, the three quality criteria profiles
/// and the six Halstead measures of classes. They are kept in the [CurrentFileCache] of the run, so they last while
/// the file is in progress. The returned visitors are finished: they are only read, never visited again.
public final class FileHalstead {

    private FileHalstead() {
    }

    /// The counts of the code of the method.
    public static @NotNull HalsteadVisitor ofMethod(@NotNull PsiMethod method, @NotNull RunContext context) {
        final CurrentFileCache cache = context.get(CurrentFileCache.INPUT);
        return cache.methodValue(method, HalsteadVisitor.class, m -> {
            final HalsteadVisitor visitor = new HalsteadVisitor(cache.constantExpressions(m.getContainingFile()));
            m.accept(visitor);
            return visitor;
        });
    }

    /// The counts of the code of the class, without its nested classes: those are counted on their own (the unnamed
    /// ones, anonymous and local, are part of the code that contains them).
    public static @NotNull HalsteadVisitor ofClass(@NotNull PsiClass aClass, @NotNull RunContext context) {
        final CurrentFileCache cache = context.get(CurrentFileCache.INPUT);
        return cache.classValue(aClass, HalsteadVisitor.class, c -> {
            final HalsteadVisitor visitor = new HalsteadVisitor(cache.constantExpressions(c.getContainingFile())) {
                @Override
                public void visitClass(@NotNull PsiClass nested) {
                    if (nested == c || ClassTraits.isUnnamed(nested)) {
                        super.visitClass(nested);
                    }
                }
            };
            c.accept(visitor);
            return visitor;
        });
    }
}
