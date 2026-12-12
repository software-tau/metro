package stau.metro.metrics.psi;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiModifier;
import org.jetbrains.annotations.NotNull;

/// The fields that a class declares, by mutability, for `class.mutable-field-ratio` (and its package, module and
/// project rows) and `class.mutable-static-fields` (`docs/plans/2026-12-12-java-design-metrics.md`). Only the fields
/// of the class itself count, not those of its anonymous or local classes nor the inherited ones. The implicit fields
/// of the components of a record are final instance fields; an enum constant is a static final field. The check is
/// shallow: a `final` field that holds a mutable object is not mutable.
///
/// @param instanceFields        the instance fields
/// @param mutableInstanceFields the instance fields that are not `final`
/// @param mutableStaticFields   the static fields that are not `final`
public record MutableFields(int instanceFields, int mutableInstanceFields, int mutableStaticFields) {

    /// The fields of the class by mutability.
    public static @NotNull MutableFields of(@NotNull PsiClass aClass) {
        int instance = 0;
        int mutableInstance = 0;
        int mutableStatic = 0;
        for (final PsiField field : aClass.getFields()) {
            final boolean mutable = !field.hasModifierProperty(PsiModifier.FINAL);
            if (field.hasModifierProperty(PsiModifier.STATIC) || field instanceof PsiEnumConstant) {
                if (mutable && !(field instanceof PsiEnumConstant)) {
                    mutableStatic++;
                }
            } else {
                instance++;
                if (mutable) {
                    mutableInstance++;
                }
            }
        }
        return new MutableFields(instance, mutableInstance, mutableStatic);
    }
}
