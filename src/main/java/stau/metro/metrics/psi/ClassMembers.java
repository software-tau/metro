package stau.metro.metrics.psi;

import com.intellij.openapi.util.Pair;
import com.intellij.psi.*;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.MethodSignature;
import com.intellij.psi.util.MethodSignatureUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The members of a class that the metrics count: its methods, constructors and attributes.
public final class ClassMembers {

    private ClassMembers() {
    }

    /**
     * Methods written in the source: leaves out those synthesized for enums and records, and those that the language
     * of a class of a language support adds to it ({@link LanguageSupport#isWritten}).
     */
    public static PsiMethod[] declaredMethods(final PsiClass aClass) {
        return Arrays.stream(aClass.getMethods())
                .filter(method -> method.isPhysical() || Boolean.TRUE.equals(written(method)))
                .toArray(PsiMethod[]::new);
    }

    /// Whether the method is one that the language of its class added without anybody writing it: not physical,
    /// and some registered support answers `false` to `isWritten`. Never `true` for a method of Java.
    public static boolean isGenerated(@NotNull PsiMethod method) {
        return !method.isPhysical() && Boolean.FALSE.equals(written(method));
    }

    // The answer of the first registered support that has one; asked only of a method that is not physical
    private static @Nullable Boolean written(PsiMethod method) {
        for (final LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
            final Boolean answer = support.isWritten(method);
            if (answer != null) {
                return answer;
            }
        }
        return null;
    }

    /**
     * Member methods (JLS 8.4.8, 9.4.1): the methods the class declares, plus each inherited method once per signature
     * (the most specific one). The constructors the class declares count as its own methods; inherited constructors,
     * the private and static methods of supertypes, those with package access of another package ({@link
     * #isInherited}) and the methods of {@code java.lang.Object} are left out. The methods of {@code java.lang.Enum}
     * (name, ordinal, compareTo and so on) and the abstract equals, hashCode and toString of {@code java.lang.Record}
     * are left out too: an enum or a record gets them from the language, and they are not counted. A method that the
     * language of a supported class generated ({@link #isGenerated}) is no member either, but one of the class still
     * hides the inherited ones of its signature ({@link #ownSignatures}); and an inherited one is left out after the
     * most specific of its signature is chosen, so that the one it hides does not come back.
     */
    public static List<PsiMethod> memberMethods(@NotNull PsiClass aClass) {
        final Set<MethodSignature> ownSignatures = ownSignatures(aClass);
        final Map<MethodSignature, PsiMethod> inherited = MethodSignatureUtil.createErasedMethodSignatureMap();
        final List<Pair<PsiMethod, PsiSubstitutor>> all = aClass.getAllMethodsAndTheirSubstitutors();
        // java.lang.Enum implements compareTo and describeConstable for the enum, so the abstract ones of Comparable
        // and Constable are not members either
        for (final Pair<PsiMethod, PsiSubstitutor> pair : all) {
            final PsiClass owner = pair.getFirst().getContainingClass();
            if (owner != null && CommonClassNames.JAVA_LANG_ENUM.equals(owner.getQualifiedName())) {
                ownSignatures.add(pair.getFirst().getSignature(pair.getSecond()));
            }
        }
        for (final Pair<PsiMethod, PsiSubstitutor> pair : all) {
            final PsiMethod method = pair.getFirst();
            final PsiClass owner = method.getContainingClass();
            if (owner == null || owner.equals(aClass) || method.isConstructor() ||
                    !isInherited(method, aClass) || method.hasModifierProperty(PsiModifier.STATIC) ||
                    CommonClassNames.JAVA_LANG_OBJECT.equals(owner.getQualifiedName()) ||
                    CommonClassNames.JAVA_LANG_RECORD.equals(owner.getQualifiedName()) ||
                    CommonClassNames.JAVA_LANG_ENUM.equals(owner.getQualifiedName())) {
                continue;
            }
            final MethodSignature signature = method.getSignature(pair.getSecond());
            if (!ownSignatures.contains(signature)) {
                inherited.merge(signature, method, ClassMembers::moreSpecific);
            }
        }
        final List<PsiMethod> result = new ArrayList<>(Arrays.asList(declaredMethods(aClass)));
        for (final PsiMethod method : inherited.values()) {
            // chosen first, left out after: the generated one still hides what it overrides
            if (!isGenerated(method)) {
                result.add(method);
            }
        }
        return result;
    }

    /// The signatures of the methods that the class has of its own, which it does not inherit: those it declares and
    /// those that nobody wrote, that is, those its language generated and, in a record, the accessors of its components
    /// and `equals`, `hashCode` and `toString` (JLS 8.10.3). A set of the caller.
    public static @NotNull Set<MethodSignature> ownSignatures(@NotNull PsiClass aClass) {
        final Set<MethodSignature> signatures = MethodSignatureUtil.createErasedMethodSignatureSet();
        for (final PsiMethod method : aClass.getMethods()) {
            if (!method.isConstructor()) {
                signatures.add(method.getSignature(PsiSubstitutor.EMPTY));
            }
        }
        final PsiClass record = aClass.isRecord() ? aClass.getSuperClass() : null;
        if (record != null) {
            // the platform gives the accessors only; the other three are those that java.lang.Record declares
            for (final PsiMethod method : record.getMethods()) {
                if (!method.isConstructor()) {
                    signatures.add(method.getSignature(PsiSubstitutor.EMPTY));
                }
            }
        }
        return signatures;
    }

    /// Whether the access of a member of a supertype lets the class inherit it (JLS 8.2): not a private one; one with
    /// package access, only if the class and every class between it and the owner are of the package of the owner.
    public static boolean isInherited(@NotNull PsiMember member, @NotNull PsiClass aClass) {
        if (member.hasModifierProperty(PsiModifier.PRIVATE)) {
            return false;
        }
        final PsiClass owner = member.getContainingClass();
        if (owner == null || !member.hasModifierProperty(PsiModifier.PACKAGE_LOCAL)) {
            return true;
        }
        final String ownerPackage = ElementLocation.packageNameOf(owner);
        final Set<PsiClass> visited = new HashSet<>();
        for (PsiClass heir = aClass; heir != null && !heir.equals(owner) && visited.add(heir);
             heir = heir.getSuperClass()) {
            if (!ownerPackage.equals(ElementLocation.packageNameOf(heir))) {
                return false;
            }
        }
        return true;
    }

    /**
     * The fields counted as the attributes of a class: those it declares (static or not, including the implicit
     * fields of a record's components), plus every non-static field of its superclasses, even private ones. The
     * private fields of {@code java.lang.Enum} (name, ordinal and, in recent JDKs, hash) are left out: an enum gets
     * them from the language, as it gets the methods of {@code Enum}.
     */
    public static List<PsiField> attributeFields(@NotNull PsiClass aClass) {
        final List<PsiField> result = new ArrayList<>();
        for (final PsiField field : aClass.getAllFields()) {
            final PsiClass owner = field.getContainingClass();
            if (owner == null) {
                continue;
            }
            if (owner.equals(aClass) || !field.hasModifierProperty(PsiModifier.STATIC) &&
                    !CommonClassNames.JAVA_LANG_ENUM.equals(owner.getQualifiedName())) {
                result.add(field);
            }
        }
        return result;
    }

    /**
     * Which of two inherited methods with the same signature is the member (JLS 8.4.8): a superclass method, abstract
     * or not, wins over an interface method; between interface methods a concrete one wins over an abstract one
     * (JLS 8.4.8.4); otherwise the one declared in a subtype.
     */
    private static PsiMethod moreSpecific(PsiMethod a, PsiMethod b) {
        final boolean aInInterface = a.getContainingClass() != null && a.getContainingClass().isInterface();
        final boolean bInInterface = b.getContainingClass() != null && b.getContainingClass().isInterface();
        if (aInInterface != bInInterface) {
            return aInInterface ? b : a;
        }
        if (MethodTraits.isAbstract(a) != MethodTraits.isAbstract(b)) {
            return MethodTraits.isAbstract(a) ? b : a;
        }
        return InheritanceUtil.isInheritorOrSelf(b.getContainingClass(), a.getContainingClass(), true) ? b : a;
    }

    /** Constructors written in the source: leaves out the implicit canonical constructor of a record. */
    public static PsiMethod[] declaredConstructors(final PsiClass aClass) {
        return Arrays.stream(aClass.getConstructors()).filter(PsiElement::isPhysical).toArray(PsiMethod[]::new);
    }
}
