package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtBlockExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDeclarationWithBody;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtOperationReferenceExpression;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import stau.metro.core.MethodGroup;
import stau.metro.metrics.classes.AttributeUses;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// What the cohesion metrics of a Kotlin class read, found in one walk of its methods: LCOM4 (`lcom`), the twin of
/// `LackOfCohesionOfMethodsClassCalculator`, by "Cohesión" of the design, and the [AttributeUses] of TCC, LCC and
/// LCOM-HS (`uses`). Resolves with [KotlinTargets], and not the names that [KotlinExpressions.Constants#isLocal] tells
/// are local; the walk uses no recursion. The functions, accessors and stored properties of the companion object are
/// those of the class, as the static members of a Java class are ([KotlinGraph#ownerOf]).
///
/// @param uses what the methods access and call: a stored property is an attribute, and naming it accesses it, as an
///             entry of a destructuring declaration that reads it does; reading a property whose getter has code calls
///             it too, as `getFull()` does in Java, writing one calls its setter and a compound assignment both, except
///             for the `field` of an accessor, which is only its backing field. A named argument (`Point(x = 1)`,
///             `copy(x = 1)`) names a parameter, not a property. A method is visible when neither it nor, for an
///             accessor, its property is `private`
/// @param lcom the number of groups that the methods form, 0 without methods; for it, the `field` of an accessor links
///             the accessors of the property
record KotlinCohesion(@NotNull AttributeUses uses, int lcom) {

    private static final Set<String> BOILERPLATE =
            Set.of("toString", "equals", "hashCode", "finalize", "clone", "readObject", "writeObject");

    /// The cohesion of the class and of its companion object.
    static @NotNull KotlinCohesion of(@NotNull KtClassOrObject aClass) {
        final Relations relations = Relations.of(aClass);
        return new KotlinCohesion(relations.uses, relations.links.linkedClusters());
    }

    /// The groups of methods that `lcom` counts, found by the same walk.
    static @NotNull List<MethodGroup> groups(@NotNull KtClassOrObject aClass) {
        final Relations relations = Relations.of(aClass);
        return relations.links.linkedGroups(relations.methods, relations.attributes);
    }

    // What the walk finds.
    //
    // links: as `uses`, with the accessors that `field` links
    private record Relations(List<KtDeclarationWithBody> methods, List<KtDeclaration> attributes, AttributeUses uses,
                             AttributeUses links) {

        static Relations of(KtClassOrObject aClass) {
            final List<KtDeclarationWithBody> methods = KotlinCohesion.methods(aClass);
            final List<KtDeclaration> attributes = new ArrayList<>(KotlinMembers.attributes(aClass));
            for (final KtObjectDeclaration companion : aClass.getCompanionObjects()) {
                methods.addAll(KotlinCohesion.methods(companion));
                attributes.addAll(KotlinMembers.attributes(companion));
            }
            final Map<PsiElement, Integer> attributeIndices = new HashMap<>();
            for (int i = 0; i < attributes.size(); i++) {
                attributeIndices.put(attributes.get(i), i);
            }
            final Map<PsiElement, Integer> methodIndices = new HashMap<>();
            for (int i = 0; i < methods.size(); i++) {
                methodIndices.put(methods.get(i), i);
            }
            final AttributeUses uses = new AttributeUses(methods.size(), attributes.size());
            final AttributeUses links = new AttributeUses(methods.size(), attributes.size());
            for (int i = 0; i < methods.size(); i++) {
                final KtDeclarationWithBody method = methods.get(i);
                if (isVisible(method)) {
                    uses.visible(i);
                }
                final KtExpression body = method.getBodyExpression();
                if (body == null) {
                    continue;
                }
                final int index = i;
                body.accept(new PsiRecursiveElementWalkingVisitor() {
                    @Override
                    public void visitElement(@NotNull PsiElement element) {
                        if (KotlinForeignData.isNeverAUse(element)) {
                            return;
                        }
                        if (namesAMember(element)) {
                            addUses(element);
                        }
                        super.visitElement(element);
                    }

                    private void addUses(PsiElement element) {
                        final KotlinMethodUses.Access access = element instanceof KtNameReferenceExpression name
                                ? KotlinMethodUses.accessOf(name) : KotlinMethodUses.Access.READ;
                        final boolean backingField = method instanceof KtPropertyAccessor
                                && element instanceof KtNameReferenceExpression name
                                && KotlinMembers.isBackingField(name);
                        for (final PsiElement target : targetsOf(element)) {
                            final Integer attribute = attributeIndices.get(target);
                            if (attribute != null) {
                                uses.access(index, attribute);
                                links.access(index, attribute);
                            }
                            if (!(target instanceof KtProperty property)) {
                                call(target, backingField);
                                continue;
                            }
                            if (backingField || access != KotlinMethodUses.Access.WRITE) {
                                call(property.getGetter(), backingField);
                            }
                            if (backingField || access != KotlinMethodUses.Access.READ) {
                                call(property.getSetter(), backingField);
                            }
                        }
                    }

                    private void call(@Nullable PsiElement called, boolean backingField) {
                        final Integer callee = methodIndices.get(called);
                        if (callee != null) {
                            links.call(index, callee);
                            if (!backingField) {
                                uses.call(index, callee);
                            }
                        }
                    }
                });
            }
            return new Relations(methods, attributes, uses, links);
        }
    }

    // Not private, nor the accessor of a private property
    private static boolean isVisible(KtDeclarationWithBody method) {
        if (method.hasModifier(KtTokens.PRIVATE_KEYWORD)) {
            return false;
        }
        return !(method instanceof KtPropertyAccessor accessor
                && accessor.getProperty().hasModifier(KtTokens.PRIVATE_KEYWORD));
    }

    // The method rows that the class declares that are a function or an accessor, are not boilerplate and have code;
    // not `<init>`, as constructors are left out, nor the members of its object expressions
    private static List<KtDeclarationWithBody> methods(KtClassOrObject aClass) {
        final List<KtDeclarationWithBody> methods = new ArrayList<>();
        for (final KtDeclaration declaration : KotlinRows.declaredMethodsOf(aClass)) {
            if ((declaration instanceof KtNamedFunction function && !BOILERPLATE.contains(function.getName())
                    || declaration instanceof KtPropertyAccessor) && hasCode((KtDeclarationWithBody) declaration)) {
                methods.add((KtDeclarationWithBody) declaration);
            }
        }
        return methods;
    }

    // A block body with some statement, or an expression body
    private static boolean hasCode(KtDeclarationWithBody method) {
        final KtExpression body = method.getBodyExpression();
        return body != null && !(body instanceof KtBlockExpression block && block.getStatements().isEmpty());
    }

    // Whether the element may name a member, so that it is resolved: a name that is not of a local, the function of an
    // infix call (`this plus 2`), an entry of a destructuring declaration, or the call of what has no name (`this()`),
    // which calls its `invoke`. An unqualified name of a parameter or a local in scope is not resolved: it cannot be
    // a field, and resolving inside an expression of thousands of operands makes the compiler recurse as deep as the
    // expression. Nor are the other operators: an expression may have thousands
    private static boolean namesAMember(PsiElement element) {
        return element instanceof KtNameReferenceExpression name && !isLocal(name)
                || element instanceof KtOperationReferenceExpression operation
                && operation.getParent() instanceof KtBinaryExpression binary
                && binary.getOperationToken() == KtTokens.IDENTIFIER
                || KotlinForeignData.readsAComponent(element)
                || element instanceof KtCallExpression call
                && !(call.getCalleeExpression() instanceof KtNameReferenceExpression);
    }

    // What the element names; for the name of a variable that is called (`rule()`), the `invoke` that the call runs too
    private static List<PsiElement> targetsOf(PsiElement element) {
        final List<PsiElement> targets = KotlinTargets.of(element);
        if (element.getParent() instanceof KtCallExpression call && call.getCalleeExpression() == element
                && targets.stream().anyMatch(target -> target instanceof KtProperty || target instanceof KtParameter)) {
            targets.addAll(KotlinTargets.of(call));
        }
        return targets;
    }

    /// Whether the name is that of a parameter or a local variable in scope, read from the tree.
    static boolean isLocal(KtNameReferenceExpression name) {
        return !mayNameAMember(name) && KotlinExpressions.Constants.isLocal(name);
    }

    /// Whether the name can be that of a member whatever the locals in scope are called: a selector (`this.v`, `x.o`)
    /// is one, and what is called (`total()`) or referred to (`::total`) may be a function with the name of a local
    /// that is not one, which only resolving it tells.
    static boolean mayNameAMember(@NotNull KtNameReferenceExpression name) {
        return switch (name.getParent()) {
            case KtQualifiedExpression qualified -> qualified.getSelectorExpression() == name;
            case KtCallExpression call -> call.getCalleeExpression() == name;
            case KtCallableReferenceExpression reference -> reference.getCallableReference() == name;
            case null, default -> false;
        };
    }
}
