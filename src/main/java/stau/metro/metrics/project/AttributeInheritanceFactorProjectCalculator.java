package stau.metro.metrics.project;

import com.intellij.psi.*;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.MethodSignatureUtil;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The attribute inheritance factor (MOOD): the fields that the named classes inherit, over the fields they declare
/// plus those they inherit. Only the non-private fields of ancestors whose source is in the project are inherited, and
/// not one that is hidden (JLS 8.3): the class, or an ancestor between it and the owner of the field, declares another
/// of the same name, of any type and access. The constants of the same name of two unrelated interfaces are both
/// inherited. A class of the graph of a file of a language support counts its attributes, which the support gives, and
/// any class inherits those from it instead of its fields. One that is hidden is not inherited either, nor one whose
/// getter is overridden on the way, as a Kotlin property overrides another.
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
            final List<Attribute> attributes = new ArrayList<>();
            if (own != null) {
                available.add(own.size());
                own.forEach(member -> attributes.add(new Attribute(nameOf(member), member, aClass)));
            }
            countInherited(aClass, attributes);
        }
    }

    // An attribute of a class or of one of its ancestors, with the class that declares it and its name there: that of
    // the property, for the getter of one
    private record Attribute(@Nullable String name, @NotNull PsiMember member, @NotNull PsiClass owner) {
    }

    private static @Nullable String nameOf(PsiMember member) {
        return member.getNavigationElement() instanceof PsiNamedElement declaration
                ? declaration.getName() : member.getName();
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
        available.add(ClassMembers.declaredFields(aClass).length);
        final List<Attribute> attributes = new ArrayList<>();
        for (final PsiField field : ClassMembers.declaredFields(aClass)) {
            attributes.add(new Attribute(field.getName(), field, aClass));
        }
        countInherited(aClass, attributes);
    }

    // Counts those that the class inherits, given its own attributes: of those of its ancestors with source in the
    // project, which a support gives or else are their fields. Private ones are looked at too, as they hide others
    private void countInherited(PsiClass aClass, List<Attribute> own) {
        final List<Attribute> attributes = new ArrayList<>(own);
        final Set<PsiClass> ancestors = new LinkedHashSet<>();
        InheritanceUtil.getSuperClasses(aClass, ancestors, true);
        for (final PsiClass ancestor : ancestors) {
            if (ClassTraits.isCompiled(ancestor)) {
                continue;
            }
            final List<PsiMember> given = supportAttributes(ancestor);
            for (final PsiMember member : given != null ? given : List.of(ClassMembers.declaredFields(ancestor))) {
                attributes.add(new Attribute(nameOf(member), member, ancestor));
            }
        }
        final Map<String, Set<PsiClass>> ownersByName = new HashMap<>();
        for (final Attribute attribute : attributes) {
            ownersByName.computeIfAbsent(attribute.name(), name -> new HashSet<>()).add(attribute.owner());
        }
        for (final Attribute attribute : attributes) {
            if (!attribute.owner().equals(aClass) && ClassMembers.isInherited(attribute.member(), aClass)
                    && !isHidden(attribute, aClass, ownersByName.get(attribute.name()))) {
                inherited.increment();
                available.increment();
            }
        }
    }

    // Whether the attribute is redeclared on every way from the class up to its owner. `owners` are the classes that
    // declare one of its name: with one alone nothing hides it, and only a getter that is not final can be overridden,
    // by a property without state, which is no attribute
    private static boolean isHidden(Attribute attribute, PsiClass aClass, Set<PsiClass> owners) {
        final PsiMethod getter = attribute.member() instanceof PsiMethod method
                && !method.hasModifierProperty(PsiModifier.FINAL) ? method : null;
        return (owners.size() > 1 || getter != null)
                && !isReached(attribute.owner(), aClass, owners, getter, new HashSet<>());
    }

    // Whether some way from `heir` up to the owner of the attribute goes only through classes that do not redeclare it
    private static boolean isReached(PsiClass owner, PsiClass heir, Set<PsiClass> owners, @Nullable PsiMethod getter,
                                     Set<PsiClass> visited) {
        if (heir.equals(owner)) {
            return true;
        }
        if (!visited.add(heir) || owners.contains(heir) || getter != null && declares(heir, getter)) {
            return false;
        }
        for (final PsiClass parent : heir.getSupers()) {
            if (isReached(owner, parent, owners, getter, visited)) {
                return true;
            }
        }
        return false;
    }

    // Whether the class has a getter like that one, of a property that overrides its own: one that Java sees, or one
    // that it does not, which has the name of the property
    private static boolean declares(PsiClass aClass, PsiMethod getter) {
        return MethodSignatureUtil.findMethodBySignature(aClass, getter, false) != null
                || ClassMembers.hiddenMethods(aClass).stream()
                .anyMatch(hidden -> hidden.getName().equals(getter.getName()));
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        sink.record(metric, context.getProject(), inherited.get(), available.get());
    }
}
