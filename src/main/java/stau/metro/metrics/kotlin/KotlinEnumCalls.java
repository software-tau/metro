package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtPrimaryConstructor;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry;
import org.jetbrains.kotlin.psi.KtSuperTypeListEntry;

import java.util.List;

/// The calls that the entries of a Kotlin enum make to its constructors, which the searches of the platform do not give
/// (those of the constants of a Java enum they do). An entry is one call, with arguments (`RED(1)`), with parentheses
/// (`RED()`) or with its name only (`RED`), and its body adds none, as for a constant of Java.
final class KotlinEnumCalls {

    private KotlinEnumCalls() {
    }

    /// How many entries call the constructor that the method row stands for: a secondary constructor, or the primary
    /// one, whose row is the class. 0 for any other row.
    static int of(@NotNull KtDeclaration row) {
        final KtClassOrObject owner = row instanceof KtSecondaryConstructor constructor
                ? constructor.getContainingClassOrObject() : row instanceof KtClassOrObject aClass ? aClass : null;
        if (!(owner instanceof KtClass anEnum) || !anEnum.isEnum()) {
            return 0;
        }
        int calls = 0;
        for (final KtDeclaration declaration : anEnum.getDeclarations()) {
            if (declaration instanceof KtEnumEntry entry && isCalledBy(entry, row, anEnum)) {
                calls++;
            }
        }
        return calls;
    }

    private static boolean isCalledBy(KtEnumEntry entry, KtDeclaration row, KtClass anEnum) {
        for (final KtSuperTypeListEntry initializer : entry.getSuperTypeListEntries()) {
            if (initializer instanceof KtSuperTypeCallEntry call) {
                for (final KotlinTargets.Called target : KotlinTargets.called(call)) {
                    if (row == (target.declaration() instanceof KtPrimaryConstructor ? anEnum : target.declaration())) {
                        return true;
                    }
                }
                return false;
            }
        }
        return row == calledWithoutArguments(anEnum);
    }

    // The row of the constructor that an entry with its name only calls: the one without parameters or, if there is
    // none, one that can be called without arguments. `null` in code that does not compile
    private static @Nullable KtDeclaration calledWithoutArguments(KtClass anEnum) {
        final List<KtSecondaryConstructor> secondary = anEnum.getSecondaryConstructors();
        final boolean hasPrimary = anEnum.getPrimaryConstructor() != null || secondary.isEmpty();
        if (hasPrimary && anEnum.getPrimaryConstructorParameters().isEmpty()) {
            return anEnum;
        }
        KtDeclaration optional = hasPrimary && areOptional(anEnum.getPrimaryConstructorParameters()) ? anEnum : null;
        for (final KtSecondaryConstructor constructor : secondary) {
            if (constructor.getValueParameters().isEmpty()) {
                return constructor;
            }
            if (optional == null && areOptional(constructor.getValueParameters())) {
                optional = constructor;
            }
        }
        return optional;
    }

    private static boolean areOptional(List<KtParameter> parameters) {
        for (final KtParameter parameter : parameters) {
            if (!parameter.hasDefaultValue() && !parameter.isVarArg()) {
                return false;
            }
        }
        return true;
    }
}
