package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiModifier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry;
import org.jetbrains.kotlin.psi.KtSuperTypeListEntry;
import stau.metro.core.RunContext;
import stau.metro.metrics.aggregate.ClassKinds;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.psi.TestSources;

import java.util.function.Predicate;

/// The kinds of class that the class counts of package, module and project add up, as `ClassKinds` for Java and with
/// the criteria of the design ("Reglas de recuento en Kotlin"). Only the tree is read.
///
/// - an **interface** is an `interface` (also `fun interface`) or an `annotation class`, as an `@interface` is for
///   Java; an annotation class is also an **annotation**, and it is not concrete;
/// - **abstract**: it is `abstract` or `sealed` and it is not an interface or an enum;
/// - **concrete**: neither an interface, nor an enum, nor abstract: `object`, `companion object`, `data class`,
///   `value class` and the `object` expressions are concrete;
/// - **anonymous**: an `object` expression;
/// - **top level**: declared directly in the file, so neither a local class, nor an `object` expression, nor a class
///   inside another one is;
/// - **root** and **leaf**: see [#isRoot] and [#isLeaf].
final class KotlinClassKinds {

    static final Predicate<KtClassOrObject> ALL = aClass -> true;
    static final Predicate<KtClassOrObject> ABSTRACT = KotlinClassKinds::isAbstract;
    static final Predicate<KtClassOrObject> ANNOTATION = KotlinClassKinds::isAnnotation;
    static final Predicate<KtClassOrObject> ANONYMOUS = KotlinClassKinds::isAnonymous;
    static final Predicate<KtClassOrObject> CONCRETE = KotlinClassKinds::isConcrete;
    static final Predicate<KtClassOrObject> ENUM = KotlinClassKinds::isEnum;
    static final Predicate<KtClassOrObject> INTERFACE = KotlinClassKinds::isInterface;
    static final Predicate<KtClassOrObject> PRODUCT = TestSources::isProduction;
    static final Predicate<KtClassOrObject> TEST = TestSources::isTest;
    static final Predicate<KtClassOrObject> TEST_CASE = KotlinTests::isTestCase;
    static final Predicate<KtClassOrObject> TOP_LEVEL_CLASS = aClass -> !isInterface(aClass) && isTopLevel(aClass);
    static final Predicate<KtClassOrObject> TOP_LEVEL_INTERFACE = aClass -> isInterface(aClass) && isTopLevel(aClass);

    private KotlinClassKinds() {
    }

    /// Whether the class is a root: not an interface or an annotation class and, with a node, `ClassKinds.ROOT` of
    /// the node; without one (a local class, an `object` expression), none of its supertypes is written as a call to
    /// a constructor (`: B()`).
    static boolean isRoot(@NotNull KtClassOrObject aClass, @NotNull RunContext context) {
        if (isInterface(aClass)) {
            return false;
        }
        final PsiClass node = KotlinGraph.nodes(aClass.getContainingKtFile()).get(aClass);
        if (node != null) {
            return ClassKinds.ROOT.test(node, context);
        }
        for (final KtSuperTypeListEntry entry : aClass.getSuperTypeListEntries()) {
            if (entry instanceof KtSuperTypeCallEntry) {
                return false;
            }
        }
        return true;
    }

    /// Whether the class is a leaf: not an interface or an annotation class and, with a node, `final` or an enum
    /// (which saves a search) or without a direct heir in the project; without a node, always.
    static boolean isLeaf(@NotNull KtClassOrObject aClass, @NotNull RunContext context) {
        if (isInterface(aClass)) {
            return false;
        }
        final PsiClass node = KotlinGraph.nodes(aClass.getContainingKtFile()).get(aClass);
        return node == null || node.hasModifierProperty(PsiModifier.FINAL) || node.isEnum()
                || !context.get(InheritorMap.INPUT).hasDirectSubclass(node);
    }

    private static boolean isInterface(@NotNull KtClassOrObject aClass) {
        return KotlinRows.isInterface(aClass) || KotlinRows.isAnnotation(aClass);
    }

    private static boolean isAnnotation(@NotNull KtClassOrObject aClass) {
        return KotlinRows.isAnnotation(aClass);
    }

    private static boolean isEnum(@NotNull KtClassOrObject aClass) {
        return aClass instanceof KtClass kClass && kClass.isEnum();
    }

    private static boolean isAnonymous(@NotNull KtClassOrObject aClass) {
        return aClass instanceof KtObjectDeclaration object && object.isObjectLiteral();
    }

    private static boolean isAbstract(@NotNull KtClassOrObject aClass) {
        return !isInterface(aClass) && !isEnum(aClass)
                && (aClass.hasModifier(KtTokens.ABSTRACT_KEYWORD) || aClass.hasModifier(KtTokens.SEALED_KEYWORD));
    }

    private static boolean isConcrete(@NotNull KtClassOrObject aClass) {
        return !isInterface(aClass) && !isEnum(aClass) && !isAbstract(aClass);
    }

    private static boolean isTopLevel(@NotNull KtClassOrObject aClass) {
        return aClass.getParent() instanceof KtFile;
    }
}
