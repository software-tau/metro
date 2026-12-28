package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.KtNodeTypes;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtConstantExpression;
import org.jetbrains.kotlin.psi.KtDoWhileExpression;
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression;
import org.jetbrains.kotlin.psi.KtExpressionWithLabel;
import org.jetbrains.kotlin.psi.KtReturnExpression;
import org.jetbrains.kotlin.psi.KtThrowExpression;
import org.jetbrains.kotlin.psi.KtWhileExpression;
import org.jetbrains.kotlin.psi.KtAnnotatedExpression;
import org.jetbrains.kotlin.psi.KtBlockExpression;
import org.jetbrains.kotlin.psi.KtBreakExpression;
import org.jetbrains.kotlin.psi.KtCatchClause;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtClassInitializer;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody;
import org.jetbrains.kotlin.psi.KtContinueExpression;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDeclarationWithBody;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFinallySection;
import org.jetbrains.kotlin.psi.KtFunctionLiteral;
import org.jetbrains.kotlin.psi.KtIfExpression;
import org.jetbrains.kotlin.psi.KtLabeledExpression;
import org.jetbrains.kotlin.psi.KtLambdaExpression;
import org.jetbrains.kotlin.psi.KtLoopExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParenthesizedExpression;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;
import org.jetbrains.kotlin.psi.KtTryExpression;
import org.jetbrains.kotlin.psi.KtValueArgument;
import org.jetbrains.kotlin.psi.KtValueArgumentList;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import org.jetbrains.kotlin.psi.KtWhenExpression;
import stau.metro.core.PartCollector;
import stau.metro.core.PartKind;

import java.util.function.Consumer;
import java.util.function.Predicate;

/// The control flow of a piece of Kotlin code that the nesting and density metrics ask, the twin of `ControlFlow`,
/// `NestingDepthCalculator`, `ConditionalNestingDepthCalculator`, `LoopNestingDepthCalculator` and
/// `ControlDensityCalculator` for Java ("Otras equivalencias" of the design). The code of a declaration is that of
/// [KotlinCode]: for an `<init>` row, the initialization of its class, whose pieces add no level, as the body of a
/// function adds none. Everything is read from the tree, except whether a `when` without `else` is exhaustive for
/// [#mayCompleteNormally], and the walks use no recursion.
final class KotlinControlFlow {

    private KotlinControlFlow() {
    }

    /// Whether the `if` is the `else` branch of another `if` (an `else if`).
    static boolean isElseIf(@NotNull KtIfExpression expression) {
        return expression.getParent() instanceof KtContainerNodeForControlStructureBody container
                && container.getParent() instanceof KtIfExpression parent && parent.getElse() == expression;
    }

    /// The deepest nesting of bodies in the declaration, as `NestingDepthCalculator` for Java. Each of these adds a
    /// level, with or without braces: the branch of an `if` and of an `else` (not an `else if`), the body of a loop,
    /// the block of a `try`, a `catch` and a `finally`, a `when`, a lambda, a local or anonymous function, a local
    /// class or object expression and its `init` blocks. An `if` adds its level also when used as a value (Java's `?:`
    /// adds none). The block of a `when` entry, the body of the declaration and the functions of a local class add
    /// none. A function without a body has depth 0.
    static int nestingDepth(@NotNull KtDeclaration declaration) {
        final KotlinCode code = KotlinCode.of(declaration);
        return maxDepth(code, element -> isLevel(element, code, true), null);
    }

    /// The same depth, telling the collector the blocks that add up to it: those of the first of the deepest places,
    /// the innermost first, each worth 1.
    static int nestingDepth(@NotNull KtDeclaration declaration, @NotNull PartCollector parts) {
        final KotlinCode code = KotlinCode.of(declaration);
        return maxDepth(code, element -> isLevel(element, code, true), level -> addLevel(level, parts));
    }

    /// The nesting depth that the quality criteria profiles use, as `NestingDepthCalculator.depthOf(method, false)`
    /// for Java: that of [#nestingDepth] without the level of a lambda, of a local or anonymous function, of a local
    /// class or object expression and of its `init` blocks; the levels inside them still count.
    static int nestingDepthWithoutNestedCode(@NotNull KtDeclaration declaration) {
        final KotlinCode code = KotlinCode.of(declaration);
        return maxDepth(code, element -> isLevel(element, code, false), null);
    }

    /// The deepest chain of `if` expressions, one inside the other; an `else if` stays at the level of its chain.
    static int conditionalNestingDepth(@NotNull KtDeclaration declaration) {
        return maxDepth(KotlinCode.of(declaration),
                element -> element instanceof KtIfExpression expression && !isElseIf(expression), null);
    }

    /// The deepest chain of loops, one inside the other.
    static int loopNestingDepth(@NotNull KtDeclaration declaration) {
        return maxDepth(KotlinCode.of(declaration), element -> element instanceof KtLoopExpression, null);
    }

    /// The control statements of a declaration and the statements they are measured against.
    record Density(int controls, int statements) {
    }

    /// The control statements of the declaration over its statements, as `ControlDensityCalculator` for Java ("Otras
    /// equivalencias" of the design).
    ///
    /// - A statement is a direct child of a block; the unbraced body of an `if`, an `else` (an `else if` is one) and a
    ///   loop; each entry of a `when` and its body if it has no braces; and an expression body. A label, an
    ///   annotation or parentheses are not one: the statement is what they wrap. The default values of parameters, the
    ///   initializers of properties and the `: this(...)` call are not statements.
    /// - A control statement is an `if`, `for`, `while`, `do`, `try`, `when`, an entry of a `when` (the `else` one too),
    ///   `break` and `continue`, wherever written. Not `catch`, `return`, `throw` or `?:`.
    /// - A control statement that is not a statement by the first rule (`val y = x ?: continue`, an `if` used as a
    ///   value, an expression body) adds 1 to the statements, as a Java switch expression does, so that the density
    ///   never exceeds 1.
    static @NotNull Density density(@NotNull KtDeclaration declaration) {
        final Counts counts = counts(KotlinCode.of(declaration));
        return new Density(counts.controls(), counts.statements() + counts.outside());
    }

    /// The statements of a piece of code and its control statements, counted by the rules of [#density]: `statements`
    /// are the statements as such, `controls` every control statement and `outside` those that are not statements
    /// (they are counted in `controls` but not in `statements`).
    record Counts(int statements, int controls, int outside) {

        /// The statements that are not control statements: the executable ones.
        int executable() {
            return statements - (controls - outside);
        }
    }

    /// The statements and control statements of the code under the root, not entering the elements that the
    /// predicate accepts.
    static @NotNull Counts counts(@NotNull PsiElement root, @NotNull Predicate<PsiElement> skip) {
        final DensityVisitor visitor = new DensityVisitor(skip);
        root.accept(visitor);
        return new Counts(visitor.statements, visitor.controls, visitor.outside);
    }

    /// The statements and control statements of the code of a method row.
    static @NotNull Counts counts(@NotNull KotlinCode code) {
        final DensityVisitor visitor = new DensityVisitor(code::skips);
        code.accept(visitor);
        return new Counts(visitor.statements, visitor.controls, visitor.outside);
    }

    // The deepest nesting of the elements that the predicate accepts, each counted with those that enclose it. The
    // consumer, if there is one, gets the first of the deepest ones and those that enclose it, the innermost first
    private static int maxDepth(KotlinCode code, Predicate<PsiElement> counts, @Nullable Consumer<PsiElement> chain) {
        final int[] max = {0};
        final PsiElement[] innermost = {null};
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element)) {
                    return;
                }
                if (!code.isBoundary(element) && counts.test(element)) {
                    int depth = 1;
                    for (PsiElement parent = element.getParent(); parent != null && !code.isBoundary(parent);
                         parent = parent.getParent()) {
                        if (counts.test(parent)) {
                            depth++;
                        }
                    }
                    if (depth > max[0]) {
                        max[0] = depth;
                        innermost[0] = element;
                    }
                }
                super.visitElement(element);
            }
        });
        if (chain != null) {
            for (PsiElement element = innermost[0]; element != null && !code.isBoundary(element);
                 element = element.getParent()) {
                if (counts.test(element)) {
                    chain.accept(element);
                }
            }
        }
        return max[0];
    }

    // The part for a level of `isLevel`: the statement whose body it is, or the element itself
    private static void addLevel(PsiElement level, PartCollector parts) {
        switch (level) {
            case KtWhenExpression ignored -> parts.add(level, PartKind.SWITCH, 1, 0);
            case KtLambdaExpression ignored -> parts.add(level, PartKind.LAMBDA, 1, 0);
            case KtClassOrObject ignored -> parts.add(level, PartKind.LOCAL_CLASS, 1, 0);
            case KtNamedFunction ignored -> parts.add(level, PartKind.LOCAL_FUNCTION, 1, 0);
            default -> addBody(level, parts);
        }
    }

    private static void addBody(PsiElement body, PartCollector parts) {
        final PsiElement parent = body.getParent();
        final PsiElement owner = parent instanceof KtContainerNodeForControlStructureBody ? parent.getParent() : parent;
        switch (owner) {
            case KtIfExpression expression when body == expression.getElse() -> {
                final PsiElement keyword = expression.getElseKeyword();
                parts.add(keyword == null ? body : keyword, PartKind.ELSE, 1, 0);
            }
            case KtIfExpression expression ->
                    parts.add(expression, isElseIf(expression) ? PartKind.ELSE_IF : PartKind.IF, 1, 0);
            case KtLoopExpression loop -> parts.add(loop, PartKind.LOOP, 1, 0);
            case KtTryExpression expression -> parts.add(expression, PartKind.TRY, 1, 0);
            case KtCatchClause clause -> parts.add(clause, PartKind.CATCH, 1, 0);
            case KtFinallySection section -> parts.add(section, PartKind.FINALLY, 1, 0);
            case KtClassInitializer initializer -> parts.add(initializer, PartKind.INITIALIZER, 1, 0);
            case null, default -> parts.add(body, PartKind.BLOCK, 1, 0);
        }
    }

    // `nestedCode`: whether a lambda, a local or anonymous function, a local class or object expression and its `init`
    // blocks add a level
    private static boolean isLevel(PsiElement element, KotlinCode code, boolean nestedCode) {
        if (code.isBoundary(element)) {
            return false;
        }
        if (element instanceof KtWhenExpression) {
            return true;
        }
        if (element instanceof KtLambdaExpression || element instanceof KtClassOrObject) {
            return nestedCode;
        }
        final PsiElement parent = element.getParent();
        if (element instanceof KtNamedFunction) {
            return nestedCode && !(parent instanceof KtClassBody);
        }
        final PsiElement owner = parent instanceof KtContainerNodeForControlStructureBody ? parent.getParent() : parent;
        return switch (owner) {
            case KtIfExpression expression -> element == expression.getThen()
                    || element == expression.getElse() && !(element instanceof KtIfExpression);
            case KtLoopExpression loop -> element == loop.getBody();
            case KtTryExpression expression -> element == expression.getTryBlock();
            case KtCatchClause clause -> element == clause.getCatchBody();
            case KtFinallySection section -> element == section.getFinalExpression();
            // the init block of a local class or object expression, not one of the initialization of the row
            case KtClassInitializer initializer -> nestedCode && element == initializer.getBody()
                    && !code.isBoundary(initializer);
            case null, default -> false;
        };
    }

    private static final class DensityVisitor extends PsiRecursiveElementWalkingVisitor {

        private int controls = 0;
        private int statements = 0;
        // control statements that are not statements
        private int outside = 0;
        private final Predicate<PsiElement> skip;

        DensityVisitor(Predicate<PsiElement> skip) {
            this.skip = skip;
        }

        // a control statement; the entries of a when are statements always
        private void control(PsiElement element) {
            controls++;
            if (!isStatement(element)) {
                outside++;
            }
        }

        private void unbraced(@Nullable KtExpression body) {
            if (body != null && !(unwrap(body) instanceof KtBlockExpression)) {
                statements++;
            }
        }

        @Override
        public void visitElement(@NotNull PsiElement element) {
            if (skip.test(element)) {
                return;
            }
            switch (element) {
                case KtBlockExpression block -> statements += block.getStatements().size();
                case KtIfExpression expression -> {
                    control(expression);
                    unbraced(expression.getThen());
                    unbraced(expression.getElse());
                }
                case KtLoopExpression loop -> {
                    control(loop);
                    unbraced(loop.getBody());
                }
                case KtWhenEntry entry -> {
                    controls++;
                    statements++;
                    unbraced(entry.getExpression());
                }
                case KtWhenExpression expression -> control(expression);
                case KtTryExpression expression -> control(expression);
                case KtBreakExpression expression -> control(expression);
                case KtContinueExpression expression -> control(expression);
                case KtFunctionLiteral ignored -> {
                }
                case KtDeclarationWithBody function -> {
                    if (function.hasBody() && !function.hasBlockBody()) {
                        statements++;
                    }
                }
                default -> {
                }
            }
            super.visitElement(element);
        }
    }

    /// Whether the expression, taken as a statement, can complete normally: the twin of `ControlFlow.mayCompleteNormally`
    /// with `when` in place of `switch`, `for` for the foreach and the `catch` bodies of a `try`. A jump (`return`,
    /// `throw`, `break`, `continue`) cannot; a loop whose condition is the literal `true` only through a `break` that
    /// exits it; a block through its statements; an `if` with `else` through either branch; a `try` through its block
    /// or a catch, and only if its `finally` can; a `when` through an entry that can, or because no entry matches: it
    /// has no `else` and is not exhaustive ([KotlinTypes#isExhaustiveWithoutElse], as a `when` over an enum, a sealed
    /// type or a `Boolean` with a branch for each is); a call whose type is `Nothing` (`error("x")`, `TODO()`) cannot,
    /// as it never returns ([KotlinTypes#neverReturns]). A label, an annotation and parentheses are what they wrap.
    /// `null`, for no statement, completes. An `else if` chain is walked with a loop.
    ///
    /// Whether a `when` is exhaustive is asked to the Analysis API, only when no entry of a `when` with a subject and
    /// without `else` completes, and so is the type of a call: never on the EDT (see [KotlinTypes]). A call returns if
    /// the compiler cannot resolve the names of the declaration (`compiler`).
    static boolean mayCompleteNormally(@Nullable KtExpression statement, @NotNull KotlinQuestions compiler) {
        KtExpression current = statement;
        while (true) {
            switch (current) {
                case null -> {
                    return true;
                }
                case KtParenthesizedExpression parenthesized -> current = parenthesized.getExpression();
                case KtAnnotatedExpression annotated -> current = annotated.getBaseExpression();
                case KtLabeledExpression labeled -> current = labeled.getBaseExpression();
                case KtReturnExpression ignored -> {
                    return false;
                }
                case KtThrowExpression ignored -> {
                    return false;
                }
                case KtBreakExpression ignored -> {
                    return false;
                }
                case KtContinueExpression ignored -> {
                    return false;
                }
                case KtBlockExpression block -> {
                    return blockMayCompleteNormally(block, compiler);
                }
                case KtIfExpression expression -> {
                    if (expression.getElse() == null || mayCompleteNormally(expression.getThen(), compiler)) {
                        return true;
                    }
                    current = expression.getElse();
                }
                case KtWhileExpression loop -> {
                    return !isConstantTrue(loop.getCondition()) || isExitedByBreak(loop);
                }
                case KtDoWhileExpression loop -> {
                    return doWhileMayCompleteNormally(loop, compiler);
                }
                case KtTryExpression expression -> {
                    return tryMayCompleteNormally(expression, compiler);
                }
                case KtWhenExpression expression -> {
                    return whenMayCompleteNormally(expression, compiler);
                }
                case KtCallExpression call -> {
                    return !compiler.ask(() -> KotlinTypes.neverReturns(call), false);
                }
                case KtDotQualifiedExpression call when call.getSelectorExpression() instanceof KtCallExpression -> {
                    return !compiler.ask(() -> KotlinTypes.neverReturns(call), false);
                }
                default -> {
                    return true;
                }
            }
        }
    }

    // Whether the statements of the block can all be completed
    private static boolean blockMayCompleteNormally(KtBlockExpression block, KotlinQuestions compiler) {
        for (final KtExpression statement : block.getStatements()) {
            if (!mayCompleteNormally(statement, compiler)) {
                return false;
            }
        }
        return true;
    }

    // The body completes, or a continue goes back to the condition; then the condition must be able to be false
    private static boolean doWhileMayCompleteNormally(KtDoWhileExpression loop, KotlinQuestions compiler) {
        final KtExpression body = loop.getBody();
        final boolean reachesCondition = mayCompleteNormally(body, compiler) || isContinued(loop);
        return reachesCondition && !isConstantTrue(loop.getCondition()) || isExitedByBreak(loop);
    }

    private static boolean tryMayCompleteNormally(KtTryExpression expression, KotlinQuestions compiler) {
        final KtFinallySection finallySection = expression.getFinallyBlock();
        if (finallySection != null && !mayCompleteNormally(finallySection.getFinalExpression(), compiler)) {
            return false;
        }
        if (mayCompleteNormally(expression.getTryBlock(), compiler)) {
            return true;
        }
        for (final KtCatchClause clause : expression.getCatchClauses()) {
            if (mayCompleteNormally(clause.getCatchBody(), compiler)) {
                return true;
            }
        }
        return false;
    }

    // An entry completes, or no entry matches: the when has no `else` and is not exhaustive. The compiler is asked
    // last, only when no entry completes
    private static boolean whenMayCompleteNormally(KtWhenExpression expression, KotlinQuestions compiler) {
        boolean hasElse = false;
        for (final KtWhenEntry entry : expression.getEntries()) {
            if (mayCompleteNormally(entry.getExpression(), compiler)) {
                return true;
            }
            hasElse |= entry.isElse();
        }
        return !hasElse && !KotlinTypes.isExhaustiveWithoutElse(expression);
    }

    // Only the literal, with or without parentheses: nothing is resolved, so a constant is not evaluated
    private static boolean isConstantTrue(@Nullable KtExpression condition) {
        KtExpression current = condition;
        while (current instanceof KtParenthesizedExpression parenthesized) {
            current = parenthesized.getExpression();
        }
        return current instanceof KtConstantExpression constant
                && constant.getNode().getElementType() == KtNodeTypes.BOOLEAN_CONSTANT
                && "true".equals(constant.getText());
    }

    // Whether a break inside the loop exits it
    private static boolean isExitedByBreak(KtLoopExpression loop) {
        return hasJumpTo(loop, KtBreakExpression.class);
    }

    // Whether a continue inside the loop goes on with it
    private static boolean isContinued(KtLoopExpression loop) {
        return hasJumpTo(loop, KtContinueExpression.class);
    }

    // Walks the loop, lambdas included (a break or a continue inside a lambda leaves or repeats the loop outside it,
    // "Saltos y lambdas" of the design, as `Reductions.jumps` takes them) but not the local and anonymous functions
    // nor the classes inside it, which cannot jump out of it
    private static boolean hasJumpTo(KtLoopExpression loop, Class<? extends KtExpressionWithLabel> kind) {
        final boolean[] found = {false};
        loop.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (kind.isInstance(element) && loopOf((KtExpressionWithLabel) element) == loop) {
                    found[0] = true;
                    stopWalking();
                } else if (!(element instanceof KtNamedFunction || element instanceof KtClassOrObject)) {
                    super.visitElement(element);
                }
            }
        });
        return found[0];
    }

    /// The loop that a `break` or a `continue` leaves or repeats: the closest one, or that of its label; `null` in code
    /// that does not compile.
    static @Nullable KtLoopExpression loopOf(@NotNull KtExpressionWithLabel jump) {
        final String label = jump.getLabelName();
        for (PsiElement parent = jump.getParent(); parent != null; parent = parent.getParent()) {
            if (label == null) {
                if (parent instanceof KtLoopExpression closest) {
                    return closest;
                }
            } else if (parent instanceof KtLabeledExpression labeled && label.equals(labeled.getLabelName())) {
                return unwrap(labeled.getBaseExpression()) instanceof KtLoopExpression loop ? loop : null;
            }
        }
        return null;
    }

    /// Whether the `return` leaves `outer`, the function or a piece of its code that holds it, and not only a lambda
    /// inside `outer`: it has no label, or no lambda between them carries its label ([#labelOf]), which is then that of
    /// the function (`return@f`) or of a lambda around `outer`. A `return` of a local or an anonymous function inside
    /// `outer` is not to be asked about: it never leaves that function.
    static boolean leaves(@NotNull KtReturnExpression ret, @NotNull PsiElement outer) {
        final String label = ret.getLabelName();
        if (label == null) {
            return true;
        }
        for (PsiElement parent = ret.getParent(); parent != null && parent != outer; parent = parent.getParent()) {
            if (parent instanceof KtLambdaExpression lambda && label.equals(labelOf(lambda))) {
                return false;
            }
        }
        return true;
    }

    // The label that a lambda carries: the one written before it (`l@{ }`) or else the name of the call that takes it
    // as an argument (`forEach { }`, `forEach({ })`, `xs forEach { }`); null for any other lambda
    private static @Nullable String labelOf(KtLambdaExpression lambda) {
        PsiElement argument = lambda;
        while (argument.getParent() instanceof KtParenthesizedExpression
                || argument.getParent() instanceof KtAnnotatedExpression) {
            argument = argument.getParent();
        }
        return switch (argument.getParent()) {
            case KtLabeledExpression labeled -> labeled.getLabelName();
            case KtBinaryExpression infix when infix.getOperationToken() == KtTokens.IDENTIFIER ->
                    infix.getOperationReference().getReferencedName();
            case KtValueArgument value -> {
                final PsiElement call = value.getParent() instanceof KtValueArgumentList list ? list.getParent()
                        : value.getParent();
                yield call instanceof KtCallExpression expression
                        && expression.getCalleeExpression() instanceof KtSimpleNameExpression name
                        ? name.getReferencedName() : null;
            }
            case null, default -> null;
        };
    }

    private static @Nullable KtExpression unwrap(@Nullable KtExpression expression) {
        KtExpression current = expression;
        while (true) {
            switch (current) {
                case KtParenthesizedExpression parenthesized -> current = parenthesized.getExpression();
                case KtAnnotatedExpression annotated -> current = annotated.getBaseExpression();
                case KtLabeledExpression labeled -> current = labeled.getBaseExpression();
                case null, default -> {
                    return current;
                }
            }
        }
    }

    // Whether the control statement is a statement by the rules of the design: the child of a block, the unbraced body
    // of an if, else or loop, or the body of a when entry (an expression body is not, here)
    private static boolean isStatement(PsiElement element) {
        PsiElement top = element;
        while (top.getParent() instanceof KtLabeledExpression || top.getParent() instanceof KtAnnotatedExpression
                || top.getParent() instanceof KtParenthesizedExpression) {
            top = top.getParent();
        }
        final PsiElement parent = top.getParent();
        return switch (parent) {
            case KtBlockExpression ignored -> true;
            case KtWhenEntry entry -> entry.getExpression() == top;
            case KtContainerNodeForControlStructureBody container -> switch (container.getParent()) {
                case KtIfExpression expression -> expression.getThen() == top || expression.getElse() == top;
                case KtLoopExpression loop -> loop.getBody() == top;
                case null, default -> false;
            };
            case null, default -> false;
        };
    }
}
