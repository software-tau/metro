package stau.metro.metrics.psi;

import com.intellij.psi.*;

/// What kind of class a `PsiClass` is: anonymous or local, unnamed, measured by the metrics, abstract. The kinds that
/// only the class counts use (top level, concrete, root) are private to [stau.metro.metrics.aggregate.ClassKinds].
public final class ClassTraits {

    private ClassTraits() {
    }

    /// Anonymous, local (declared in a statement) or a type parameter.
    public static boolean isAnonymousOrLocal(PsiClass aClass) {
        return aClass instanceof PsiAnonymousClass || aClass instanceof PsiTypeParameter ||
                aClass.getParent() instanceof PsiDeclarationStatement;
    }

    /// Anonymous, local, or a member of one of those: a class without a qualified name gets no row of its own, so the
    /// class and interface metrics treat it as part of the class that contains it.
    public static boolean isUnnamed(PsiClass aClass) {
        return isAnonymousOrLocal(aClass) || aClass.getQualifiedName() == null;
    }

    /// A class of the class metrics: not an interface (annotation types included) and not unnamed (see
    /// [#isUnnamed]). Abstract classes and enums are included.
    public static boolean isMeasuredClass(PsiClass aClass) {
        return !(aClass.isInterface() || isUnnamed(aClass));
    }

    /// Whether the class has a row of the class or of the interface metrics: it is not unnamed (see [#isUnnamed]) and
    /// not an annotation type.
    public static boolean hasRow(PsiClass aClass) {
        return !isUnnamed(aClass) && !aClass.isAnnotationType();
    }

    /// An interface of the interface metrics: annotation types are not counted.
    public static boolean isMeasuredInterface(PsiClass aClass) {
        return aClass.isInterface() && !aClass.isAnnotationType();
    }

    /// Whether the element comes from a library: a compiled element, or an element of a Kotlin class of a jar, which
    /// Java sees as a light class that is not a `PsiCompiledElement` but whose file is a `PsiCompiledFile` over the
    /// binary `.class`. (The light class of a Kotlin source class also has a fake `PsiCompiledFile`, over the `.kt`.)
    public static boolean isCompiled(PsiElement element) {
        if (element instanceof PsiCompiledElement) {
            return true;
        }
        final PsiFile file = element == null ? null : element.getContainingFile();
        return file instanceof PsiCompiledFile && file.getVirtualFile() != null
                && file.getVirtualFile().getFileType().isBinary();
    }

    /// Whether the class has the modifier `abstract`; an interface or an enum gives `false`.
    public static boolean isAbstract(PsiClass aClass) {
        return !aClass.isInterface() && !aClass.isEnum() && aClass.hasModifierProperty(PsiModifier.ABSTRACT);
    }
}
