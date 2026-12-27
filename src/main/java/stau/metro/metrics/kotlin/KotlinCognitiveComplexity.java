package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtBreakExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCatchClause;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtContinueExpression;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtIfExpression;
import org.jetbrains.kotlin.psi.KtLambdaExpression;
import org.jetbrains.kotlin.psi.KtLoopExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;
import org.jetbrains.kotlin.psi.KtThisExpression;
import org.jetbrains.kotlin.psi.KtWhenExpression;
import stau.metro.core.PartCollector;
import stau.metro.core.PartKind;

import java.util.ArrayDeque;
import java.util.Deque;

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
/// either. Nothing is resolved and the walks use no recursion.
///
/// **Recursion** is what is written as a call to the function itself, not a resolved one: a call expression whose
/// callee is a simple name equal to the name of the function, with no receiver or with `this.` (not `super.`, a safe
/// call or another receiver), and with a number of arguments that the function admits: at least its parameters
/// without a default value (a `vararg` is not required), at most all of them, no limit with a `vararg`; a trailing
/// lambda is an argument. It counts from a lambda and from a local or anonymous function, and not from a function of a
/// local class or of an object expression, as in Java. Only named functions have recursion. Accepted errors: the
/// recursion through another receiver (`child.walk()`) is not seen, a call to an overload with a compatible number of
/// arguments is counted, and a shadowing local function is not noticed.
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
        final KtCallExpression recursion = declaration instanceof KtNamedFunction function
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
                    add(parts == null ? binary : binary.getOperationReference(), PartKind.OPERATOR_SERIES, 0);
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
    private static @Nullable KtCallExpression callToItself(KtNamedFunction function) {
        final String name = function.getName();
        if (name == null) {
            return null;
        }
        final KtCallExpression[] found = {null};
        function.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element != function && isFunctionOfAClass(element)) {
                    return;
                }
                if (element instanceof KtCallExpression call && isCallToItself(call, function, name)) {
                    found[0] = call;
                    stopWalking();
                    return;
                }
                super.visitElement(element);
            }
        });
        return found[0];
    }

    // A function of a local class or of an object expression is another function, which is not recursion of ours
    private static boolean isFunctionOfAClass(PsiElement element) {
        return element instanceof KtSecondaryConstructor || element instanceof KtPropertyAccessor
                || element instanceof KtNamedFunction && element.getParent() instanceof KtClassBody;
    }

    private static boolean isCallToItself(KtCallExpression call, KtNamedFunction function, String name) {
        if (!(call.getCalleeExpression() instanceof KtNameReferenceExpression callee)
                || !name.equals(callee.getReferencedName())) {
            return false;
        }
        if (call.getParent() instanceof KtQualifiedExpression qualified && qualified.getSelectorExpression() == call
                && !(qualified instanceof KtDotQualifiedExpression
                && qualified.getReceiverExpression() instanceof KtThisExpression self && self.getLabelName() == null)) {
            return false;
        }
        return acceptsArguments(function, call.getValueArguments().size());
    }

    // Whether the function takes that number of arguments: at least its parameters without a default value, at most
    // all of them, with no upper limit with a vararg (the parameters after it are needed too, by name)
    private static boolean acceptsArguments(KtNamedFunction function, int arguments) {
        int required = 0;
        int all = 0;
        boolean vararg = false;
        for (final KtParameter parameter : function.getValueParameters()) {
            all++;
            if (parameter.isVarArg()) {
                vararg = true;
            } else if (!parameter.hasDefaultValue()) {
                required++;
            }
        }
        return arguments >= required && (vararg || arguments <= all);
    }
}
