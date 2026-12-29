package stau.metro.metrics.classes;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiCodeBlock;
import com.intellij.psi.PsiDeconstructionPattern;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiThisExpression;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.MethodGroup;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.Accessors;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.CurrentFileCache;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/// TCC, LCC or LCOM-HS of a Java class, by [AttributeUses]: the methods of LCOM
/// ([LackOfCohesionOfMethodsClassCalculator#methods]), visible when not `private`, and the fields of the class.
class AttributeCohesionClassCalculator implements ClassMeasure {

    private final BiConsumer<AttributeUses, Measurement> metric;

    AttributeCohesionClassCalculator(@NotNull BiConsumer<AttributeUses, Measurement> metric) {
        this.metric = metric;
    }

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (ClassTraits.isMeasuredClass(aClass)) {
            metric.accept(of(aClass, context), out);
        }
    }

    /// The [AttributeUses] of the class, worked out once while its file is in progress for the three metrics that read
    /// it and for LCOM4, which links the same methods through the same references.
    static @NotNull AttributeUses of(@NotNull PsiClass aClass, @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).classValue(aClass, AttributeUses.class,
                AttributeCohesionClassCalculator::uses);
    }

    /// What the methods of the class access and call: the fields and methods of the class that the names of their
    /// bodies resolve to, those of their lambdas and local and anonymous classes too, method references included, and
    /// the accessors that a record pattern calls ([Accessors#calledBy]). A method of the class that nobody wrote, such
    /// as the implicit accessor of a record component or a getter that Lombok generates, is not one of the methods, but
    /// calling it accesses the fields that it uses.
    private static @NotNull AttributeUses uses(@NotNull PsiClass aClass) {
        return uses(aClass, LackOfCohesionOfMethodsClassCalculator.methods(aClass));
    }

    /// The groups of linked methods of the class, those that LCOM counts.
    static @NotNull List<MethodGroup> groups(@NotNull PsiClass aClass) {
        final List<PsiMethod> methods = LackOfCohesionOfMethodsClassCalculator.methods(aClass);
        return uses(aClass, methods).linkedGroups(methods, List.of(aClass.getFields()));
    }

    private static AttributeUses uses(PsiClass aClass, List<PsiMethod> methods) {
        final PsiField[] fields = aClass.getFields();
        final Map<PsiElement, Integer> fieldIndices = new HashMap<>();
        for (int i = 0; i < fields.length; i++) {
            fieldIndices.put(fields[i], i);
        }
        final Map<PsiElement, Integer> methodIndices = new HashMap<>();
        for (int i = 0; i < methods.size(); i++) {
            methodIndices.put(methods.get(i), i);
        }
        final AttributeUses uses = new AttributeUses(methods.size(), fields.length);
        for (int i = 0; i < methods.size(); i++) {
            final int method = i;
            if (!methods.get(i).hasModifierProperty(PsiModifier.PRIVATE)) {
                uses.visible(method);
            }
            methods.get(i).getBody().accept(new JavaRecursiveElementWalkingVisitor() {
                @Override
                public void visitReferenceExpression(@NotNull PsiReferenceExpression expression) {
                    super.visitReferenceExpression(expression);
                    addUses(expression.resolve());
                }

                @Override
                public void visitDeconstructionPattern(@NotNull PsiDeconstructionPattern pattern) {
                    super.visitDeconstructionPattern(pattern);
                    Accessors.calledBy(pattern).forEach(this::addUses);
                }

                private void addUses(@Nullable PsiElement target) {
                    final Integer field = fieldIndices.get(target);
                    if (field != null) {
                        uses.access(method, field);
                    }
                    final Integer callee = methodIndices.get(target);
                    if (callee != null) {
                        uses.call(method, callee);
                    }
                    if (target instanceof PsiMethod called && !called.isPhysical()
                            && aClass.equals(called.getContainingClass())) {
                        accessFieldsOfGenerated(called, fieldIndices, uses, method);
                    }
                }
            });
        }
        return uses;
    }

    // The fields that a method of the class that nobody wrote uses: that of its component for the implicit accessor of
    // a record, which has no body, and those that the body names for any other. None for a constructor and for the
    // boilerplate, which add nothing when they are written either
    private static void accessFieldsOfGenerated(PsiMethod called, Map<PsiElement, Integer> fieldIndices,
                                                AttributeUses uses, int method) {
        if (called.isConstructor() || LackOfCohesionOfMethodsClassCalculator.isBoilerplate(called)) {
            return;
        }
        final PsiCodeBlock body = called.getBody();
        if (body == null) {
            final Integer field = fieldIndices.get(Accessors.fieldOf(called));
            if (field != null) {
                uses.access(method, field);
            }
            return;
        }
        for (final PsiReferenceExpression name : PsiTreeUtil.findChildrenOfType(body, PsiReferenceExpression.class)) {
            PsiElement target = name.resolve();
            if (target == null && name.getQualifierExpression() instanceof PsiThisExpression self
                    && self.getQualifier() == null && called.getContainingClass() != null) {
                // the `this` of the body that Lombok gives a method of `@Delegate` is of no class
                target = called.getContainingClass().findFieldByName(name.getReferenceName(), false);
            }
            final Integer field = fieldIndices.get(target);
            if (field != null) {
                uses.access(method, field);
            }
        }
    }
}
