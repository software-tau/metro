package stau.metro.metrics.classes;

import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;

import java.util.*;

/// LCOM4: the clusters the class's methods form when two of them are linked by a shared field of the class or by
/// one calling the other (or referring to it as a method reference).
class LackOfCohesionOfMethodsClassCalculator implements ClassMeasure {

    private static final Set<String> BOILERPLATE =
            Set.of("toString", "equals", "hashCode", "finalize", "clone", "readObject", "writeObject");

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        final List<PsiMethod> methods = methods(aClass);
        final Set<PsiField> fields = new HashSet<>(Arrays.asList(aClass.getFields()));
        final int[] parent = new int[methods.size()];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
        }
        final Map<PsiMethod, Integer> indices = new HashMap<>();
        for (int i = 0; i < methods.size(); i++) {
            indices.put(methods.get(i), i);
        }
        final Map<PsiField, Integer> fieldUsers = new HashMap<>();
        int clusters = methods.size();
        for (int i = 0; i < methods.size(); i++) {
            final Set<PsiElement> targets = new HashSet<>();
            methods.get(i).getBody().accept(new JavaRecursiveElementWalkingVisitor() {
                @Override
                public void visitReferenceExpression(@NotNull PsiReferenceExpression expression) {
                    super.visitReferenceExpression(expression);
                    final PsiElement target = expression.resolve();
                    if (target != null) {
                        targets.add(target);
                    }
                }
            });
            for (final PsiElement target : targets) {
                final Integer other;
                if (target instanceof PsiField field && fields.contains(field)) {
                    other = fieldUsers.putIfAbsent(field, i);
                } else if (target instanceof PsiMethod method) {
                    other = indices.get(method);
                } else {
                    continue;
                }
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
        out.value(clusters);
    }

    /// The methods of the class that the cohesion metrics relate: those written in it that are not constructors nor
    /// boilerplate and have a body with some statement (an abstract or a native method has none).
    static List<PsiMethod> methods(@NotNull PsiClass aClass) {
        final List<PsiMethod> methods = new ArrayList<>();
        for (final PsiMethod method : ClassMembers.declaredMethods(aClass)) {
            final PsiCodeBlock body = method.getBody();
            if (!method.isConstructor() && !BOILERPLATE.contains(method.getName())
                    && body != null && body.getStatementCount() > 0) {
                methods.add(method);
            }
        }
        return methods;
    }

    private static int find(final int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }
}
