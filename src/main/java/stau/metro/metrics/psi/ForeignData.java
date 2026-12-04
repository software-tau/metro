package stau.metro.metrics.psi;

import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// What is an access to foreign data, for `method.atfd` and `class.atfd` (Access To Foreign Data, Lanza and
/// Marinescu): a reference, in the code measured, to an attribute of a class that is foreign to the class measured.
///
/// - An **attribute** is a field that is not a constant (an enum constant, or a `static final` field with a constant
///   value), read or written directly or through one of its accessors ([Accessors]). A field and its accessors are
///   one attribute. Of a class of another language that Java sees (Kotlin), its getter and setter are its attribute
///   ([LanguageSupport#attributes]).
/// - The class of an attribute is **foreign** to the class measured unless it is that class, one of its superclasses,
///   or an anonymous or local class inside it. Nested and enclosing classes are foreign. The classes of the standard
///   library (`java.*`, `javax.*`, `kotlin.*`) are never foreign: their data is not that of the design.
///
/// The value is the number of distinct attributes accessed.
public final class ForeignData {

    /// The packages of the standard library, whose data is never foreign.
    private static final List<String> STANDARD_LIBRARY = List.of("java.", "javax.", "kotlin.");

    private ForeignData() {
    }

    /// An attribute: `key` is the same for a field and for its accessors (the field, or the declaration of the other
    /// language for a class that Java sees of it); `owner` is the class that declares it.
    public record Attribute(@NotNull PsiElement key, @NotNull PsiClass owner) {
    }

    /// Whether the class with that qualified name is of the standard library; `false` for `null`.
    public static boolean isStandardLibrary(@Nullable String qualifiedName) {
        if (qualifiedName == null) {
            return false;
        }
        for (final String prefix : STANDARD_LIBRARY) {
            if (qualifiedName.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /// The attribute that a target of a reference of Java is, if it is a field that is not a constant or one of its
    /// accessors; `null` otherwise.
    public static @Nullable Attribute attributeOf(@NotNull PsiElement target) {
        return switch (target) {
            case PsiField field -> fieldAttribute(field);
            case PsiMethod method -> accessorAttribute(method);
            default -> null;
        };
    }

    /// Whether data declared in `owner` is foreign to code of `measured` (see the class comment).
    public static boolean isForeign(@NotNull PsiClass owner, @Nullable PsiClass measured) {
        if (isStandardLibrary(owner.getQualifiedName())) {
            return false;
        }
        if (measured == null) {
            return true;
        }
        return !InheritanceUtil.isInheritorOrSelf(measured, owner, true)
                && !(ClassTraits.isUnnamed(owner) && PsiTreeUtil.isAncestor(measured, owner, true));
    }

    /// `method.atfd`: the distinct foreign attributes that the code of the method refers to, that of its lambdas,
    /// anonymous and local classes included. The class it is measured against is the class with a row that contains
    /// it: for a method of an anonymous or local class, the class whose code that class is part of.
    public static int ofMethod(@NotNull PsiMethod method) {
        PsiClass measured = method.getContainingClass();
        while (measured != null && ClassTraits.isUnnamed(measured)) {
            measured = PsiTreeUtil.getParentOfType(measured, PsiClass.class);
        }
        final Set<PsiElement> keys = new HashSet<>();
        final PsiClass row = measured;
        method.accept(new JavaRecursiveElementVisitor() {
            @Override
            public void visitReferenceExpression(@NotNull PsiReferenceExpression expression) {
                super.visitReferenceExpression(expression);
                add(expression, row, keys);
            }
        });
        return keys.size();
    }

    /// `class.atfd`: the distinct foreign attributes that the code of the row of the class refers to
    /// ([OwnCodeVisitor]): that of its anonymous and local classes too, not that of its nested classes.
    public static int ofClass(@NotNull PsiClass aClass) {
        final Set<PsiElement> keys = new HashSet<>();
        aClass.accept(new OwnCodeVisitor() {
            @Override
            public void visitReferenceExpression(@NotNull PsiReferenceExpression expression) {
                super.visitReferenceExpression(expression);
                add(expression, aClass, keys);
            }
        });
        return keys.size();
    }

    private static void add(PsiReferenceExpression expression, @Nullable PsiClass measured, Set<PsiElement> keys) {
        final PsiElement target = expression.resolve();
        if (target == null) {
            return;
        }
        final Attribute attribute = attributeOf(target);
        if (attribute != null && isForeign(attribute.owner(), measured)) {
            keys.add(attribute.key());
        }
    }

    private static @Nullable Attribute fieldAttribute(PsiField field) {
        final PsiClass owner = field.getContainingClass();
        if (owner == null || isConstant(field)) {
            return null;
        }
        return new Attribute(field.isPhysical() ? field : field.getNavigationElement(), owner);
    }

    private static boolean isConstant(PsiField field) {
        return field instanceof PsiEnumConstant || field.hasModifierProperty(PsiModifier.STATIC)
                && field.hasModifierProperty(PsiModifier.FINAL) && field.computeConstantValue() != null;
    }

    private static @Nullable Attribute accessorAttribute(PsiMethod method) {
        final PsiField field = Accessors.fieldOf(method);
        if (field != null) {
            return fieldAttribute(field);
        }
        final PsiClass owner = method.getContainingClass();
        if (owner == null || method.isPhysical() || method.isConstructor()) {
            return null;
        }
        // the getter or the setter of an attribute of a class of another language: the declaration of the attribute
        final PsiElement declaration = method.getNavigationElement();
        if (declaration == null || declaration == method) {
            return null;
        }
        for (final LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
            final List<PsiMember> attributes = support.attributes(owner);
            if (attributes == null) {
                continue;
            }
            for (final PsiMember attribute : attributes) {
                final PsiElement key = attribute.getNavigationElement();
                if (key == declaration || key == declaration.getParent()) {
                    return attribute instanceof PsiField constant && isConstant(constant)
                            ? null : new Attribute(key, owner);
                }
            }
            return null;
        }
        return null;
    }
}
