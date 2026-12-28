package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstructor;
import org.jetbrains.kotlin.psi.KtConstructorCalleeExpression;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;
import stau.metro.metrics.psi.JUnitElements;
import stau.metro.metrics.psi.TestCalls;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/// The JUnit elements of Kotlin code, told by what Java sees of it: the definition is that of [JUnitElements], applied
/// to the method and the class that Java sees ([KotlinGraph]). Only the tree is read, and the annotations are those of
/// the light classes; the call of an assertion is told by its name or, for the few that do not start with `assert`, by
/// what it resolves to ([TestCalls]), as in Java.
///
/// A function that Java does not see ([KotlinHiddenFunctions]) gets the same definition from the Kotlin PSI: its own
/// test annotations, resolved by [KotlinTargets]; or, JUnit 3 style, not private or protected, returning `Unit`
/// ([KotlinCounts#isCommand]), with a name that starts with `test`, in a test case. A member of a `value class` is
/// never a test method, as JUnit cannot create the class.
///
/// Kotest and Spek tests are lambdas, not methods: [KotlinSpecs] counts them for their class, and a spec with tests is
/// a test case ([#isTestCase]). Kotest's assertions (`x shouldBe 2`) are recognised by package, also in JUnit tests.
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
                && !isOfValueClass(function) && KotlinCounts.isCommand(function) && isJUnitTestCase(owner);
    }

    /// Whether the class is a test case: a JUnit test case ([#isJUnitTestCase]), or a Kotest or Spek spec with at
    /// least one test ([KotlinSpecs]).
    static boolean isTestCase(@NotNull KtClassOrObject aClass) {
        return isJUnitTestCase(aClass) || KotlinSpecs.of(aClass).tests() > 0;
    }

    /// Whether the class is a JUnit test case: `JUnitElements.isTestCase` of its node ([KotlinGraph#nodes]), or a
    /// class (not an interface, an enum or an annotation) that declares, or whose superclasses declare, a function that
    /// Java does not see with a test annotation, or a `@Nested` class like that; `false` for a class without a node (a
    /// local class, an object expression) and for a `@Nested` class, which is part of its outer class. The functions
    /// named `test...` of a spec are not JUnit 3 tests.
    private static boolean isJUnitTestCase(@NotNull KtClassOrObject aClass) {
        final PsiClass node = KotlinGraph.nodes(aClass.getContainingKtFile()).get(aClass);
        if (node == null || JUnitElements.isNested(node)) {
            return false;
        }
        return JUnitElements.isTestCase(node) || hasHiddenTests(aClass, node);
    }

    /// The `@Nested` classes ([JUnitElements#isNested]) that the class declares, in document order: part of it for the
    /// test metrics.
    static @NotNull List<KtClassOrObject> nestedClasses(@NotNull KtClassOrObject aClass) {
        final List<KtClassOrObject> nested = new ArrayList<>();
        final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes(aClass.getContainingKtFile());
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtClassOrObject inner && JUnitElements.isNested(nodes.get(inner))) {
                nested.add(inner);
            }
        }
        return nested;
    }

    // A function that Java does not see with a test annotation, declared by the class, by one of its superclasses or
    // by one of its nested classes
    private static boolean hasHiddenTests(KtClassOrObject aClass, PsiClass node) {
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
        final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes(aClass.getContainingKtFile());
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtClassOrObject inner && JUnitElements.isNested(nodes.get(inner))
                    && hasHiddenTests(inner, nodes.get(inner))) {
                return true;
            }
        }
        return false;
    }

    // A test annotation of the function itself, unless it is a member of a value class
    private static boolean hasTestAnnotation(KtNamedFunction function) {
        return hasAnnotation(function, JUnitElements::isTestAnnotation);
    }

    // An annotation of the function itself, whose qualified name `accepted` accepts, unless it is a member of a value
    // class
    private static boolean hasAnnotation(KtNamedFunction function, Predicate<String> accepted) {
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
                if (accepted.test(qualifiedName(target))) {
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

    /// The test cases that a test method row stands for, as `JUnitElements.testCount` does for Java: 0 if it is not a
    /// test method ([#isTestMethod]), 1 if it is, and, for a `@TestFactory` function, the number of
    /// `DynamicTest.dynamicTest(...)` calls written in it, at least 1.
    static int testCount(@NotNull KtDeclaration method) {
        if (!isTestMethod(method)) {
            return 0;
        }
        if (!isTestFactory(method)) {
            return 1;
        }
        return Math.max(1, countCalls(KotlinCode.of(method)::accept, KotlinTests::isDynamicTest));
    }

    private static boolean isTestFactory(KtDeclaration method) {
        final PsiMethod java = KotlinGraph.methodOf(method);
        if (java != null) {
            return java.hasAnnotation("org.junit.jupiter.api.TestFactory");
        }
        return method instanceof KtNamedFunction function
                && hasAnnotation(function, JUnitElements::isTestFactoryAnnotation);
    }

    /// The assertion calls of the code of a method row ([KotlinCode]): see [#assertionsIn].
    static int assertions(@NotNull KtDeclaration method) {
        return countCalls(KotlinCode.of(method)::accept, KotlinTests::isAssertion);
    }

    /// The assertion calls of a piece of code: the `KtCallExpression`s whose callee is a simple name that starts with
    /// `assert` or is `fail`, or that call a method recognised by its qualified name or package ([TestCalls]), and
    /// the infix calls (`x shouldBe 2`) recognised the same way; those of its lambdas, local functions, object
    /// expressions and local classes included. The function `assertEquals` that an import calls `eq` has both names
    /// ([KotlinImports#namesOf]).
    static int assertionsIn(@NotNull PsiElement code) {
        return countCalls(code::accept, KotlinTests::isAssertion);
    }

    // The calls that `counted` accepts in the code that `code` walks with a visitor
    private static int countCalls(Consumer<PsiElementVisitor> code, Predicate<KtExpression> counted) {
        final int[] count = {0};
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtExpression expression && counted.test(expression)) {
                    count[0]++;
                }
                super.visitElement(element);
            }
        });
        return count[0];
    }

    // A call or an infix call whose name tells an assertion, or that resolves to one
    private static boolean isAssertion(KtExpression expression) {
        final KtSimpleNameExpression callee = switch (expression) {
            case KtCallExpression call when call.getCalleeExpression() instanceof KtSimpleNameExpression name -> name;
            case KtBinaryExpression binary when binary.getOperationToken() == KtTokens.IDENTIFIER ->
                    binary.getOperationReference();
            default -> null;
        };
        if (callee == null) {
            return false;
        }
        final Set<String> names = KotlinImports.namesOf(callee);
        return names.stream().anyMatch(TestCalls::isAssertionName)
                || names.stream().anyMatch(TestCalls::mayBeAssertion)
                && calls(expression, TestCalls::isAssertionMethod);
    }

    private static boolean isDynamicTest(KtExpression expression) {
        return expression instanceof KtCallExpression call
                && call.getCalleeExpression() instanceof KtSimpleNameExpression callee
                && KotlinImports.namesOf(callee).stream().anyMatch(TestCalls::mayBeDynamicTest)
                && calls(call, TestCalls::isDynamicTestMethod);
    }

    // Whether one of the functions that the call calls has a qualified name that `accepted` accepts
    private static boolean calls(KtExpression call, Predicate<String> accepted) {
        for (final KotlinTargets.Called target : KotlinTargets.called(call)) {
            final String name = switch (target.declaration()) {
                case PsiMethod method -> TestCalls.qualifiedName(method);
                case KtNamedFunction function -> fqName(function);
                default -> null;
            };
            if (name != null && accepted.test(name)) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable String fqName(KtNamedFunction function) {
        final FqName name = function.getFqName();
        return name == null ? null : name.asString();
    }
}
