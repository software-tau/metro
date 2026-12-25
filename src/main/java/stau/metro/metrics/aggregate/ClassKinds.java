package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiAnonymousClass;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.util.PsiTreeUtil;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.JUnitElements;
import stau.metro.metrics.psi.TestSources;

/// The kinds of class that the class counts of package, module and project level add up.
public final class ClassKinds {

    public static final ClassKind ALL = (c, ctx) -> true;
    public static final ClassKind ABSTRACT = (c, ctx) -> ClassTraits.isAbstract(c);
    public static final ClassKind ANNOTATION = (c, ctx) -> c.isAnnotationType();
    public static final ClassKind ANONYMOUS = (c, ctx) -> c instanceof PsiAnonymousClass;
    public static final ClassKind CONCRETE = (c, ctx) -> isConcrete(c);
    public static final ClassKind ENUM = (c, ctx) -> c.isEnum();
    public static final ClassKind INTERFACE = (c, ctx) -> c.isInterface();
    public static final ClassKind LEAF =
            (c, ctx) -> !c.isInterface() && !ctx.get(InheritorMap.INPUT).hasDirectSubclass(c);
    public static final ClassKind PRODUCT = (c, ctx) -> TestSources.isProduction(c);
    public static final ClassKind ROOT = (c, ctx) -> isRoot(c);
    public static final ClassKind TEST = (c, ctx) -> TestSources.isTest(c);
    public static final ClassKind TEST_CASE = (c, ctx) -> JUnitElements.isTestCase(c);
    public static final ClassKind TOP_LEVEL_CLASS = (c, ctx) -> !c.isInterface() && isTopLevel(c);
    public static final ClassKind TOP_LEVEL_INTERFACE = (c, ctx) -> c.isInterface() && isTopLevel(c);

    private ClassKinds() {
    }

    private static boolean isTopLevel(PsiClass aClass) {
        return PsiTreeUtil.getParentOfType(aClass, PsiClass.class) == null;
    }

    private static boolean isConcrete(PsiClass aClass) {
        return !aClass.isInterface() && !aClass.isEnum() && !aClass.hasModifierProperty(PsiModifier.ABSTRACT);
    }

    // A class that extends no class other than java.lang.Object: one that extends a class of a library is not a root. An
    // enum or a record extends java.lang.Enum or java.lang.Record and cannot extend anything else, so it is a root too
    private static boolean isRoot(PsiClass aClass) {
        if (aClass.isInterface()) {
            return false;
        }
        if (aClass.isEnum() || aClass.isRecord()) {
            return true;
        }
        final PsiClass superClass = aClass.getSuperClass();
        return superClass == null || "java.lang.Object".equals(superClass.getQualifiedName());
    }
}
