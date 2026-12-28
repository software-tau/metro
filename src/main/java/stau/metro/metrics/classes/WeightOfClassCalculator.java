package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.Accessors;
import stau.metro.metrics.psi.ClassTraits;

/// Weight Of a Class (Lanza and Marinescu): the public methods of the class that are functional over its public
/// members.
///
/// The public members are the public fields and methods that the class declares, not those it inherits; neither its
/// constructors (which are not members, JLS 8.2) nor its enum constants. The methods are those written in the source
/// and the accessors that nobody wrote: the implicit ones of a record and those that Lombok generates, whatever name
/// and shape it gives them ([Accessors#isGenerated]). A method is functional unless it is a getter or a setter
/// ([Accessors]); an abstract method is functional. 0 over 0 for a class without public members.
class WeightOfClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        int members = 0;
        int functional = 0;
        for (final PsiField field : aClass.getFields()) {
            if (field.hasModifierProperty(PsiModifier.PUBLIC) && !(field instanceof PsiEnumConstant)) {
                members++;
            }
        }
        for (final PsiMethod method : aClass.getMethods()) {
            if (method.isConstructor() || !method.hasModifierProperty(PsiModifier.PUBLIC)) {
                continue;
            }
            if (Accessors.isAccessor(method) || Accessors.isGenerated(method)) {
                members++;
            } else if (method.isPhysical()) {
                members++;
                functional++;
            }
        }
        out.ratio(functional, members);
    }
}
