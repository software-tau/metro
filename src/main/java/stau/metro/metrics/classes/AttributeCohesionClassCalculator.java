package stau.metro.metrics.classes;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiReferenceExpression;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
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
    /// bodies resolve to, those of their lambdas and local and anonymous classes too, method references included.
    static @NotNull AttributeUses uses(@NotNull PsiClass aClass) {
        final List<PsiMethod> methods = LackOfCohesionOfMethodsClassCalculator.methods(aClass);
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
                    final PsiElement target = expression.resolve();
                    if (target == null) {
                        return;
                    }
                    final Integer field = fieldIndices.get(target);
                    if (field != null) {
                        uses.access(method, field);
                    }
                    final Integer callee = methodIndices.get(target);
                    if (callee != null) {
                        uses.call(method, callee);
                    }
                }
            });
        }
        return uses;
    }
}
