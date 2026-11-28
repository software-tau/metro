package stau.metro.metrics.project;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMember;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;

import java.util.List;

class AttributeHidingFactorProjectCalculator extends AbstractHidingFactorProjectCalculator {

    public AttributeHidingFactorProjectCalculator(Metric metric) {
        super(metric);
    }

    /// The attributes that the support gives.
    @Override
    protected @NotNull List<? extends PsiMember> supportMembers(@NotNull PsiClass aClass,
                                                              @NotNull LanguageSupport support) {
        final List<PsiMember> attributes = support.attributes(aClass);
        return attributes == null ? List.of() : attributes;
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new ClassVisitor() {
            @Override
            public void visitField(@NotNull PsiField field) {
                super.visitField(field);
                countMember(field);
            }
        };
    }
}
