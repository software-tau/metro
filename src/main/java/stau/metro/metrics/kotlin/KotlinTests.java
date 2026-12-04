package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstructor;
import org.jetbrains.kotlin.psi.KtConstructorCalleeExpression;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;
import stau.metro.metrics.psi.JUnitElements;

import java.util.HashSet;
import java.util.Set;

/// The JUnit elements of Kotlin code, told by what Java sees of it: the definition is that of [JUnitElements], applied
/// to the method and the class that Java sees ([KotlinGraph]). Only the tree is read, and the annotations are those of
/// the light classes; the call of an assertion is told by its name, as in Java.
///
/// A function that Java does not see ([KotlinHiddenFunctions]) gets the same definition from the Kotlin PSI: its own
/// test annotations, resolved by [KotlinTargets]; or, JUnit 3 style, not private or protected, returning `Unit`
/// ([KotlinCounts#isCommand]), with a name that starts with `test`, in a test case. A member of a `value class` is
/// never a test method, as JUnit cannot create the class.
final class KotlinTests {

    private KotlinTests() {
    }

    /// Whether the method row is a test method: `JUnitElements.isTestMethod` of the method that Java sees
    /// ([KotlinGraph#methodOf]), or the same definition for a function that Java does not see; `false` for an `<init>`
    /// row, a constructor, and for any other row without a method.
    static boolean isTestMethod(@NotNull KtDeclaration method) {
        if (KotlinRows.isInitRow(method)) {
            return false;
        }
        final PsiMethod java = KotlinGraph.methodOf(method);
        if (java != null) {
            return JUnitElements.isTestMethod(java);
        }
        if (!KotlinHiddenFunctions.isHidden(method)) {
            return false;
        }
        final KtNamedFunction function = (KtNamedFunction) method;
        if (hasTestAnnotation(function)) {
            return true;
        }
        final KtClassOrObject owner = KotlinHiddenFunctions.ownerOf(function);
        final String name = function.getName();
        return owner != null && name != null && name.startsWith("test")
                && !function.hasModifier(KtTokens.PRIVATE_KEYWORD) && !function.hasModifier(KtTokens.PROTECTED_KEYWORD)
                && !isOfValueClass(function) && KotlinCounts.isCommand(function) && isTestCase(owner);
    }

    /// Whether the class is a test case: `JUnitElements.isTestCase` of its node ([KotlinGraph#nodes]), or a class (not
    /// an interface, an enum or an annotation) that declares, or whose superclasses declare, a function that Java does
    /// not see with a test annotation; `false` for a class without a node (a local class, an object expression).
    static boolean isTestCase(@NotNull KtClassOrObject aClass) {
        final PsiClass node = KotlinGraph.nodes(aClass.getContainingKtFile()).get(aClass);
        if (node == null) {
            return false;
        }
        if (JUnitElements.isTestCase(node)) {
            return true;
        }
        if (node.isInterface() || node.isEnum() || node.isAnnotationType()) {
            return false;
        }
        final Set<PsiClass> visited = new HashSet<>();
        for (PsiClass current = node; current != null && visited.add(current); current = current.getSuperClass()) {
            if (current.getNavigationElement() instanceof KtClassOrObject kotlin) {
                for (final KtNamedFunction function : KotlinHiddenFunctions.declaredIn(kotlin)) {
                    if (hasTestAnnotation(function)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // A test annotation of the function itself, unless it is a member of a value class
    private static boolean hasTestAnnotation(KtNamedFunction function) {
        if (isOfValueClass(function)) {
            return false;
        }
        for (final KtAnnotationEntry entry : function.getAnnotationEntries()) {
            final KtConstructorCalleeExpression callee = entry.getCalleeExpression();
            final KtSimpleNameExpression name = callee == null ? null : callee.getConstructorReferenceExpression();
            if (name == null) {
                continue;
            }
            for (final PsiElement target : KotlinTargets.of(name)) {
                if (JUnitElements.isTestAnnotation(qualifiedName(target))) {
                    return true;
                }
            }
        }
        return false;
    }

    // The qualified name of the annotation class that a target of the name of an annotation is, or whose constructor
    // it is
    private static @Nullable String qualifiedName(PsiElement target) {
        return switch (target) {
            case PsiClass aClass -> aClass.getQualifiedName();
            case PsiMethod method when method.getContainingClass() != null ->
                    method.getContainingClass().getQualifiedName();
            case KtClassOrObject aClass -> fqName(aClass);
            case KtConstructor<?> constructor -> fqName(constructor.getContainingClassOrObject());
            default -> null;
        };
    }

    private static @Nullable String fqName(@Nullable KtClassOrObject aClass) {
        final FqName name = aClass == null ? null : aClass.getFqName();
        return name == null ? null : name.asString();
    }

    private static boolean isOfValueClass(KtNamedFunction function) {
        final KtClassOrObject owner = KotlinHiddenFunctions.ownerOf(function);
        return owner != null && (owner.hasModifier(KtTokens.VALUE_KEYWORD) || owner.hasModifier(KtTokens.INLINE_KEYWORD));
    }

    /// The assertion calls of the code of a method row ([KotlinCode]): the `KtCallExpression`s whose callee is a
    /// simple name that starts with `assert` or is `fail`, those of its lambdas and local functions included, not
    /// those inside an object expression or a local class.
    static int assertions(@NotNull KtDeclaration method) {
        final int[] count = {0};
        KotlinCode.of(method).accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtClassOrObject) {
                    // a local class or an object expression: its code is not that of the method
                    return;
                }
                if (element instanceof KtCallExpression call
                        && call.getCalleeExpression() instanceof KtSimpleNameExpression callee
                        && isAssertion(callee.getReferencedName())) {
                    count[0]++;
                }
                super.visitElement(element);
            }
        });
        return count[0];
    }

    private static boolean isAssertion(String name) {
        return name.startsWith("assert") || name.equals("fail");
    }
}
