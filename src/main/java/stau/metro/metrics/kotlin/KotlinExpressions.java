package stau.metro.metrics.kotlin;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.tree.TokenSet;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.KtNodeTypes;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtAnnotatedExpression;
import org.jetbrains.kotlin.psi.KtAnonymousInitializer;
import org.jetbrains.kotlin.psi.KtArrayAccessExpression;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS;
import org.jetbrains.kotlin.psi.KtBlockExpression;
import org.jetbrains.kotlin.psi.KtBlockStringTemplateEntry;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression;
import org.jetbrains.kotlin.psi.KtCatchClause;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression;
import org.jetbrains.kotlin.psi.KtConstantExpression;
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall;
import org.jetbrains.kotlin.psi.KtContainerNodeForControlStructureBody;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDoubleColonExpression;
import org.jetbrains.kotlin.psi.KtForExpression;
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry;
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFinallySection;
import org.jetbrains.kotlin.psi.KtFunction;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtFunctionLiteral;
import org.jetbrains.kotlin.psi.KtIfExpression;
import org.jetbrains.kotlin.psi.KtInstanceExpressionWithLabel;
import org.jetbrains.kotlin.psi.KtIsExpression;
import org.jetbrains.kotlin.psi.KtLabeledExpression;
import org.jetbrains.kotlin.psi.KtLambdaExpression;
import org.jetbrains.kotlin.psi.KtLoopExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression;
import org.jetbrains.kotlin.psi.KtParenthesizedExpression;
import org.jetbrains.kotlin.psi.KtPostfixExpression;
import org.jetbrains.kotlin.psi.KtPrefixExpression;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateEntry;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtThisExpression;
import org.jetbrains.kotlin.psi.KtSuperExpression;
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry;
import org.jetbrains.kotlin.psi.KtTryExpression;
import org.jetbrains.kotlin.psi.KtTypeAlias;
import org.jetbrains.kotlin.psi.KtTypeConstraintList;
import org.jetbrains.kotlin.psi.KtTypeParameter;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtValueArgumentName;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import org.jetbrains.kotlin.psi.KtWhenExpression;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/// `method.expressions` for Kotlin: the table "Expresiones" of the design, twin of `NumExpressionsCalculator`. Every
/// expression counts with its sub-expressions; a compile-time constant counts once and is not looked into; the name
/// of a called function, a class or package used as a qualifier and the annotations do not count. The supertype call
/// with arguments of a class header counts, as the `super(...)` that a constructor of Java writes. The walk uses no
/// recursion, nor does the check of a constant.
final class KotlinExpressions {

    private KotlinExpressions() {
    }

    /// The expressions of the code of the method row ([KotlinCode]): its declaration, default values of parameters
    /// included, or the initialization of the class for an `<init>` row.
    static int count(@NotNull KtDeclaration method) {
        final KotlinCode code = KotlinCode.of(method);
        final Counter counter = new Counter(code);
        code.accept(counter);
        return counter.expressions;
    }

    /// Whether the name, which resolves to the target, is the `entries` of an enum: a property that is not written
    /// anywhere, so what its reference gives is the enum.
    static boolean isEntriesOfEnum(@NotNull KtNameReferenceExpression name, @NotNull PsiElement target) {
        return "entries".equals(name.getReferencedName())
                && (target instanceof KtClass kotlin && kotlin.isEnum()
                || target instanceof PsiClass java && java.isEnum());
    }

    private static final class Counter extends PsiRecursiveElementWalkingVisitor {

        private final KotlinCode code;
        // the walk visits an expression after the check of the one that contains it, so each is decided once
        private final Constants constants = new Constants();
        private int expressions = 0;

        private Counter(KotlinCode code) {
            this.code = code;
        }

        @Override
        public void visitElement(@NotNull PsiElement element) {
            if (element instanceof KtAnnotationEntry || element instanceof KtTypeReference
                    || element instanceof KtTypeConstraintList || code.skips(element)) {
                return;
            }
            if (counts(element)) {
                expressions++;
                if (element instanceof KtExpression expression && constants.isConstant(expression)) {
                    return;
                }
            }
            super.visitElement(element);
        }

        private boolean counts(PsiElement element) {
            return switch (element) {
                case KtConstantExpression ignored -> true;
                case KtStringTemplateExpression ignored -> true;
                case KtNameReferenceExpression name -> isValue(name);
                case KtQualifiedExpression qualified -> !namesAClass(qualified);
                case KtCallExpression call -> !isSelector(call);
                case KtConstructorDelegationCall delegation -> !delegation.isImplicit();
                case KtSuperTypeCallEntry entry ->
                        KotlinCalls.isCall(entry) && !KotlinCalls.isOfObjectExpression(entry);
                // the constant that a chain starts with counts, although it is one of the inner ones
                case KtBinaryExpression binary -> !isInnerOfAChain(binary) || constants.isConstant(binary);
                case KtPrefixExpression ignored -> true;
                case KtPostfixExpression ignored -> true;
                case KtIsExpression ignored -> true;
                case KtBinaryExpressionWithTypeRHS ignored -> true;
                case KtParenthesizedExpression ignored -> true;
                case KtArrayAccessExpression ignored -> true;
                case KtThisExpression ignored -> true;
                case KtSuperExpression ignored -> true;
                case KtLambdaExpression ignored -> true;
                case KtObjectLiteralExpression ignored -> true;
                case KtDoubleColonExpression ignored -> true;
                case KtCollectionLiteralExpression ignored -> true;
                case KtNamedFunction function -> !code.isBoundary(function) && function.getName() == null;
                case KtIfExpression ignored -> isUsedAsValue(element);
                case KtWhenExpression ignored -> isUsedAsValue(element);
                case KtTryExpression ignored -> isUsedAsValue(element);
                default -> false;
            };
        }

        // a name that is a value: not the called name, the selector of `a.b`, the name of an argument, `this` or
        // `super` (their reference), the name of `::f`, and not a class, object or package that qualifies
        private boolean isValue(KtNameReferenceExpression name) {
            final PsiElement parent = name.getParent();
            if (parent instanceof KtCallExpression call && call.getCalleeExpression() == name
                    || parent instanceof KtValueArgumentName
                    || parent instanceof KtInstanceExpressionWithLabel
                    || parent instanceof KtCallableReferenceExpression reference
                    && reference.getCallableReference() == name
                    || parent instanceof KtQualifiedExpression qualified && qualified.getSelectorExpression() == name) {
                return false;
            }
            return !(isReceiver(name) && namesAClass(name));
        }

        // the receiver of a qualified expression or of `::`
        private static boolean isReceiver(KtExpression expression) {
            final PsiElement parent = expression.getParent();
            return parent instanceof KtQualifiedExpression qualified && qualified.getReceiverExpression() == expression
                    || parent instanceof KtDoubleColonExpression reference
                    && reference.getReceiverExpression() == expression;
        }

        // whether a receiver names a class, an object, a type parameter (`T::class`) or a package: its last name
        // resolves to one
        private static boolean namesAClass(KtExpression expression) {
            if (!isReceiver(expression)) {
                return false;
            }
            final KtExpression name = expression instanceof KtQualifiedExpression qualified
                    ? qualified.getSelectorExpression() : expression;
            if (!(name instanceof KtNameReferenceExpression reference)) {
                return false;
            }
            for (final PsiElement target : KotlinTargets.of(reference)) {
                if (target instanceof KtEnumEntry || isEntriesOfEnum(reference, target)) {
                    continue;
                }
                if (target instanceof KtClassOrObject || target instanceof KtTypeAlias
                        || target instanceof KtTypeParameter || target instanceof PsiClass
                        || target instanceof PsiPackage) {
                    return true;
                }
            }
            return false;
        }

        private static boolean isSelector(KtExpression expression) {
            return expression.getParent() instanceof KtQualifiedExpression qualified
                    && qualified.getSelectorExpression() == expression;
        }

        // `a + b + c` is one expression, as the polyadic expression of Java: the binary expressions that are the left
        // operand of one with the same operator are not another; a named infix call is never a chain
        private static boolean isInnerOfAChain(KtBinaryExpression binary) {
            return binary.getOperationToken() != KtTokens.IDENTIFIER
                    && binary.getParent() instanceof KtBinaryExpression outer && outer.getLeft() == binary
                    && outer.getOperationToken() == binary.getOperationToken();
        }

        // `if`, `when` and `try` are an expression only when their value is used. The walk climbs through what passes
        // the value on (the last statement of a block, a branch) up to what uses it or what discards it. A lambda that
        // returns `Unit` discards its last statement; its type is asked only here, for the few that end in one of them.
        private static boolean isUsedAsValue(PsiElement start) {
            PsiElement current = start;
            while (true) {
                final PsiElement parent = current.getParent();
                switch (parent) {
                    case KtBlockExpression block -> {
                        if (block.getStatements().getLast() != current) {
                            return false;
                        }
                        final PsiElement owner = block.getParent();
                        if (owner instanceof KtFunctionLiteral lambda) {
                            return !KotlinTypes.returnsUnit(lambda);
                        }
                        if (owner instanceof KtNamedFunction || owner instanceof KtAnonymousInitializer
                                || owner instanceof KtDeclaration && !(owner instanceof KtClassOrObject)
                                && !(owner instanceof KtProperty)) {
                            return false;
                        }
                        current = block;
                    }
                    case KtContainerNodeForControlStructureBody container -> {
                        final PsiElement owner = container.getParent();
                        if (owner instanceof KtLoopExpression) {
                            return false;
                        }
                        current = owner;
                    }
                    case KtWhenEntry entry -> {
                        if (entry.getExpression() != current) {
                            return true;
                        }
                        current = entry.getParent();
                    }
                    case KtCatchClause clause -> current = clause.getParent();
                    case KtTryExpression ignored -> current = parent;
                    case KtFinallySection ignored -> {
                        return false;
                    }
                    case KtLabeledExpression ignored -> current = parent;
                    case KtAnnotatedExpression ignored -> current = parent;
                    case KtAnonymousInitializer ignored -> {
                        return false;
                    }
                    case null, default -> {
                        return true;
                    }
                }
            }
        }
    }

    /// Whether expressions are compile-time constants, by the definition of `method.expressions`: a literal other than
    /// `null`, a template without interpolation, a parenthesis, a prefix or a binary operation of constants that the
    /// compiler evaluates ([#EVALUATED]), or a reference to a `const val` or a constant field of Java. The check uses
    /// no recursion; an instance remembers each expression it decides, so that it is for one walk.
    static final class Constants {

        // the binary operations that can be the value of a `const val`: not a range (`1..9`), `in`, `===` nor `?:`
        private static final TokenSet EVALUATED = TokenSet.create(KtTokens.PLUS, KtTokens.MINUS, KtTokens.MUL,
                KtTokens.DIV, KtTokens.PERC, KtTokens.LT, KtTokens.GT, KtTokens.LTEQ, KtTokens.GTEQ, KtTokens.EQEQ,
                KtTokens.EXCLEQ, KtTokens.ANDAND, KtTokens.OROR);

        // whether each expression asked about is a compile-time constant
        private final Map<PsiElement, Boolean> constants = new IdentityHashMap<>();

        /// Whether the expression is a compile-time constant.
        boolean isConstant(@NotNull KtExpression expression) {
            return isConstantCandidate(expression) && decide(expression);
        }

        // the kinds of expression that can be a compile-time constant
        private static boolean isConstantCandidate(KtExpression expression) {
            return expression instanceof KtConstantExpression || expression instanceof KtStringTemplateExpression
                    || expression instanceof KtParenthesizedExpression || expression instanceof KtPrefixExpression
                    || expression instanceof KtBinaryExpression binary
                    && EVALUATED.contains(binary.getOperationToken())
                    || expression instanceof KtNameReferenceExpression
                    || expression instanceof KtQualifiedExpression;
        }

        // Whether the expression is a compile-time constant. Iterative; each expression is decided once.
        private boolean decide(KtExpression root) {
            final Boolean known = constants.get(root);
            if (known != null) {
                return known;
            }
            final Deque<PsiElement> pending = new ArrayDeque<>();
            pending.push(root);
            while (!pending.isEmpty()) {
                ProgressManager.checkCanceled();
                final PsiElement element = pending.peek();
                if (constants.containsKey(element)) {
                    pending.pop();
                    continue;
                }
                final List<PsiElement> operands = operandsOf(element);
                if (operands == null) {
                    // not a constant: neither is anything that needs it
                    for (final PsiElement waiting : pending) {
                        constants.put(waiting, false);
                    }
                    pending.clear();
                } else if (operands.isEmpty()) {
                    constants.put(element, true);
                    pending.pop();
                } else {
                    PsiElement undecided = null;
                    boolean allConstant = true;
                    for (final PsiElement operand : operands) {
                        final Boolean value = constants.get(operand);
                        if (value == null) {
                            undecided = operand;
                            break;
                        }
                        allConstant &= value;
                    }
                    if (undecided != null) {
                        pending.push(undecided);
                    } else {
                        constants.put(element, allConstant);
                        pending.pop();
                    }
                }
            }
            return constants.get(root);
        }

        // The operands that must be constants for the element to be; empty if it is one by itself; null if it is not.
        private static List<PsiElement> operandsOf(PsiElement element) {
            final List<PsiElement> none = List.of();
            return switch (element) {
                case KtConstantExpression literal ->
                        literal.getNode().getElementType() == KtNodeTypes.NULL ? null : none;
                case KtStringTemplateExpression template -> {
                    for (final KtStringTemplateEntry entry : template.getEntries()) {
                        if (entry.getExpression() != null || entry instanceof KtBlockStringTemplateEntry) {
                            yield null;
                        }
                    }
                    yield none;
                }
                case KtParenthesizedExpression parenthesized -> operandList(parenthesized.getExpression());
                case KtPrefixExpression prefix -> isArithmetic(prefix.getOperationToken())
                        ? operandList(prefix.getBaseExpression()) : null;
                case KtBinaryExpression binary -> EVALUATED.contains(binary.getOperationToken())
                        ? operandList(binary.getLeft(), binary.getRight()) : null;
                case KtNameReferenceExpression name -> !isLocal(name) && isConstantReference(name) ? none : null;
                case KtQualifiedExpression qualified -> qualified.getSelectorExpression()
                        instanceof KtNameReferenceExpression name && isConstantReference(name)
                        && namesAClassOnly(qualified.getReceiverExpression()) ? none : null;
                default -> null;
            };
        }

        private static boolean isArithmetic(Object token) {
            return token == KtTokens.MINUS || token == KtTokens.PLUS || token == KtTokens.EXCL;
        }

        private static List<PsiElement> operandList(KtExpression... operands) {
            final List<PsiElement> list = new ArrayList<>();
            for (final KtExpression operand : operands) {
                if (operand == null) {
                    return null;
                }
                list.add(operand);
            }
            return list;
        }

        // `A.MAX` or `p.A.MAX`: what is before names a class or a package, not a value
        private static boolean namesAClassOnly(KtExpression receiver) {
            final KtExpression name = receiver instanceof KtQualifiedExpression qualified
                    ? qualified.getSelectorExpression() : receiver;
            if (!(name instanceof KtNameReferenceExpression)) {
                return false;
            }
            for (final PsiElement target : KotlinTargets.of(name)) {
                if (target instanceof KtClassOrObject && !(target instanceof KtEnumEntry)
                        || target instanceof KtTypeAlias || target instanceof PsiClass
                        || target instanceof PsiPackage) {
                    return true;
                }
            }
            return false;
        }

        // Whether the name is that of a parameter or of a local variable in scope, which is never a constant. It is
        // read from the tree and not resolved: resolving inside an expression of thousands of operands makes the
        // compiler recurse as deep as the expression.
        static boolean isLocal(@NotNull KtNameReferenceExpression name) {
            return localIn(name, false) != null;
        }

        /// The parameter or local variable in scope that the name is, read from the tree and not resolved, as
        /// [#isLocal] does: a parameter of a function or a lambda, or a local `val` or `var` declared before it in a
        /// block, as for [#isLocal]; and also an entry of a destructuring declaration (of a block or of a lambda
        /// parameter), the variable of a `for` loop in its body, that of a `catch` in its block and that of the
        /// subject of a `when` in its entries. `null` when it is none of them (the implicit `it` included).
        static @Nullable PsiElement localDeclarationOf(@NotNull KtNameReferenceExpression name) {
            return localIn(name, true);
        }

        private static @Nullable PsiElement localIn(KtNameReferenceExpression name, boolean every) {
            final String text = name.getReferencedName();
            PsiElement child = name;
            for (PsiElement scope = name.getParent(); scope != null && !(scope instanceof KtClassOrObject);
                 child = scope, scope = scope.getParent()) {
                final PsiElement found = foundIn(scope, child, text, every);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }

        // The parameter or local variable of that name that the scope declares for its child
        private static @Nullable PsiElement foundIn(PsiElement scope, PsiElement child, String text, boolean every) {
            return switch (scope) {
                case KtFunction function -> parameterNamed(function.getValueParameters(), text, every);
                case KtBlockExpression block -> declaredBefore(block, child, text, every);
                case KtForExpression loop when every && child == loop.getBody() && loop.getLoopParameter() != null ->
                        parameterNamed(List.of(loop.getLoopParameter()), text, true);
                case KtCatchClause clause when every && child == clause.getCatchBody()
                        && clause.getCatchParameter() != null ->
                        parameterNamed(List.of(clause.getCatchParameter()), text, true);
                case KtWhenExpression subject when every && subject.getSubjectVariable() != null
                        && child != subject.getSubjectVariable()
                        && text.equals(subject.getSubjectVariable().getName()) -> subject.getSubjectVariable();
                default -> null;
            };
        }

        // The parameter of that name, or with `every` the entry of that name of a destructured one
        private static @Nullable PsiElement parameterNamed(List<KtParameter> parameters, String text, boolean every) {
            for (final KtParameter parameter : parameters) {
                if (text.equals(parameter.getName())) {
                    return parameter;
                }
                final PsiElement entry = every ? entryNamed(parameter.getDestructuringDeclaration(), text) : null;
                if (entry != null) {
                    return entry;
                }
            }
            return null;
        }

        // The local property of that name declared in the block before the child, or with `every` an entry of a
        // destructuring declaration of that name
        private static @Nullable PsiElement declaredBefore(KtBlockExpression block, PsiElement child, String text,
                                                           boolean every) {
            final BlockLocals locals = BlockLocals.of(block);
            // what is not a statement comes after them all
            final int position = locals.positions.getOrDefault(child, Integer.MAX_VALUE);
            final PsiElement property = locals.properties.get(text);
            if (property != null && locals.positions.get(property) < position) {
                return property;
            }
            final KtDestructuringDeclarationEntry entry = every ? locals.entries.get(text) : null;
            return entry != null && locals.positions.get(entry.getParent()) < position ? entry : null;
        }

        private static @Nullable PsiElement entryNamed(@Nullable KtDestructuringDeclaration destructuring,
                                                       String text) {
            if (destructuring != null) {
                for (final KtDestructuringDeclarationEntry entry : destructuring.getEntries()) {
                    if (text.equals(entry.getName())) {
                        return entry;
                    }
                }
            }
            return null;
        }

        // a name that resolves to a `const val` or to a constant field of Java (static, final, with a constant value)
        private static boolean isConstantReference(KtNameReferenceExpression name) {
            for (final PsiElement target : KotlinTargets.of(name)) {
                if (target instanceof KtProperty property && property.hasModifier(KtTokens.CONST_KEYWORD)
                        || target instanceof PsiField field && field.hasModifierProperty("static")
                        && field.hasModifierProperty("final") && field.computeConstantValue() != null) {
                    return true;
                }
            }
            return false;
        }
    }

    /// The local variables that the statements of a block declare: the position of each statement, and the first
    /// property and the first entry of a destructuring declaration of each name.
    private record BlockLocals(@NotNull Map<PsiElement, Integer> positions, @NotNull Map<String, KtProperty> properties,
                               @NotNull Map<String, KtDestructuringDeclarationEntry> entries) {

        /// Those of the block, worked out once and kept until the PSI changes: a walk asks about the block for each
        /// name inside it.
        static @NotNull BlockLocals of(@NotNull KtBlockExpression block) {
            return CachedValuesManager.getCachedValue(block, () -> CachedValueProvider.Result.create(
                    compute(block), PsiModificationTracker.MODIFICATION_COUNT));
        }

        private static BlockLocals compute(KtBlockExpression block) {
            final Map<PsiElement, Integer> positions = new HashMap<>();
            final Map<String, KtProperty> properties = new HashMap<>();
            final Map<String, KtDestructuringDeclarationEntry> entries = new HashMap<>();
            for (final KtExpression statement : block.getStatements()) {
                positions.put(statement, positions.size());
                if (statement instanceof KtProperty property) {
                    properties.putIfAbsent(property.getName(), property);
                } else if (statement instanceof KtDestructuringDeclaration destructuring) {
                    for (final KtDestructuringDeclarationEntry entry : destructuring.getEntries()) {
                        entries.putIfAbsent(entry.getName(), entry);
                    }
                }
            }
            return new BlockLocals(positions, properties, entries);
        }
    }
}
