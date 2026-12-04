package stau.metro.metrics.dependency;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToIntBiFunction;

/**
 * A class or interface metric read from the dependency map of the run: every type of the kind gets
 * {@code measure(map, type)}. The metric's definition supplies the query.
 */
public final class TypeDependencyCalculator implements ClassMeasure {

    /**
     * Which types are measured. The level a value is filed under is the metric's, so the kind only selects types.
     */
    public enum TypeKind {
        CLASS(ClassTraits::isMeasuredClass),
        INTERFACE(ClassTraits::isMeasuredInterface);

        private final Predicate<PsiClass> filter;

        TypeKind(Predicate<PsiClass> filter) {
            this.filter = filter;
        }
    }

    private final TypeKind kind;
    private final ToIntBiFunction<DependencyMap, PsiClass> measure;

    public TypeDependencyCalculator(TypeKind kind, ToIntBiFunction<DependencyMap, PsiClass> measure) {
        this.kind = kind;
        this.measure = measure;
    }

    /**
     * The classes a type depends on or that depend on it, each counted once.
     */
    public static int coupling(DependencyMap map, PsiClass aClass) {
        final Set<PsiClass> union = new HashSet<>(map.calculateDependencies(aClass));
        union.addAll(map.calculateDependents(aClass));
        return union.size();
    }

    /**
     * The classes a type depends on or that depend on it, each counted once, those of test code included as
     * dependents of production code.
     */
    public static int couplingWithTests(DependencyMap map, PsiClass aClass) {
        final Set<PsiClass> union = new HashSet<>(map.calculateDependencies(aClass));
        union.addAll(map.calculateDependentsWithTests(aClass));
        return union.size();
    }

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (kind.filter.test(aClass)) {
            out.value(measure.applyAsInt(context.get(DependencyMap.INPUT), aClass));
        }
    }
}
