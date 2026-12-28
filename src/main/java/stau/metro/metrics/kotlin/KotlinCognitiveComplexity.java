package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtBreakExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCatchClause;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtContinueExpression;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtIfExpression;
import org.jetbrains.kotlin.psi.KtLambdaExpression;
import org.jetbrains.kotlin.psi.KtLoopExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;
import org.jetbrains.kotlin.psi.KtWhenExpression;
import stau.metro.core.PartCollector;
import stau.metro.core.PartKind;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/// SonarSource's cognitive complexity of a Kotlin declaration, the twin of `CognitiveComplexity` for Java. It starts
/// at 0:
///
/// - each `if`, loop, `when` and `catch` adds 1 plus the nesting level, which grows by one inside each of them (in
///   their conditions, subjects and headers as well as in their branches and bodies), inside a lambda and inside a
///   local or anonymous function, a constructor or an accessor found inside the code;
/// - each `else if` and each `else` adds 1, with no extra for nesting: an `if` with its `else if` and `else` branches
///   is a single level. An `if` used as a value counts like any other;
/// - each sequence of like logical operators adds 1: an expression of `&&` and `||` written without parentheses
///   counts each change of operator in reading order, and a parenthesized part is an expression of its own;
/// - each labelled `break@l` and `continue@l` adds 1 wherever it is written, a lambda included; a jump without label
///   never adds, and neither does a `return`, with or without label. `return@forEach` is how a lambda goes on with the
///   next element, the `continue` of the loops that Kotlin writes as calls, and SonarSource's `continue` adds nothing;
///   a labelled return ends only its own lambda or function, as a plain `return` does;
/// - a `when` is a Java `switch`: it adds 1 plus the nesting level once, whatever its entries and whether or not it
///   has an `else`, so that an exhaustive `when` without `else` counts as much as one with it;
/// - `?:` and `?.` add nothing and do not nest;
/// - a call of the function that contains the code (recursion) adds 1 once, see below.
///
/// The whole declaration is measured, the default values of its parameters included; the declaration itself does not
/// nest. The code of an `<init>` row is the initialization of its class ([KotlinCode]), whose pieces do not nest
/// either. The walks use no recursion.
///
/// **Recursion** is a call that resolves to the function itself, whatever its receiver (`fib(n - 1)`,
/// `child.walk()`), as in Java; not one to an overload or to the function that this one overrides. A named infix call
/// is a call. Only the calls written with the name of the function are resolved, so that a call through an alias of an
/// import is not seen. A call that does not resolve is none; where the compiler cannot resolve ([KotlinQuestions]), one
/// without a receiver is. It counts from a lambda and from a local or anonymous function, and not from a function of a
/// local class or of an object expression, as in Java. Only named functions have recursion.
final class KotlinCognitiveComplexity {

    private KotlinCognitiveComplexity() {
    }

    /// The cognitive complexity of the declaration; a declaration without a body gives 0.
    static int calculate(@NotNull KtDeclaration declaration) {
        return calculate(declaration, null);
    }

    /// The same value, telling the collector, if there is one, each part of it as it is counted.
    static int calculate(@NotNull KtDeclaration declaration, @Nullable PartCollector parts) {
        final KotlinCode code = KotlinCode.of(declaration);
        final ComplexityVisitor visitor = new ComplexityVisitor(code, parts);
        code.accept(visitor);
        final PsiElement recursion = declaration instanceof KtNamedFunction function
                ? callToItself(function) : null;
        if (recursion != null) {
            visitor.add(recursion, PartKind.RECURSION, 0);
        }
        return visitor.complexity;
    }

    private static final class ComplexityVisitor extends PsiRecursiveElementWalkingVisitor {

        private final KotlinCode code;
        private final @Nullable PartCollector parts;
        private int complexity = 0;

        ComplexityVisitor(KotlinCode code, @Nullable PartCollector parts) {
            this.code = code;
            this.parts = parts;
        }

        // The only place that counts, so that the parts told are the value
        private void add(PsiElement element, PartKind kind, int levels) {
            complexity += 1 + levels;
            if (parts != null) {
                parts.add(element, kind, 1 + levels, levels);
            }
        }

        // How many structures, lambdas and functions enclose the element inside the code; an `else if` is at
        // the level of the `if` that starts its chain, so that one does not enclose it.
        private int nesting(PsiElement element) {
            int level = 0;
            PsiElement child = element;
            for (PsiElement parent = element.getParent(); parent != null && !code.isBoundary(parent);
                 child = parent, parent = parent.getParent()) {
                if (nests(parent, child)) {
                    level++;
                }
            }
            return level;
        }

        private static boolean nests(PsiElement parent, PsiElement child) {
            return switch (parent) {
                case KtIfExpression expression -> !(expression.getElse() instanceof KtIfExpression elseIf
                        && elseIf.getParent() == child);
                case KtLoopExpression ignored -> true;
                case KtWhenExpression ignored -> true;
                case KtCatchClause ignored -> true;
                case KtLambdaExpression ignored -> true;
                case KtNamedFunction ignored -> true;
                case KtSecondaryConstructor ignored -> true;
                case KtPropertyAccessor ignored -> true;
                default -> false;
            };
        }

        @Override
        public void visitElement(@NotNull PsiElement element) {
            if (code.skips(element)) {
                return;
            }
            switch (element) {
                case KtIfExpression expression -> {
                    // an else if adds 1, and its branches are at the level of the first if of the chain
                    if (KotlinControlFlow.isElseIf(expression)) {
                        add(expression, PartKind.ELSE_IF, 0);
                    } else {
                        add(expression, PartKind.IF, nesting(expression));
                    }
                    final KtExpression elseBranch = expression.getElse();
                    if (elseBranch != null && !(elseBranch instanceof KtIfExpression)) {
                        add(parts == null ? elseBranch : elseOf(expression, elseBranch), PartKind.ELSE, 0);
                    }
                }
                case KtLoopExpression loop -> add(loop, PartKind.LOOP, nesting(loop));
                case KtWhenExpression expression -> add(expression, PartKind.SWITCH, nesting(expression));
                case KtCatchClause clause -> add(clause, PartKind.CATCH, nesting(clause));
                case KtBreakExpression jump -> addJump(jump, jump.getLabelName());
                case KtContinueExpression jump -> addJump(jump, jump.getLabelName());
                case KtBinaryExpression expression -> {
                    if (isLogical(expression) && !(expression.getParent() instanceof KtBinaryExpression parent
                            && isLogical(parent))) {
                        addSequences(expression);
                    }
                }
                default -> {
                }
            }
            super.visitElement(element);
        }

        private void addJump(PsiElement jump, @Nullable String label) {
            if (label != null) {
                add(jump, PartKind.LABELED_JUMP, 0);
            }
        }

        // The operators of the chain in reading order, operands that are chains without parentheses included: 1 for
        // each that differs from the one before
        private void addSequences(KtBinaryExpression top) {
            final Deque<KtBinaryExpression> pending = new ArrayDeque<>();
            IElementType previous = null;
            KtExpression current = top;
            while (true) {
                while (current instanceof KtBinaryExpression binary && isLogical(binary)) {
                    pending.push(binary);
                    current = binary.getLeft();
                }
                if (pending.isEmpty()) {
                    return;
                }
                final KtBinaryExpression binary = pending.pop();
                if (binary.getOperationToken() != previous) {
                    previous = binary.getOperationToken();
                    // Not one call with a conditional: the class that both elements extend in 2026.2 is not the one
                    // they do in 2026.3, which would not load the compiled method (./gradlew verifyClasses)
                    if (parts == null) {
                        add(binary, PartKind.OPERATOR_SERIES, 0);
                    } else {
                        add(binary.getOperationReference(), PartKind.OPERATOR_SERIES, 0);
                    }
                }
                current = binary.getRight();
            }
        }
    }

    // The keyword, where the else is in the code
    private static PsiElement elseOf(KtIfExpression expression, KtExpression elseBranch) {
        final PsiElement keyword = expression.getElseKeyword();
        return keyword == null ? elseBranch : keyword;
    }

    private static boolean isLogical(KtBinaryExpression expression) {
        return KotlinCyclomaticComplexity.isLogical(expression);
    }

    // The first call of the function to itself, if it is recursive
    private static @Nullable PsiElement callToItself(KtNamedFunction function) {
        final String name = function.getName();
        if (name == null) {
            return null;
        }
        final KotlinQuestions compiler = new KotlinQuestions(function);
        final PsiElement[] found = {null};
        function.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element != function && isFunctionOfAClass(element)) {
                    return;
                }
                final KtSimpleNameExpression called = calledName(element);
                if (called != null && name.equals(called.getReferencedName())
                        && compiler.ask(() -> KotlinTargets.of(called), byItsName(element, function))
                        .contains(function)) {
                    found[0] = element;
                    stopWalking();
                    return;
                }
                super.visitElement(element);
            }
        });
        return found[0];
    }

    // What the element calls when the compiler overflows the stack on it, which it does or not from one run to the next:
    // a call without a receiver is one of the function that has its name, so that the value is always the same
    private static List<PsiElement> byItsName(PsiElement call, KtNamedFunction function) {
        return call instanceof KtCallExpression && !(call.getParent() instanceof KtQualifiedExpression)
                ? List.of(function) : List.of();
    }

    // A function of a local class or of an object expression is another function, which is not recursion of ours
    private static boolean isFunctionOfAClass(PsiElement element) {
        return element instanceof KtSecondaryConstructor || element instanceof KtPropertyAccessor
                || element instanceof KtNamedFunction && element.getParent() instanceof KtClassBody;
    }

    // The name of the function that the element calls, if it is a call by a name: `f(1)` or a named infix call, `a f 1`
    private static @Nullable KtSimpleNameExpression calledName(PsiElement element) {
        return switch (element) {
            case KtCallExpression call ->
                    call.getCalleeExpression() instanceof KtNameReferenceExpression name ? name : null;
            case KtBinaryExpression infix when infix.getOperationToken() == KtTokens.IDENTIFIER ->
                    infix.getOperationReference();
            default -> null;
        };
    }
}
