package stau.metro.metrics.psi;

import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.util.Pair;
import com.intellij.psi.*;
import com.intellij.psi.util.JavaPsiRecordUtil;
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
        return Arrays.stream(aClass.getMethods()).filter(ClassMembers::isWritten).toArray(PsiMethod[]::new);
    }

    /// Whether the method is written in the source ([#declaredMethods]).
    public static boolean isWritten(@NotNull PsiMethod method) {
        return !isGenerated(method);
    }

    /// The methods written in the source ([#declaredMethods]), those that Java does not see included
    /// ([LanguageSupport#hiddenMethods]).
    public static @NotNull List<PsiMethod> writtenMethods(@NotNull PsiClass aClass) {
        final List<PsiMethod> hidden = new ArrayList<>(hiddenMethods(aClass));
        hidden.removeIf(ClassMembers::isGenerated);
        final List<PsiMethod> methods = new ArrayList<>(hidden);
        for (final PsiMethod method : declaredMethods(aClass)) {
            // the hidden one is right about a constructor that Java sees as private
            if (!method.isConstructor() || hidden.stream().noneMatch(other -> other.isConstructor()
                    && other.getNavigationElement() == method.getNavigationElement())) {
                methods.add(method);
            }
        }
        return methods;
    }

    /// The methods of a class of another language that Java does not see ([LanguageSupport#hiddenMethods]).
    public static @NotNull List<PsiMethod> hiddenMethods(@NotNull PsiClass aClass) {
        if (!aClass.isPhysical()) {
            for (final LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
                final List<PsiMethod> hidden = support.hiddenMethods(aClass);
                if (!hidden.isEmpty()) {
                    return hidden;
                }
            }
        }
        return List.of();
    }

    /// Whether the method is an accessor that nobody wrote: that of a property of another language
    /// ([LanguageSupport#isPropertyAccessor]), or one that Lombok generates ([Accessors#isGenerated]).
    public static boolean isGeneratedAccessor(@NotNull PsiMethod method) {
        if (method.isPhysical()) {
            return false;
        }
        for (final LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
            if (support.isPropertyAccessor(method)) {
                return isGenerated(method);
            }
        }
        return Accessors.isGenerated(method);
    }

    /// Whether the method is one that nobody wrote, which the class that declares it has not among its methods
    /// ([#declaredMethods]) nor a subclass among those that it inherits: one that the language of the class adds, the
    /// implicit ones of a record or an enum, and those that Lombok generates.
    public static boolean isGenerated(@NotNull PsiMethod method) {
        return !method.isPhysical() && !Boolean.TRUE.equals(written(method));
    }

    /// Whether the field has a Javadoc comment. That of a declaration with several fields (`int a, b;`) documents all
    /// of them, but PSI gives it only to the first one, the parent of the modifiers that they share.
    public static boolean isDocumented(@NotNull PsiField field) {
        if (field.getDocComment() != null) {
            return true;
        }
        final PsiModifierList modifiers = field.getModifierList();
        return modifiers != null && modifiers.getParent() instanceof PsiField first && first != field
                && first.getDocComment() != null;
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
     * are left out too: an enum or a record gets them from the language, and they are not counted. A method that nobody
     * wrote ({@link #isGenerated}) is no member either, but one of the class still hides the inherited ones of its
     * signature ({@link #ownSignatures}); and an inherited one is left out after the most specific of its signature is
     * chosen, so that the one it hides does not come back. The same goes for the public methods of {@code Object},
     * which hide those that an interface declares again ({@code equals} in {@code Comparator}) from a class, but not
     * from another interface.
     */
    public static List<PsiMethod> memberMethods(@NotNull PsiClass aClass) {
        final Set<MethodSignature> ownSignatures = ownSignatures(aClass);
        final Map<MethodSignature, List<PsiMethod>> inherited = MethodSignatureUtil.createErasedMethodSignatureMap();
        final List<Pair<PsiMethod, PsiSubstitutor>> all = aClass.getAllMethodsAndTheirSubstitutors();
        // java.lang.Enum implements compareTo and describeConstable for the enum, so the abstract ones of Comparable
        // and Constable are not members either
        for (final Pair<PsiMethod, PsiSubstitutor> pair : all) {
            final PsiClass owner = pair.getFirst().getContainingClass();
            if (owner != null && CommonClassNames.JAVA_LANG_ENUM.equals(owner.getQualifiedName())) {
                ownSignatures.add(pair.getFirst().getSignature(pair.getSecond()));
            }
        }
        final Set<PsiMethod> overridden = SuperMethods.unseenOverridden(aClass);
        for (final Pair<PsiMethod, PsiSubstitutor> pair : all) {
            final PsiMethod method = pair.getFirst();
            final PsiClass owner = method.getContainingClass();
            if (owner == null || owner.equals(aClass) || method.isConstructor() ||
                    !isInherited(method, aClass) || method.hasModifierProperty(PsiModifier.STATIC) ||
                    isOfObject(method) &&
                            (aClass.isInterface() || !method.hasModifierProperty(PsiModifier.PUBLIC)) ||
                    CommonClassNames.JAVA_LANG_RECORD.equals(owner.getQualifiedName()) ||
                    CommonClassNames.JAVA_LANG_ENUM.equals(owner.getQualifiedName()) ||
                    overridden.contains(method)) {
                continue;
            }
            final MethodSignature signature = method.getSignature(pair.getSecond());
            if (!ownSignatures.contains(signature)) {
                inherited.computeIfAbsent(signature, key -> new ArrayList<>()).add(method);
            }
        }
        final List<PsiMethod> result = new ArrayList<>(Arrays.asList(declaredMethods(aClass)));
        for (final List<PsiMethod> versions : inherited.values()) {
            // chosen first, left out after: the generated one, or that of Object, still hides what it overrides
            final PsiMethod method = mostSpecific(versions);
            if (!isGenerated(method) && !isOfObject(method)) {
                result.add(method);
            }
        }
        return result;
    }

    private static boolean isOfObject(PsiMethod method) {
        final PsiClass owner = method.getContainingClass();
        return owner != null && CommonClassNames.JAVA_LANG_OBJECT.equals(owner.getQualifiedName());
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

    /// The fields that the class declares, static or not, with those of the components of a record, but not those that
    /// Lombok generates, such as the `log` of `@Slf4j`.
    public static PsiField[] declaredFields(@NotNull PsiClass aClass) {
        return Arrays.stream(aClass.getFields()).filter(field -> !isGenerated(field)).toArray(PsiField[]::new);
    }

    // The fields that Java sees of another language are of its declarations, although they are not physical
    private static boolean isGenerated(PsiField field) {
        return !field.isPhysical() && field.getLanguage().isKindOf(JavaLanguage.INSTANCE)
                && JavaPsiRecordUtil.getComponentForField(field) == null;
    }

    /**
     * The fields counted as the attributes of a class: those it declares ({@link #declaredFields}), static or not,
     * plus every non-static field that its superclasses declare, even private ones. The private fields of
     * {@code java.lang.Enum} (name, ordinal and, in recent JDKs, hash) are left out: an enum gets them from the
     * language, as it gets the methods of {@code Enum}.
     */
    public static List<PsiField> attributeFields(@NotNull PsiClass aClass) {
        final List<PsiField> result = new ArrayList<>();
        for (final PsiField field : aClass.getAllFields()) {
            final PsiClass owner = field.getContainingClass();
            if (owner == null || isGenerated(field)) {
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
     * Which of the inherited methods of a signature is the member (JLS 8.4.8): not one that another of them overrides,
     * concrete or not. Of the rest, that of a superclass, abstract or not, wins over those of the interfaces, and a
     * concrete one of an interface over an abstract one (JLS 8.4.8.4).
     */
    private static PsiMethod mostSpecific(List<PsiMethod> versions) {
        PsiMethod best = null;
        for (final PsiMethod method : versions) {
            if (versions.stream().noneMatch(other -> MethodTraits.isNearer(other, method))
                    && (best == null || isPreferred(method, best))) {
                best = method;
            }
        }
        // broken code, with a cycle in the hierarchy, has only methods that another overrides
        return best == null ? versions.getFirst() : best;
    }

    private static boolean isPreferred(PsiMethod method, PsiMethod best) {
        final boolean inInterface = method.getContainingClass().isInterface();
        if (inInterface != best.getContainingClass().isInterface()) {
            return !inInterface;
        }
        return MethodTraits.isAbstract(best) && !MethodTraits.isAbstract(method);
    }

    /** Constructors written in the source: leaves out the implicit canonical constructor of a record. */
    public static PsiMethod[] declaredConstructors(final PsiClass aClass) {
        return Arrays.stream(aClass.getConstructors()).filter(PsiElement::isPhysical).toArray(PsiMethod[]::new);
    }
}
