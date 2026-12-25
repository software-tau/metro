package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstantInitializer;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotated;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtModifierListOwner;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtPrimaryConstructor;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/// The members of a Kotlin class that the metrics count, by "El modelo de miembros" of the design.
final class KotlinMembers {

    private static final Pattern COMPONENT = Pattern.compile("component\\d+");

    private KotlinMembers() {
    }

    /// A property that only promises accessors: without initializer, delegate or accessor with a body, and
    /// `abstract` or declared in an interface.
    static boolean isAbstractProperty(@NotNull KtProperty property) {
        if (property.hasInitializer() || property.hasDelegate()) {
            return false;
        }
        for (final KtPropertyAccessor accessor : property.getAccessors()) {
            if (accessor.hasBody()) {
                return false;
            }
        }
        return property.hasModifier(KtTokens.ABSTRACT_KEYWORD)
                || property.getParent() != null && property.getParent().getParent() instanceof KtClass aClass
                && aClass.isInterface();
    }

    /// A property with state, by the rule "tiene campo" of the design: not abstract nor an extension, and it has an
    /// initializer, a delegate or `lateinit`, or it lacks the body of its getter (of its setter too, for a `var`),
    /// or the body of one of its accessors names `field`. Only the tree is read.
    static boolean isStored(@NotNull KtProperty property) {
        if (isAbstractProperty(property) || property.getReceiverTypeReference() != null) {
            return false;
        }
        if (property.hasInitializer() || property.hasDelegate() || property.hasModifier(KtTokens.LATEINIT_KEYWORD)) {
            return true;
        }
        final KtPropertyAccessor getter = property.getGetter();
        if (getter == null || !getter.hasBody()) {
            return true;
        }
        final KtPropertyAccessor setter = property.getSetter();
        if (property.isVar() && (setter == null || !setter.hasBody())) {
            return true;
        }
        return namesField(getter) || setter != null && namesField(setter);
    }

    private static boolean namesField(KtPropertyAccessor accessor) {
        final boolean[] found = {false};
        accessor.acceptChildren(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtNameReferenceExpression reference && isBackingField(reference)) {
                    found[0] = true;
                    stopWalking();
                    return;
                }
                super.visitElement(element);
            }
        });
        return found[0];
    }

    /// Whether the reference is the `field` identifier of an accessor: named `field`, not the selector of a
    /// qualified expression (`node.field`) and not resolving to a parameter or a local variable of that name.
    static boolean isBackingField(@NotNull KtNameReferenceExpression reference) {
        if (!"field".equals(reference.getReferencedName())) {
            return false;
        }
        if (reference.getParent() instanceof KtQualifiedExpression qualified
                && qualified.getSelectorExpression() == reference) {
            return false;
        }
        final PsiElement target = reference.getReference() == null ? null : reference.getReference().resolve();
        return !(target instanceof KtParameter) && !(target instanceof KtProperty property && property.isLocal());
    }

    /// The attributes that the class declares: the `val` and `var` parameters of its primary constructor (not of an
    /// `annotation class`, whose parameters are methods, as in Java), the stored properties of its body and its enum
    /// entries, in that order.
    static @NotNull List<KtDeclaration> attributes(@NotNull KtClassOrObject aClass) {
        final List<KtDeclaration> attributes = new ArrayList<>();
        for (final KtParameter parameter : aClass.getPrimaryConstructorParameters()) {
            if (parameter.hasValOrVar() && !aClass.isAnnotation()) {
                attributes.add(parameter);
            }
        }
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtProperty property && isStored(property)) {
                attributes.add(property);
            }
        }
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtEnumEntry) {
                attributes.add(declaration);
            }
        }
        return attributes;
    }

    /// The public members of a class for `class.woc`, and how many of them are functional.
    record Weight(int functional, int members) {
    }

    /// `class.woc`, as `WeightOfClassCalculator` does for Java, with the members that Java sees of the class: a public
    /// property is its getter, and also its setter if it is a `var` whose setter is public; a `const val` or a
    /// `@JvmField` property is one public field. The accessors of a property with state ([#isStored]) are data, those
    /// of a computed, abstract or extension property are functional, as a getter with any other body is for Java. A
    /// public named function is functional. A `val` or `var` parameter of the primary constructor is a property;
    /// constructors, enum entries and what the compiler generates (`copy`, `componentN`...) are not members. Public is
    /// without a visibility modifier or `public`: `internal` is not.
    static @NotNull Weight weight(@NotNull KtClassOrObject aClass) {
        int members = 0;
        int functional = 0;
        for (final KtParameter parameter : aClass.getPrimaryConstructorParameters()) {
            if (parameter.hasValOrVar() && !aClass.isAnnotation() && isPublic(parameter)) {
                members += isJvmField(parameter) || !parameter.isMutable() ? 1 : 2;
            }
        }
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtProperty property && isPublic(property)) {
                if (property.hasModifier(KtTokens.CONST_KEYWORD) || isJvmField(property)) {
                    members++;
                    continue;
                }
                final KtPropertyAccessor setter = property.getSetter();
                final int accessors = property.isVar() && (setter == null || isPublic(setter)) ? 2 : 1;
                members += accessors;
                if (!isStored(property)) {
                    functional += accessors;
                }
            } else if (declaration instanceof KtNamedFunction function && function.getName() != null
                    && isPublic(function)) {
                members++;
                functional++;
            }
        }
        return new Weight(functional, members);
    }

    private static boolean isPublic(KtModifierListOwner declaration) {
        return !declaration.hasModifier(KtTokens.PRIVATE_KEYWORD)
                && !declaration.hasModifier(KtTokens.PROTECTED_KEYWORD)
                && !declaration.hasModifier(KtTokens.INTERNAL_KEYWORD);
    }

    private static boolean isJvmField(KtAnnotated declaration) {
        for (final KtAnnotationEntry annotation : declaration.getAnnotationEntries()) {
            if (annotation.getShortName() != null && "JvmField".equals(annotation.getShortName().asString())) {
                return true;
            }
        }
        return false;
    }

    // The declaration of a class that Java sees; that of an enum entry with a body is known by its constant only
    private static PsiElement declarationOf(PsiClass aClass) {
        return aClass instanceof PsiEnumConstantInitializer body
                ? body.getEnumConstant().getNavigationElement() : aClass.getNavigationElement();
    }

    /// For a method that Java sees of a class of a Kotlin source file, whether it is an operation, by the table
    /// "Operaciones" of the design; `null` for any other method (a physical one, one whose navigation element is
    /// itself or is not of a Kotlin source file).
    static @Nullable Boolean isWritten(@NotNull PsiMethod method) {
        if (method.isPhysical()) {
            return null;
        }
        final PsiElement declaration = method.getNavigationElement();
        if (declaration == method || !(declaration instanceof KtElement)
                || !(declaration.getContainingFile() instanceof KtFile file) || file.isCompiled()) {
            return null;
        }
        final PsiClass owner = method.getContainingClass();
        if (owner == null) {
            return false;
        }
        final boolean written = switch (declaration) {
            case KtNamedFunction function -> function.getName() != null;
            case KtSecondaryConstructor ignored -> true;
            // the constructor, not `copy`
            case KtPrimaryConstructor ignored -> method.isConstructor();
            case KtPropertyAccessor accessor -> accessor.hasBody();
            case KtProperty property -> {
                if (isAbstractProperty(property)) {
                    yield true;
                }
                final KtPropertyAccessor accessor = isSetter(method) ? property.getSetter() : property.getGetter();
                yield accessor != null && accessor.hasBody();
            }
            // a parameter of an annotation class: a method, as the member of a Java annotation
            case KtParameter parameter when owner.isAnnotationType() -> parameter.hasValOrVar();
            // the class (the constructor nobody wrote, the methods of a data class or an enum class) or a parameter
            // (its default accessors, `componentN`)
            default -> false;
        };
        // a declaration of another class: the static copy of `@JvmStatic`, the methods of a delegation `by`. A class
        // without a node (an object expression, a local class, an enum entry) is known by its declaration
        if (!written || !owner.equals(KotlinGraph.nodeOf(declaration))
                && declarationOf(owner) != PsiTreeUtil.getParentOfType(declaration, KtClassOrObject.class)) {
            return false;
        }
        // of the methods of `@JvmOverloads`, which share the declaration, the first one
        for (final PsiMethod other : owner.getMethods()) {
            if (other.getNavigationElement() == declaration && isSetter(other) == isSetter(method)
                    && other.isConstructor() == method.isConstructor()) {
                return other.equals(method);
            }
        }
        return true;
    }

    /// The attributes of the node ([#attributes] of its class; the stored top-level properties, for a file class),
    /// each as the method of the node whose navigation element is the attribute and that is its getter (not a
    /// constructor, not a setter, not a `componentN`), else the field with that navigation element, looked for in
    /// the node and in the classes that contain it; `null` if the class is not a node of a Kotlin source file.
    static @Nullable List<PsiMember> attributeMembers(@NotNull PsiClass node) {
        if (node.isPhysical()) {
            return null;
        }
        final PsiElement declaration = node.getNavigationElement();
        final List<KtDeclaration> attributes = new ArrayList<>();
        if (declaration instanceof KtClassOrObject aClass && !aClass.getContainingKtFile().isCompiled()) {
            attributes.addAll(attributes(aClass));
        } else if (declaration instanceof KtFile file && !file.isCompiled()) {
            for (final KtFile part : filesOf(node, file)) {
                for (final KtDeclaration topLevel : part.getDeclarations()) {
                    if (topLevel instanceof KtProperty property && isStored(property)) {
                        attributes.add(property);
                    }
                }
            }
        } else {
            return null;
        }
        final List<PsiMember> members = new ArrayList<>();
        for (final KtDeclaration attribute : attributes) {
            final PsiMember member = memberOf(attribute, node);
            if (member != null) {
                members.add(member);
            }
        }
        return members;
    }

    // The files of a file class: that of its declaration and those of the declarations of its members, since the
    // file class of `@JvmMultifileClass` has the members of all its files and the declaration of only one of them
    private static Set<KtFile> filesOf(PsiClass fileClass, KtFile declaration) {
        final Set<KtFile> files = new LinkedHashSet<>();
        files.add(declaration);
        final List<PsiMember> members = new ArrayList<>(List.of(fileClass.getMethods()));
        members.addAll(List.of(fileClass.getFields()));
        for (final PsiMember member : members) {
            if (member.getNavigationElement() instanceof KtElement element
                    && element.getContainingFile() instanceof KtFile file && !file.isCompiled()) {
                files.add(file);
            }
        }
        return files;
    }

    private static @Nullable PsiMember memberOf(KtDeclaration attribute, PsiClass node) {
        for (final PsiMethod method : node.getMethods()) {
            if (method.getNavigationElement() == attribute && !method.isConstructor() && !isSetter(method)
                    && !COMPONENT.matcher(method.getName()).matches()) {
                return method;
            }
        }
        for (PsiClass aClass = node; aClass != null; aClass = aClass.getContainingClass()) {
            for (final PsiField field : aClass.getFields()) {
                if (field.getNavigationElement() == attribute) {
                    return field;
                }
            }
        }
        return null;
    }

    // The getter and the setter of a property share the declaration: the setter returns void
    private static boolean isSetter(PsiMethod method) {
        return PsiTypes.voidType().equals(method.getReturnType());
    }
}
