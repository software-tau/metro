package stau.metro.metrics.project;

import com.intellij.psi.*;
import com.intellij.psi.util.InheritanceUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.StagedCount;
import stau.metro.metrics.StagedSet;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.JavaWalkingVisitor;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// The attribute inheritance factor (MOOD): the fields that the named classes inherit, over the fields they declare
/// plus those they inherit. Only the non-private fields of ancestors whose source is in the project are inherited. A
/// class of the graph of a file of a language support counts its attributes, which the support gives, and inherits
/// the non-private attributes of each ancestor with source in the project: those that a support gives, else its
/// fields.
class AttributeInheritanceFactorProjectCalculator extends VisitingAccumulator {

    private final StagedCount inherited = staging.count();
    private final StagedCount available = staging.count();
    // the classes of the files of a language support already counted in this run
    private final StagedSet<PsiClass> countedSupportClasses = staging.set();

    public AttributeInheritanceFactorProjectCalculator(Metric metric) {
        super(metric);
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new JavaWalkingVisitor() {
            @Override
            public void visitClass(@NotNull PsiClass aClass) {
                super.visitClass(aClass);
                if (!ClassTraits.isAnonymousOrLocal(aClass)) {
                    count(aClass);
                }
            }
        };
    }

    /// Counts each class of the graph of the file once in the run: files with `@JvmMultifileClass` share their file
    /// class.
    @Override
    protected void processSupportFile(@NotNull PsiFile file, @NotNull LanguageSupport support) {
        for (final PsiClass aClass : support.graphClasses(file)) {
            if (ClassTraits.isAnonymousOrLocal(aClass) || !countedSupportClasses.add(aClass)) {
                continue;
            }
            final List<PsiMember> own = support.attributes(aClass);
            available.add(own == null ? 0 : own.size());
            final Set<PsiClass> ancestors = new LinkedHashSet<>();
            InheritanceUtil.getSuperClasses(aClass, ancestors, true);
            for (final PsiClass ancestor : ancestors) {
                if (ClassTraits.isCompiled(ancestor)) {
                    continue;
                }
                final List<PsiMember> attributes = supportAttributes(ancestor);
                final List<PsiMember> members = attributes != null ? attributes : List.of(ancestor.getFields());
                for (final PsiMember member : members) {
                    if (ClassMembers.isInherited(member, aClass)) {
                        inherited.increment();
                        available.increment();
                    }
                }
            }
        }
    }

    // The attributes of the class that the first registered support that has them gives
    private static @Nullable List<PsiMember> supportAttributes(PsiClass aClass) {
        for (final LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
            final List<PsiMember> attributes = support.attributes(aClass);
            if (attributes != null) {
                return attributes;
            }
        }
        return null;
    }

    private void count(PsiClass aClass) {
        available.add(aClass.getFields().length);
        for (final PsiField field : aClass.getAllFields()) {
            final PsiClass owner = field.getContainingClass();
            if (owner == null || owner.equals(aClass) || ClassTraits.isCompiled(owner)
                    || !ClassMembers.isInherited(field, aClass)) {
                continue;
            }
            inherited.increment();
            available.increment();
        }
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        sink.record(metric, context.getProject(), inherited.get(), available.get());
    }
}
