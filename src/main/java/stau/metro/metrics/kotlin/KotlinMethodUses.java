package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtParenthesizedExpression;
import org.jetbrains.kotlin.psi.KtPrimaryConstructor;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtUnaryExpression;
import stau.metro.core.Measurement;
import stau.metro.metrics.psi.ForeignData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/// What the code of a method row ([KotlinCode]) uses, found in one walk for the six metrics that read it, so that
/// each name is resolved once ([KotlinTargets]): the attributes, sorted into foreign and own, and the local variables
/// (`accesses`, for `method.atfd`, `method.fdp`, `method.laa` and `method.noav`, by the rules of
/// [KotlinForeignData] and [KotlinVariables]), and the foreign operations, each mapped to the key of its class
/// (`operations`, for `method.cint` and `method.cdisp`, by the rules of [KotlinCoupling]). The walk uses no
/// recursion; what is inside a type, an annotation, KDoc or the name of a named argument is never a use
/// ([KotlinForeignData#isNeverAUse]).
///
/// A name that the tree shows to be a parameter or a local variable in scope
/// (`KotlinExpressions.Constants#localDeclarationOf`) is that variable and is not resolved, as for `class.atfd` and
/// the cohesion: resolving inside an expression of thousands of operands makes the compiler recurse as deep as the
/// expression. Every other name is resolved once and serves all six metrics; what `method.atfd` alone would not
/// resolve is only the `invoke` of a call whose name is not a function, the receiver type of an extension, once per
/// row, and, until that receiver is known to be used, the implicit receiver of a name that may take it or another.
/// In an `<init>` row, the attributes that the initialization gives a value are accessed too
/// ([KotlinVariables]).
record KotlinMethodUses(@NotNull ForeignData.Accesses accesses, @NotNull Map<Object, PsiElement> operations) {

    /// What the code of the method row uses.
    static @NotNull KotlinMethodUses of(@NotNull KtDeclaration method) {
        final KotlinCode code = KotlinCode.of(method);
        final PsiClass measured = KotlinForeignData.measuredClassOf(method);
        final KotlinVariables.Receiver receiver = KotlinVariables.Receiver.of(method);
        final Map<PsiElement, PsiElement> foreign = new HashMap<>();
        final Set<PsiElement> own = new HashSet<>();
        final Set<PsiElement> locals = new HashSet<>();
        final Map<Object, PsiElement> operations = new HashMap<>();
        // the targets of each element, resolved once (a call and its name are both asked about); a name of a
        // parameter or a local in scope has none, as it is not resolved
        final Map<PsiElement, List<PsiElement>> targets = new HashMap<>();
        final Function<PsiElement, List<PsiElement>> resolve = element -> targets.computeIfAbsent(element,
                e -> e instanceof KtNameReferenceExpression name && localOf(name) != null ? List.of()
                        : KotlinTargets.of(e));
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element) || KotlinForeignData.isNeverAUse(element)) {
                    return;
                }
                if (KotlinCalls.isCall(element) && !KotlinCalls.isOfObjectExpression(element)) {
                    for (final KotlinTargets.Called target : KotlinTargets.called(element, resolve)) {
                        KotlinCoupling.addCalled(target, measured, operations);
                    }
                }
                if (element instanceof KtNameReferenceExpression name) {
                    final PsiElement local = localOf(name);
                    if (local != null) {
                        locals.add(local);
                    } else {
                        addUses(name, resolve.apply(name));
                    }
                } else if (KotlinForeignData.readsAComponent(element)) {
                    for (final PsiElement target : resolve.apply(element)) {
                        KotlinForeignData.addAttribute(target, measured, foreign, own);
                    }
                }
                super.visitElement(element);
            }

            private void addUses(KtNameReferenceExpression name, List<PsiElement> resolved) {
                final boolean property = !isCallee(name) && !isCallableReference(name);
                final Access access = property ? accessOf(name) : Access.READ;
                for (final PsiElement target : resolved) {
                    final PsiElement variable = KotlinVariables.localOf(target, name);
                    if (variable != null) {
                        locals.add(variable);
                    } else {
                        KotlinForeignData.addAttribute(target, measured, foreign, own);
                    }
                    if (property) {
                        KotlinCoupling.addProperty(target, measured, access != Access.WRITE,
                                access != Access.READ, operations);
                    }
                }
                if (receiver != null && !locals.contains(receiver.key()) && receiver.isUsedBy(name, resolved)) {
                    locals.add(receiver.key());
                }
            }
        });
        if (code.isInitialization()) {
            for (final PsiElement attribute : initialized((KtClassOrObject) method)) {
                KotlinForeignData.addAttribute(attribute, measured, foreign, own);
            }
        }
        return new KotlinMethodUses(new ForeignData.Accesses(foreign, own, locals), operations);
    }

    /// `method.cint`: the number of distinct foreign operations.
    int intensity() {
        return operations.size();
    }

    /// `method.cdisp`: the distinct classes of the foreign operations over their number; nothing without any.
    void dispersion(@NotNull Measurement out) {
        if (!operations.isEmpty()) {
            out.ratio(new HashSet<>(operations.values()).size(), operations.size());
        }
    }

    // The attributes that the initialization of the class gives a value: its properties with an initializer or a
    // delegate, and the `val` and `var` parameters of its primary constructor
    private static Set<PsiElement> initialized(KtClassOrObject aClass) {
        final Set<PsiElement> attributes = new HashSet<>();
        for (final KtElement piece : KotlinRows.initializationOf(aClass)) {
            if (piece instanceof KtProperty property && KotlinForeignData.isKotlinAttribute(property)) {
                attributes.add(property);
            } else if (piece instanceof KtPrimaryConstructor constructor) {
                for (final KtParameter parameter : constructor.getValueParameters()) {
                    if (KotlinForeignData.isKotlinAttribute(parameter)) {
                        attributes.add(parameter);
                    }
                }
            }
        }
        return attributes;
    }

    /// How a name of a property uses it: reads it, writes it (the left of `=`), or both (the left of `+=` and the
    /// other compound assignments, the operand of `++` and `--`).
    enum Access { READ, WRITE, BOTH }

    /// How the name uses the property that it names; `READ` for a name that is called or referred to.
    static @NotNull Access accessOf(@NotNull KtNameReferenceExpression name) {
        PsiElement expression = name.getParent() instanceof KtQualifiedExpression qualified
                && qualified.getSelectorExpression() == name ? qualified : name;
        while (expression.getParent() instanceof KtParenthesizedExpression parenthesized) {
            expression = parenthesized;
        }
        if (expression.getParent() instanceof KtBinaryExpression binary && binary.getLeft() == expression
                && KtTokens.ALL_ASSIGNMENTS.contains(binary.getOperationToken())) {
            return binary.getOperationToken() == KtTokens.EQ ? Access.WRITE : Access.BOTH;
        }
        if (expression.getParent() instanceof KtUnaryExpression unary && (unary.getOperationToken() == KtTokens.PLUSPLUS
                || unary.getOperationToken() == KtTokens.MINUSMINUS)) {
            return Access.BOTH;
        }
        return Access.READ;
    }

    // The parameter or local in scope that the name is, read from the tree; never for a name that may be of a member
    // whatever the locals in scope are called, which is resolved
    private static @Nullable PsiElement localOf(KtNameReferenceExpression name) {
        return KotlinCohesion.mayNameAMember(name) ? null : KotlinExpressions.Constants.localDeclarationOf(name);
    }

    private static boolean isCallee(KtNameReferenceExpression name) {
        return name.getParent() instanceof KtCallExpression call && call.getCalleeExpression() == name;
    }

    private static boolean isCallableReference(KtNameReferenceExpression name) {
        return name.getParent() instanceof KtCallableReferenceExpression reference
                && reference.getCallableReference() == name;
    }
}
