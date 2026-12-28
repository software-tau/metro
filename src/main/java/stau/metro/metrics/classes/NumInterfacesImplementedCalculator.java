package stau.metro.metrics.classes;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassTraits;

import java.util.HashSet;
import java.util.Set;

/// The distinct interfaces found walking the superclasses and superinterfaces of the class, cycles included.
class NumInterfacesImplementedCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        final Set<PsiClass> visited = new HashSet<>();
        visited.add(aClass);
        final Set<PsiClass> interfaces = new HashSet<>();
        collect(aClass, visited, interfaces);
        out.value(interfaces.size());
    }

    private static void collect(final PsiClass aClass, final Set<PsiClass> visited, final Set<PsiClass> interfaces) {
        for (final PsiClass superType : aClass.getSupers()) {
            if (visited.add(superType)) {
                if (superType.isInterface() && !isMarkerOfTheCompiler(superType)) {
                    interfaces.add(superType);
                }
                collect(superType, visited, interfaces);
            }
        }
    }

    // The Kotlin compiler adds an interface without members, such as `KMappedMarker`, to a class that implements a
    // collection or a function type
    private static boolean isMarkerOfTheCompiler(final PsiClass anInterface) {
        final String name = anInterface.getQualifiedName();
        return name != null && name.startsWith("kotlin.jvm.internal.markers.");
    }
}
