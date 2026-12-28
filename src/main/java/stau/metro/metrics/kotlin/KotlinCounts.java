package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.KtNodeTypes;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtAnonymousInitializer;
import org.jetbrains.kotlin.psi.KtBlockExpression;
import org.jetbrains.kotlin.psi.KtBreakExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCallableDeclaration;
import org.jetbrains.kotlin.psi.KtCatchClause;
import org.jetbrains.kotlin.psi.KtClassLiteralExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstantExpression;
import org.jetbrains.kotlin.psi.KtContinueExpression;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDeclarationWithBody;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtIsExpression;
import org.jetbrains.kotlin.psi.KtLoopExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtReturnExpression;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;
import org.jetbrains.kotlin.psi.KtTypeReference;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/// The counts of a Kotlin function or class: the twins of the Java calculators of the method counts (`NumStatements`,
/// `NumExecutableStatements`, `NumBranchStatements`, `NumControlStatements`, `NumLoops`, `NumExceptionsCaught`,
/// `NumNullChecks`, `NumParameters`, `NumReturnPoints`, `NumTypeCastExpressions` and `NumTypeParameters`) and of the
/// class ones (`NumStatementsClass`, the operation sizes, `NumTypeParametersType`). The statements are those of
/// [KotlinControlFlow]. Everything is read from the tree, except the class of the exceptions caught, what a call of
/// `assert` calls and the inferred types of [KotlinTypes], and the walks use no recursion.
///
/// The code of a method row is that of [KotlinCode]: for an `<init>` row, the initialization of its class, without
/// the members of its object expressions and local classes.
///
/// A function without a body (`external`, or abstract) has nothing in it to count: the code counts are 0 for it, as
/// for a `native` method of Java. Whether an abstract function has a value is for the measure to decide.
final class KotlinCounts {

    private KotlinCounts() {
    }

    /// Every statement of the function, those of its lambdas and local and anonymous classes included.
    static int statements(@NotNull KtDeclaration method) {
        return KotlinControlFlow.counts(KotlinCode.of(method)).statements();
    }

    /// The statements that are not control statements.
    static int executableStatements(@NotNull KtDeclaration method) {
        return KotlinControlFlow.counts(KotlinCode.of(method)).executable();
    }

    /// The control statements of the function, those of its lambdas and local and anonymous classes included.
    static int controlStatements(@NotNull KtDeclaration method) {
        return KotlinControlFlow.counts(KotlinCode.of(method)).controls();
    }

    /// The `break` and `continue` of the function.
    static int branchStatements(@NotNull KtDeclaration method) {
        return count(method, element -> element instanceof KtBreakExpression
                || element instanceof KtContinueExpression);
    }

    /// The loops of the function, at any depth: `for`, `while` and `do`.
    static int loops(@NotNull KtDeclaration method) {
        return count(method, element -> element instanceof KtLoopExpression);
    }

    /// The comparisons with the `null` literal through `==`, `!=`, `===` or `!==`.
    static int nullChecks(@NotNull KtDeclaration method) {
        return count(method, element -> element instanceof KtBinaryExpression binary && isEquality(binary)
                && (isNull(binary.getLeft()) || isNull(binary.getRight())));
    }

    /// The `as`, `as?`, `is` and `!is` of the function, as Java counts the casts and the `instanceof`; not the
    /// `is T ->` condition of a `when` entry, nor the automatic casts.
    static int typeCasts(@NotNull KtDeclaration method) {
        return count(method, element -> element instanceof KtIsExpression
                || element instanceof KtBinaryExpressionWithTypeRHS cast
                && (cast.getOperationReference().getReferencedNameElementType() == KtTokens.AS_KEYWORD
                || cast.getOperationReference().getReferencedNameElementType() == KtTokens.AS_SAFE));
    }

    /// The distinct classes that the `catch` clauses of the function catch, by their qualified name, as for Java: one
    /// written in several ways (`IOException` and `java.io.IOException`, or through an alias of an import or of a type)
    /// counts once. A type that does not resolve, or that the compiler cannot ([KotlinQuestions]), is told by its text
    /// (the whitespace aside). Types are resolved only when there are several texts, since a text names one class.
    static int exceptionsCaught(@NotNull KtDeclaration method) {
        final Map<String, KtTypeReference> written = new HashMap<>();
        final KotlinCode code = KotlinCode.of(method);
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element)) {
                    return;
                }
                if (element instanceof KtCatchClause clause && clause.getCatchParameter() != null) {
                    final KtTypeReference type = clause.getCatchParameter().getTypeReference();
                    if (type != null) {
                        written.putIfAbsent(KotlinKeys.typeText(type), type);
                    }
                }
                super.visitElement(element);
            }
        });
        if (written.size() < 2) {
            return written.size();
        }
        final KotlinQuestions compiler = new KotlinQuestions(method);
        final Set<Object> classes = new HashSet<>();
        written.forEach((text, type) -> {
            final PsiElement aClass = compiler.ask(() -> KotlinTargets.classOf(type), null);
            final String name = KotlinWhenCases.qualifiedName(aClass);
            // a local class has no qualified name: it is itself
            classes.add(name != null ? name : aClass != null ? aClass : text);
        });
        return classes.size();
    }

    /// The calls of `kotlin.assert`, qualified or not, of the function; those of its lambdas, local functions and
    /// object expressions included. Only the calls written with the name `assert`, or with an alias that an import
    /// gives it ([KotlinImports#namesOf]), are resolved: one of another function or of a variable does not count, and
    /// one that does not resolve (a module without the standard library, or a function that the compiler cannot,
    /// [KotlinQuestions]) counts if it is written as that of `kotlin.assert`: not qualified and with one or two
    /// arguments.
    static int asserts(@NotNull KtDeclaration method) {
        final KotlinQuestions compiler = new KotlinQuestions(method);
        return count(method, element -> element instanceof KtCallExpression call
                && call.getCalleeExpression() instanceof KtNameReferenceExpression name
                && KotlinImports.namesOf(name).contains("assert")
                && isStandardAssert(call, compiler.ask(() -> KotlinTargets.of(name), List.of())));
    }

    // Whether the call, whose name has those targets, is of `kotlin.assert`
    private static boolean isStandardAssert(KtCallExpression call, List<PsiElement> targets) {
        if (!targets.isEmpty()) {
            return KotlinCoroutines.isFunction(targets, "kotlin", "assert");
        }
        final int arguments = call.getValueArguments().size();
        return (arguments == 1 || arguments == 2) && !(call.getParent() instanceof KtQualifiedExpression qualified
                && qualified.getSelectorExpression() == call);
    }

    /// The class literals (`X::class`) written in the arguments of the `@Throws` annotations of the declaration, by any
    /// name that the code gives the annotation (`Throws`, `kotlin.jvm.Throws`, an alias); for an `<init>` row, those of
    /// its primary constructor.
    static int exceptionsThrown(@NotNull KtDeclaration method) {
        final KtDeclaration annotated = method instanceof KtClassOrObject aClass ? aClass.getPrimaryConstructor() : method;
        if (annotated == null) {
            return 0;
        }
        final int[] count = {0};
        for (final KtAnnotationEntry entry : annotated.getAnnotationEntries()) {
            if (!KotlinImports.isNamed(entry, "Throws")) {
                continue;
            }
            entry.accept(new PsiRecursiveElementWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    if (element instanceof KtClassLiteralExpression) {
                        count[0]++;
                    }
                    super.visitElement(element);
                }
            });
        }
        return count[0];
    }

    /// The value parameters of the function or the accessor, plus the receiver of an extension and each context
    /// parameter (or unnamed context receiver) of its `context(...)` list, which are arguments of every call too: for
    /// an accessor, those of its property. Those of the primary constructor for an `<init>` row.
    static int parameters(@NotNull KtDeclaration method) {
        if (method instanceof KtClassOrObject aClass) {
            return aClass.getPrimaryConstructorParameters().size();
        }
        final int values = ((KtDeclarationWithBody) method).getValueParameters().size();
        final KtCallableDeclaration callable = method instanceof KtPropertyAccessor accessor ? accessor.getProperty()
                : (KtCallableDeclaration) method;
        return values + (callable.getReceiverTypeReference() == null ? 0 : 1)
                + callable.getContextParameters().size() + callable.getContextReceivers().size();
    }

    /// The type parameters written in the function's list; only a function can have them.
    static int typeParameters(@NotNull KtDeclaration method) {
        return method instanceof KtNamedFunction function ? function.getTypeParameters().size() : 0;
    }

    /// The type parameters written in the list of the class or interface; an object has none.
    static int classTypeParameters(@NotNull KtClassOrObject aClass) {
        return aClass.getTypeParameters().size();
    }

    /// The `return` of the function by the rule of its lambdas (see [#returns]), one more for an expression body, plus
    /// the end of a function without a value if the code can reach it; not that of an expression body (of a `set`),
    /// which is counted already. An `external` function is the `native` method of Kotlin: with no body, its end is
    /// reached.
    static int returnPoints(@NotNull KtDeclaration method) {
        if (method instanceof KtClassOrObject aClass) {
            return initializationReturnPoints(aClass);
        }
        final KtExpression body = ((KtDeclarationWithBody) method).getBodyExpression();
        int points = 0;
        if (body != null) {
            if (!(body instanceof KtBlockExpression)) {
                points++;
            }
            points += returns(method, body);
        }
        if (hasNoValue(method) && (body == null || body instanceof KtBlockExpression block
                && KotlinControlFlow.mayCompleteNormally(block, new KotlinQuestions(method)))) {
            points++;
        }
        return points;
    }

    // An `<init>` row has no value, as a constructor: the `return` of its code by the rule of its lambdas (an `init` block
    // cannot return, but a lambda in it can), plus its end if every `init` block can complete
    private static int initializationReturnPoints(KtClassOrObject aClass) {
        final KotlinQuestions compiler = new KotlinQuestions(aClass);
        int points = 0;
        boolean completes = true;
        for (final PsiElement root : KotlinCode.of(aClass).roots()) {
            points += returns(aClass, root);
            if (root instanceof KtAnonymousInitializer initializer) {
                completes = completes && KotlinControlFlow.mayCompleteNormally(initializer.getBody(), compiler);
            }
        }
        return completes ? points + 1 : points;
    }

    /// The statements of the code of the class itself: its functions, initializers and lambdas, and those of its local
    /// and anonymous classes, but not the code of its classes that have a row of their own.
    static int statements(@NotNull KtClassOrObject aClass, @NotNull Set<KtClassOrObject> rows) {
        return KotlinControlFlow.counts(aClass, element -> element != aClass && element instanceof KtClassOrObject
                && rows.contains(element)).statements();
    }

    /// The statements of each method row of the class with a body ([KotlinRows#methodsOf]), in source order.
    static @NotNull List<Integer> operationSizes(@NotNull KtClassOrObject aClass) {
        final List<Integer> sizes = new ArrayList<>();
        for (final KtDeclaration method : KotlinRows.methodsOf(aClass)) {
            if (KotlinComputations.hasBody(method)) {
                sizes.add(statements(method));
            }
        }
        return sizes;
    }

    /// The method rows that the class declares that are commands, as `void` methods are for Java: a `set`, and a
    /// function whose written type is `Unit`, or that has no written type and a block body or none, or an expression
    /// body whose inferred type is `Unit` ([KotlinTypes#returnsUnit]). A secondary constructor and the `<init>` row
    /// are neither commands nor queries, as constructors.
    static int commands(@NotNull KtClassOrObject aClass) {
        int commands = 0;
        for (final KtDeclaration method : KotlinRows.declaredMethodsOf(aClass)) {
            if (!isConstructor(method) && isCommand(method)) {
                commands++;
            }
        }
        return commands;
    }

    /// The method rows of the class that are queries: a `get`, and the functions that are not commands; among them an
    /// expression body without a written type whose type cannot be inferred.
    static int queries(@NotNull KtClassOrObject aClass) {
        int queries = 0;
        for (final KtDeclaration method : KotlinRows.declaredMethodsOf(aClass)) {
            if (!isConstructor(method) && !isCommand(method)) {
                queries++;
            }
        }
        return queries;
    }

    // A secondary constructor or an `<init>` row
    private static boolean isConstructor(KtDeclaration method) {
        return method instanceof KtSecondaryConstructor || KotlinRows.isInitRow(method);
    }

    // A method row that is not a constructor: the rule of hasNoValue, plus a written type Unit with an
    // expression body, and the inferred type of an expression body without a written type
    static boolean isCommand(KtDeclaration method) {
        if (hasNoValue(method)) {
            return true;
        }
        if (!(method instanceof KtNamedFunction function)) {
            return false;
        }
        final KtTypeReference type = function.getTypeReference();
        if (type != null) {
            return isUnit(KotlinKeys.typeText(type));
        }
        return function.hasBody() && !function.hasBlockBody() && KotlinTypes.returnsUnit(function);
    }

    // The elements of the code of the method row that the predicate accepts
    private static int count(KtDeclaration method, Predicate<PsiElement> counted) {
        final int[] count = {0};
        final KotlinCode code = KotlinCode.of(method);
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element)) {
                    return;
                }
                if (counted.test(element)) {
                    count[0]++;
                }
                super.visitElement(element);
            }
        });
        return count[0];
    }

    private static boolean isEquality(KtBinaryExpression binary) {
        final Object token = binary.getOperationToken();
        return token == KtTokens.EQEQ || token == KtTokens.EXCLEQ || token == KtTokens.EQEQEQ
                || token == KtTokens.EXCLEQEQEQ;
    }

    private static boolean isNull(@Nullable KtExpression operand) {
        return operand instanceof KtConstantExpression constant
                && constant.getNode().getElementType() == KtNodeTypes.NULL;
    }

    // The returns by the rule of "Saltos y lambdas" of the design, measured from the function: local and anonymous
    // functions, classes and object expressions are another function; inside a lambda only a `return` that leaves the
    // function counts: without a label, or with one that no lambda around it carries (`return@f`), not
    // `return@forEach`; outside one, every `return` does.
    private static int returns(KtDeclaration method, PsiElement body) {
        final int[] returns = {0};
        body.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtNamedFunction || element instanceof KtClassOrObject) {
                    return;
                }
                if (element instanceof KtReturnExpression ret && KotlinControlFlow.leaves(ret, method)) {
                    returns[0]++;
                }
                super.visitElement(element);
            }
        });
        return returns[0];
    }

    // As for Java a constructor and a void method: here a secondary constructor, a `set` and a function with a block
    // body (or none, `external`) and no written type or `Unit`
    private static boolean hasNoValue(KtDeclaration method) {
        return switch (method) {
            case KtSecondaryConstructor ignored -> true;
            case KtPropertyAccessor accessor -> accessor.isSetter();
            case KtNamedFunction function -> {
                final KtExpression body = function.getBodyExpression();
                final KtTypeReference type = function.getTypeReference();
                yield (body == null || body instanceof KtBlockExpression)
                        && (type == null || isUnit(KotlinKeys.typeText(type)));
            }
            default -> false;
        };
    }

    private static boolean isUnit(String type) {
        return type.equals("Unit") || type.equals("kotlin.Unit");
    }
}
