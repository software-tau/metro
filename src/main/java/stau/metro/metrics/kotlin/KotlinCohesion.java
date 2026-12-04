package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtBlockExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDeclarationWithBody;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// LCOM4 of a Kotlin class, the twin of `LackOfCohesionOfMethodsClassCalculator`, by "Cohesión" of the design.
/// Resolves with [KotlinTargets], and not the names that [KotlinExpressions.Constants#isLocal] tells are local; the
/// walk uses no recursion. The functions, accessors and stored properties of the companion object are those of the
/// class, as the static members of a Java class are ([KotlinGraph#ownerOf]).
final class KotlinCohesion {

    private static final Set<String> BOILERPLATE =
            Set.of("toString", "equals", "hashCode", "finalize", "clone", "readObject", "writeObject");

    private KotlinCohesion() {
    }

    /// The number of groups that the methods of the class and of its companion object form; 0 without methods.
    static int lcom(@NotNull KtClassOrObject aClass) {
        final List<KtDeclarationWithBody> methods = methods(aClass);
        final Set<PsiElement> fields = new HashSet<>(KotlinMembers.attributes(aClass));
        for (final KtObjectDeclaration companion : aClass.getCompanionObjects()) {
            methods.addAll(methods(companion));
            fields.addAll(KotlinMembers.attributes(companion));
        }
        final Map<KtProperty, List<Integer>> accessors = new HashMap<>();
        final Map<PsiElement, Integer> indices = new HashMap<>();
        final int[] parent = new int[methods.size()];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
            indices.put(methods.get(i), i);
            if (methods.get(i) instanceof KtPropertyAccessor accessor) {
                accessors.computeIfAbsent(accessor.getProperty(), property -> new ArrayList<>()).add(i);
            }
        }
        final Map<PsiElement, Integer> fieldUsers = new HashMap<>();
        int clusters = methods.size();
        for (int i = 0; i < methods.size(); i++) {
            final List<Integer> others = new ArrayList<>();
            for (final PsiElement target : targets(methods.get(i))) {
                if (fields.contains(target)) {
                    others.add(fieldUsers.putIfAbsent(target, i));
                }
                if (target instanceof KtProperty property && accessors.containsKey(property)) {
                    // reading the property is calling its accessors, as `getFull()` is in Java
                    others.addAll(accessors.get(property));
                } else if (target instanceof KtNamedFunction) {
                    others.add(indices.get(target));
                }
            }
            for (final Integer other : others) {
                if (other != null) {
                    final int a = find(parent, i);
                    final int b = find(parent, other);
                    if (a != b) {
                        parent[a] = b;
                        clusters--;
                    }
                }
            }
        }
        return clusters;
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

    // What the names of the body resolve to, those of its lambdas, local functions and object expressions too. An
    // unqualified name of a parameter or a local in scope is not resolved: it cannot be a field, and resolving inside
    // an expression of thousands of operands makes the compiler recurse as deep as the expression.
    private static Set<PsiElement> targets(KtDeclarationWithBody method) {
        final Set<PsiElement> targets = new LinkedHashSet<>();
        final KtExpression body = method.getBodyExpression();
        if (body == null) {
            return targets;
        }
        body.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtNameReferenceExpression name && !isLocal(name)) {
                    targets.addAll(KotlinTargets.of(name));
                }
                super.visitElement(element);
            }
        });
        return targets;
    }

    /// Whether the name is that of a parameter or a local variable in scope, read from the tree: a selector (`this.v`,
    /// `x.o`) is a member, whatever the locals in scope are called.
    static boolean isLocal(KtNameReferenceExpression name) {
        return !(name.getParent() instanceof KtQualifiedExpression qualified
                && qualified.getSelectorExpression() == name) && KotlinExpressions.Constants.isLocal(name);
    }

    private static int find(final int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }
}
