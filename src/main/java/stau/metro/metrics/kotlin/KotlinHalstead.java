package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiVariable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtKeywordToken;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCallableDeclaration;
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstantExpression;
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDeclarationWithBody;
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration;
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFunctionLiteral;
import org.jetbrains.kotlin.psi.KtFunctionType;
import org.jetbrains.kotlin.psi.KtInstanceExpressionWithLabel;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtNullableType;
import org.jetbrains.kotlin.psi.KtOperationReferenceExpression;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtPrefixExpression;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry;
import org.jetbrains.kotlin.psi.KtTypeElement;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtValueArgument;
import org.jetbrains.kotlin.psi.KtValueArgumentName;
import stau.metro.metrics.psi.CodeText;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/// Halstead's operators and operands of Kotlin code, by the tables of "Halstead" of the design, and the six
/// measures, with the formulas of `HalsteadVisitor`. Resolves with [KotlinTargets]; the walk uses no recursion and
/// checks for cancellation at each element it resolves.
///
/// Operators: every keyword (modifiers and the contextual ones in their place included), every written operator,
/// told apart by its text, the safe call `?.` and the spread `*` of an argument (not the multiplication, which has
/// its own text and counts apart); the `=` of a declaration with a value and of an expression body; each call that
/// resolves to a function, told apart by the declaration it calls; each `this(...)` and `super(...)` of a secondary
/// constructor and each supertype call with arguments of a class header, told apart by the constructor it calls;
/// each creation of an object, as a single operator. Operands:
/// each literal and each string template by its text, and what a template interpolates; each name that resolves to a
/// variable, a parameter, a property, a Java field, an enum entry or a Java getter written as a property, by its
/// text, or by that of the whole qualified expression whose selector it is, the receiver of that expression being
/// part of it when it is a name or a qualified name too (`a.b.c` is one operand, as for Java), also when the call of
/// a variable of a function type calls it (`f` in `f(1)`); the name of a variable, property or parameter declared
/// with a value; a binary or prefix operation that is a compile-time constant, by its text and without looking into
/// it. Comments, annotations and types count for nothing. The texts leave out the layout of the code
/// ([CodeText#withoutLayout]), as for Java.
final class KotlinHalstead {

    // the operator of every creation of an object, as `new` is one operator for Java
    private static final Object CREATION = new Object();
    // the `*` that spreads an argument, told apart from the `*` that multiplies
    private static final Object SPREAD = new Object();

    private KotlinHalstead() {
    }

    /// The operators and operands of a piece of code, total and distinct.
    record Counts(int operators, int distinctOperators, int operands, int distinctOperands) {

        /// The operators plus the operands, repeats included.
        int length() {
            return operators + operands;
        }

        /// The distinct operators plus the distinct operands.
        int vocabulary() {
            return distinctOperators + distinctOperands;
        }

        /// Half the distinct operators times the operands per distinct operand; 0 without operands.
        double difficulty() {
            if (distinctOperands == 0) {
                return 0.0;
            }
            return (distinctOperators / 2.0) * ((double) operands / distinctOperands);
        }

        /// The length times the base-2 logarithm of the vocabulary; 0 for an empty vocabulary.
        double volume() {
            final int vocabulary = vocabulary();
            if (vocabulary == 0) {
                return 0.0;
            }
            return length() * StrictMath.log(vocabulary) / StrictMath.log(2.0);
        }

        /// The difficulty times the volume.
        double effort() {
            return difficulty() * volume();
        }

        /// The effort to the power of two thirds, divided by 3000.
        double bugs() {
            return StrictMath.pow(effort(), 2.0 / 3.0) / 3000.0;
        }
    }

    /// Those of the code of a method row ([KotlinCode]): its declaration, or the initialization of the class for an
    /// `<init>` row.
    static @NotNull Counts ofMethod(@NotNull KtDeclaration method) {
        final KotlinCode code = KotlinCode.of(method);
        final Walk walk = new Walk(code::skips);
        code.accept(walk);
        return walk.counts();
    }

    /// Those of the code of the class itself: with its local classes, object expressions and enum entries, without
    /// its nested classes with a row.
    static @NotNull Counts ofClass(@NotNull KtClassOrObject aClass) {
        final Walk walk = new Walk(Set.copyOf(KotlinRows.innerClassesWithRow(aClass))::contains);
        aClass.accept(walk);
        return walk.counts();
    }

    private static final class Walk extends PsiRecursiveElementWalkingVisitor {

        private final Predicate<PsiElement> skipped;
        // the walk visits an operation after the check of the one that contains it, so each is decided once
        private final KotlinExpressions.Constants constants = new KotlinExpressions.Constants();
        private final Set<Object> operators = new HashSet<>();
        private final Set<String> operands = new HashSet<>();
        private int operatorCount = 0;
        private int operandCount = 0;

        private Walk(Predicate<PsiElement> skipped) {
            this.skipped = skipped;
        }

        private Counts counts() {
            return new Counts(operatorCount, operators.size(), operandCount, operands.size());
        }

        @Override
        public void visitElement(@NotNull PsiElement element) {
            if (element instanceof PsiComment || element instanceof KtAnnotationEntry
                    || element instanceof KtTypeReference || skipped.test(element)) {
                return;
            }
            // a literal (`null`, `true` and `false` are keywords inside it) and a constant operation are one operand
            if (element instanceof KtConstantExpression
                    || (element instanceof KtBinaryExpression || element instanceof KtPrefixExpression)
                    && constants.isConstant((KtExpression) element)) {
                addOperand(CodeText.withoutLayout(element));
                return;
            }
            if (element instanceof KtStringTemplateExpression) {
                addOperand(CodeText.withoutLayout(element));
            }
            // a keyword that is the reference of an operation (`is`, `!in`, `as?`) counts as that operation
            if (element.getFirstChild() == null && element.getNode().getElementType() instanceof KtKeywordToken
                    && !(element.getParent() instanceof KtOperationReferenceExpression)) {
                addOperator(element.getText());
            }
            if (element instanceof KtOperationReferenceExpression operation) {
                if (operation.getReferencedNameElementType() == KtTokens.IDENTIFIER) {
                    addCall(operation.getParent());
                } else {
                    addOperator(operation.getText());
                }
            } else if (element instanceof KtNameReferenceExpression name) {
                addOperandIfValue(name);
            }
            if (element instanceof KtSafeQualifiedExpression) {
                addOperator("?.");
            } else if (element instanceof KtValueArgument argument && argument.getSpreadElement() != null) {
                addOperator(SPREAD);
            }
            addDeclaredValue(element);
            if (element instanceof KtCallExpression || isConstructorCall(element)) {
                addCall(element);
            }
            super.visitElement(element);
        }

        // `this(...)` and `super(...)` written in a secondary constructor and the supertype call with arguments of a
        // class header: the `this(...)` and `super(...)` of Java. Not that of an object expression (a `new` of Java)
        // nor the arguments of an enum entry (an enum constant of Java)
        private static boolean isConstructorCall(PsiElement element) {
            return (element instanceof KtConstructorDelegationCall || element instanceof KtSuperTypeCallEntry)
                    && KotlinCalls.isCall(element) && !KotlinCalls.isOfObjectExpression(element);
        }

        // the `=` of a declaration with a value, and the names it declares
        private void addDeclaredValue(PsiElement element) {
            if (element instanceof KtProperty property && property.hasInitializer()
                    || element instanceof KtParameter parameter && parameter.hasDefaultValue()) {
                addOperator("=");
                addName(((KtDeclaration) element).getName());
            } else if (element instanceof KtDestructuringDeclaration destructuring && destructuring.hasInitializer()) {
                addOperator("=");
                for (final KtDestructuringDeclarationEntry entry : destructuring.getEntries()) {
                    addName(entry.getName());
                }
            } else if (element instanceof KtDeclarationWithBody function && !(element instanceof KtFunctionLiteral)
                    && function.hasBody() && !function.hasBlockBody()) {
                addOperator("=");
            }
        }

        // a call that resolves: a creation, or the declaration it calls; `this(...)`, `super(...)` and a supertype
        // call create nothing, so they are told apart by the constructor they call, as in Java
        private void addCall(PsiElement call) {
            final List<KotlinTargets.Called> called = KotlinTargets.called(call);
            if (!called.isEmpty()) {
                final boolean creation = call instanceof KtCallExpression
                        && called.stream().anyMatch(KotlinTargets.Called::createsObject);
                addOperator(creation ? CREATION : called.getFirst());
            }
        }

        /// A name that is a value: not that of a called function, the name of an argument, the reference of `this` or
        /// `super`, nor the name of `::f`. An unqualified name of a parameter or a local in scope
        /// ([KotlinExpressions.Constants#isLocal]) is one without resolving, as it can only resolve to it: resolving a
        /// name builds the FIR of the whole body, and the compiler recurses once per level of the expression, so that
        /// an expression of thousands of operands would overflow the stack.
        private void addOperandIfValue(KtNameReferenceExpression name) {
            final PsiElement parent = name.getParent();
            if (parent instanceof KtCallExpression call && call.getCalleeExpression() == name) {
                addOperandIfCalledVariable(name, call);
                return;
            }
            if (parent instanceof KtValueArgumentName
                    || parent instanceof KtInstanceExpressionWithLabel
                    || parent instanceof KtCallableReferenceExpression reference
                    && reference.getCallableReference() == name) {
                return;
            }
            final boolean selector = parent instanceof KtQualifiedExpression qualified
                    && qualified.getSelectorExpression() == name;
            final PsiElement operand = selector ? parent : name;
            if (isReceiverOfValue(operand)) {
                return;
            }
            if (!selector && KotlinExpressions.Constants.isLocal(name)) {
                addOperand(CodeText.withoutLayout(name));
                return;
            }
            if (isValue(name)) {
                addOperand(CodeText.withoutLayout(operand));
            }
        }

        // the variable of a function type that a call calls: `f` in `f(1)` and `a.f` in `a.f(1)`, as in `a.f.apply(1)`
        // of Java. The call is an operator apart
        private void addOperandIfCalledVariable(KtNameReferenceExpression name, KtCallExpression call) {
            final PsiElement variable = calledVariable(name);
            if (variable == null) {
                return;
            }
            final String text = CodeText.withoutLayout(name);
            addOperand(call.getParent() instanceof KtQualifiedExpression qualified
                    && qualified.getSelectorExpression() == call && isMemberOfReceiver(variable, call)
                    ? CodeText.withoutLayout(qualified.getReceiverExpression())
                    + qualified.getOperationSign().getValue() + text : text);
        }

        // `a` in `a.b` and `a.b` in `a.b.c` when the name after the dot is a value, called or not: part of the operand
        // `a.b.c`, as for Java. Resolves that name, which the walk resolves again when it gets there
        private static boolean isReceiverOfValue(PsiElement expression) {
            if (!(expression.getParent() instanceof KtQualifiedExpression qualified)
                    || qualified.getReceiverExpression() != expression) {
                return false;
            }
            if (qualified.getSelectorExpression() instanceof KtCallExpression call) {
                final PsiElement variable = call.getCalleeExpression() instanceof KtNameReferenceExpression called
                        ? calledVariable(called) : null;
                return variable != null && isMemberOfReceiver(variable, call);
            }
            return qualified.getSelectorExpression() instanceof KtNameReferenceExpression next && isValue(next);
        }

        // whether the name, not that of a call, resolves to a value: a variable, a parameter, a property, a Java
        // field, an enum entry, the `entries` of an enum, the `it` of a lambda, or a function, which is then a Java
        // getter written as a property (that of Java, or the one of Kotlin that overrides it)
        private static boolean isValue(KtNameReferenceExpression name) {
            final List<PsiElement> targets = KotlinTargets.of(name);
            if (targets.isEmpty()) {
                return KotlinTypes.isVariable(name);
            }
            for (final PsiElement target : targets) {
                if (isVariable(name, target) || target instanceof PsiMethod || target instanceof KtNamedFunction
                        || KotlinExpressions.isEntriesOfEnum(name, target)) {
                    return true;
                }
            }
            return false;
        }

        // the variable that the called name resolves to; null if it is that of a function, a constructor or a class
        private static @Nullable PsiElement calledVariable(KtNameReferenceExpression name) {
            for (final PsiElement target : KotlinTargets.of(name)) {
                if (isVariable(name, target) || (target instanceof PsiMethod || target instanceof KtNamedFunction)
                        && ("get" + name.getReferencedName()).equalsIgnoreCase(((PsiNamedElement) target).getName())) {
                    return target;
                }
            }
            return null;
        }

        private static boolean isVariable(KtNameReferenceExpression name, PsiElement target) {
            return target instanceof KtProperty || target instanceof KtParameter
                    || target instanceof KtDestructuringDeclarationEntry || target instanceof KtEnumEntry
                    || target instanceof PsiVariable
                    || target instanceof KtFunctionLiteral && "it".equals(name.getReferencedName());
        }

        // whether `a.f(1)` calls the `f` of `a`, and not an `f` of a type `A.(Int) -> Unit` from elsewhere with `a` as
        // its receiver, which is local or gets no argument for the receiver (`a.f(a, 1)` does)
        private static boolean isMemberOfReceiver(PsiElement variable, KtCallExpression call) {
            if (variable instanceof KtProperty property && property.isLocal()
                    || variable instanceof KtParameter parameter && !parameter.hasValOrVar()
                    || variable instanceof KtDestructuringDeclarationEntry || variable instanceof KtFunctionLiteral) {
                return false;
            }
            final KtTypeReference type = variable instanceof KtCallableDeclaration declaration
                    ? declaration.getTypeReference() : null;
            KtTypeElement element = type == null ? null : type.getTypeElement();
            if (element instanceof KtNullableType nullable) {
                element = nullable.getInnerType();
            }
            return !(element instanceof KtFunctionType function) || function.getReceiverTypeReference() == null
                    || call.getValueArguments().size() > function.getParameters().size();
        }

        // half-written code may declare without a name
        private void addName(@Nullable String name) {
            if (name != null) {
                addOperand(name);
            }
        }

        private void addOperator(Object operator) {
            operatorCount++;
            operators.add(operator);
        }

        private void addOperand(String operand) {
            operandCount++;
            operands.add(operand);
        }
    }
}
