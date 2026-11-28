package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;

import java.util.HashSet;
import java.util.Set;

class DepthOfInheritanceCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (ClassTraits.isMeasuredClass(aClass) && !aClass.isEnum() && !aClass.isRecord()) {
            out.value(getInheritanceDepth(aClass));
        }
    }

    private static int getInheritanceDepth(PsiClass aClass) {
        final Set<PsiClass> visited = new HashSet<>();
        visited.add(aClass);
        int depth = 0;
        PsiClass superClass = aClass.getSuperClass();
        while (superClass != null && visited.add(superClass)) {
            depth++;
            superClass = superClass.getSuperClass();
        }
        return depth;
    }
}
