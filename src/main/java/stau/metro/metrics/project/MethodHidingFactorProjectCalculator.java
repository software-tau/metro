package stau.metro.metrics.project;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.ClassMembers;

import java.util.List;

class MethodHidingFactorProjectCalculator extends AbstractHidingFactorProjectCalculator {

    public MethodHidingFactorProjectCalculator(Metric metric) {
        super(metric);
    }

    /// The operations: the methods that somebody wrote, those that Java does not see too.
    @Override
    protected @NotNull List<? extends PsiMember> supportMembers(@NotNull PsiClass aClass,
                                                              @NotNull LanguageSupport support) {
        return ClassMembers.writtenMethods(aClass);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new ClassVisitor() {
            @Override
            public void visitMethod(@NotNull PsiMethod method) {
                super.visitMethod(method);
                countMember(method);
            }
        };
    }
}
