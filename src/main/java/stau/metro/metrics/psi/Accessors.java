package stau.metro.metrics.psi;

import com.intellij.psi.CommonClassNames;
import com.intellij.psi.PsiAssignmentExpression;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiCodeBlock;
import com.intellij.psi.PsiDeconstructionPattern;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiExpressionStatement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiPattern;
import com.intellij.psi.PsiRecordComponent;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiReturnStatement;
import com.intellij.psi.PsiStatement;
import com.intellij.psi.PsiThisExpression;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeTestPattern;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.PsiUnnamedPattern;
import com.intellij.psi.JavaTokenType;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.JavaPsiRecordUtil;
import com.intellij.psi.util.PsiUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/// The getters and setters of a Java class that the metrics of Lanza and Marinescu (`method.atfd`, `class.atfd`,
/// `class.woc`) recognize: a method that follows the naming convention and whose body does nothing but read or write
/// one field.
///
/// - A **getter** is named `getX` (or `isX`, returning `boolean` or `Boolean`), has no parameters, returns a value
///   and its body is the single statement `return f;` or `return this.f;`.
/// - A **setter** is named `setX`, has one parameter, returns `void` and its body is the single statement `f = p;`
///   or `this.f = p;`, with `p` its parameter.
/// - The accessor of a **record** component, written or implicit, is a getter whatever its name, if written with the
///   body `return x;` or `return this.x;`.
/// - A method of a **compiled** class (no source to read) is an accessor by the convention alone, when its class or a
///   superclass declares a field with the name of the property (`getFirstName` and `firstName`). In a Kotlin class the
///   property may be of an object or of a companion object, whose field is static.
///
/// `f` is a field of the class of the method or of one of its superclasses. An abstract method, a method with any
/// other body and a constructor are never accessors.
public final class Accessors {

    private Accessors() {
    }

    /// Whether the method is a getter or a setter by the rules above.
    public static boolean isAccessor(@NotNull PsiMethod method) {
        return fieldOf(method) != null;
    }

    /// The field that the method reads or writes, if it is a getter or a setter by the rules above; `null` otherwise.
    public static @Nullable PsiField fieldOf(@NotNull PsiMethod method) {
        final PsiClass owner = method.getContainingClass();
        if (method.isConstructor() || owner == null) {
            return null;
        }
        final PsiRecordComponent component = JavaPsiRecordUtil.getRecordComponentForAccessor(method);
        if (component != null) {
            final PsiField field = JavaPsiRecordUtil.getFieldForComponent(component);
            final PsiCodeBlock body = method.getBody();
            return body == null || field != null && field.equals(returnedField(owner, body)) ? field : null;
        }
        final String name = method.getName();
        final boolean getter = isGetterSignature(method, name);
        final boolean setter = !getter && isSetterSignature(method, name);
        if (!getter && !setter) {
            return null;
        }
        final PsiCodeBlock body = method.getBody();
        if (body == null) {
            if (!ClassTraits.isCompiled(method) || method.hasModifierProperty(PsiModifier.ABSTRACT)) {
                return null;
            }
            final PsiField field = owner.findFieldByName(propertyName(name), true);
            if (field != null && field.hasModifierProperty(PsiModifier.STATIC)
                    == method.hasModifierProperty(PsiModifier.STATIC)) {
                return field;
            }
            return ForeignData.isCompiledKotlin(owner) ? fieldOfCompiledKotlin(owner, name) : null;
        }
        return getter ? returnedField(owner, body) : assignedField(owner, method, body);
    }

    /// The accessors that a record pattern calls to match the components (`o instanceof Point(int x, int y)`, JLS
    /// 14.30.2): each one is a use of its component, although the code does not name it. Not that of a component that
    /// the pattern leaves out (`_`).
    public static @NotNull List<PsiMethod> calledBy(@NotNull PsiDeconstructionPattern pattern) {
        final PsiClass record = PsiUtil.resolveClassInClassTypeOnly(pattern.getTypeElement().getType());
        final PsiRecordComponent[] components = record == null ? PsiRecordComponent.EMPTY_ARRAY
                : record.getRecordComponents();
        final PsiPattern[] patterns = pattern.getDeconstructionList().getDeconstructionComponents();
        final List<PsiMethod> called = new ArrayList<>();
        for (int i = 0; i < Math.min(components.length, patterns.length); i++) {
            final PsiMethod accessor = isUnnamed(patterns[i]) ? null
                    : JavaPsiRecordUtil.getAccessorForRecordComponent(components[i]);
            if (accessor != null) {
                called.add(accessor);
            }
        }
        return called;
    }

    // `_`, `var _` or `int _`
    private static boolean isUnnamed(PsiPattern pattern) {
        return pattern instanceof PsiUnnamedPattern || pattern instanceof PsiTypeTestPattern test
                && (test.getPatternVariable() == null || test.getPatternVariable().isUnnamed());
    }

    /// Whether the method is a getter or a setter that nobody wrote, which Lombok generates for a field of its class:
    /// it is one whatever its name, its body and what it returns (`fluent`, `chain`, `prefix`, `lazy`). The `withX` of
    /// `@With`, which gives another object, is not.
    public static boolean isGenerated(@NotNull PsiMethod method) {
        final PsiClass owner = method.getContainingClass();
        if (method.isPhysical() || method.isConstructor() || owner == null
                || !(method.getNavigationElement() instanceof PsiField field) || !field.isPhysical()
                || !owner.equals(field.getContainingClass())) {
            return false;
        }
        return switch (method.getParameterList().getParametersCount()) {
            case 0 -> true;
            case 1 -> !isProperty(method.getName(), "with") || method.getName().equals(field.getName());
            default -> false;
        };
    }

    private static boolean isGetterSignature(PsiMethod method, String name) {
        if (!method.getParameterList().isEmpty()) {
            return false;
        }
        final PsiType type = method.getReturnType();
        if (type == null || PsiTypes.voidType().equals(type)) {
            return false;
        }
        return isProperty(name, "get") || isProperty(name, "is")
                && (PsiTypes.booleanType().equals(type) || type.equalsToText(CommonClassNames.JAVA_LANG_BOOLEAN));
    }

    private static boolean isSetterSignature(PsiMethod method, String name) {
        return method.getParameterList().getParametersCount() == 1
                && PsiTypes.voidType().equals(method.getReturnType()) && isProperty(name, "set");
    }

    // `getName` is a property, `getaway` and `get` are not
    private static boolean isProperty(String name, String prefix) {
        return name.length() > prefix.length() && name.startsWith(prefix)
                && Character.isUpperCase(name.charAt(prefix.length()));
    }

    // The name of the property, as the JavaBeans convention decapitalizes it: `getFirstName` is `firstName`, but
    // `getURL` is `URL`
    private static String propertyName(String accessor) {
        final String property = accessor.substring(accessor.startsWith("is") ? 2 : 3);
        if (property.length() > 1 && Character.isUpperCase(property.charAt(1))) {
            return property;
        }
        return Character.toLowerCase(property.charAt(0)) + property.substring(1);
    }

    // The field of the property of a compiled Kotlin class with an accessor of that name: `size`, `Size`, or `isSize`,
    // whose accessors are `isSize` and `setSize`, never `getSize`. It is of the class, static in an object and in the
    // companion of an interface; that of the companion of a class is a static one of the class that contains it
    private static @Nullable PsiField fieldOfCompiledKotlin(PsiClass owner, String accessor) {
        final String property = accessor.substring(accessor.startsWith("is") ? 2 : 3);
        final PsiClass outer = ForeignData.designClassOf(owner);
        final String decapitalized = Character.toLowerCase(property.charAt(0)) + property.substring(1);
        for (final String name : accessor.startsWith("get") ? List.of(decapitalized, property)
                : List.of(decapitalized, property, "is" + property)) {
            final PsiField field = owner.findFieldByName(name, false);
            if (field != null) {
                return field;
            }
            final PsiField ofCompanion = outer.equals(owner) ? null : outer.findFieldByName(name, false);
            if (ofCompanion != null && ofCompanion.hasModifierProperty(PsiModifier.STATIC)) {
                return ofCompanion;
            }
        }
        return null;
    }

    // `return f;` or `return this.f;`, the only statement of the body
    private static @Nullable PsiField returnedField(PsiClass owner, PsiCodeBlock body) {
        final PsiStatement[] statements = body.getStatements();
        if (statements.length != 1 || !(statements[0] instanceof PsiReturnStatement statement)) {
            return null;
        }
        return fieldOfClass(owner, statement.getReturnValue());
    }

    // `f = p;` or `this.f = p;`, the only statement of the body, with `p` the parameter of the method
    private static @Nullable PsiField assignedField(PsiClass owner, PsiMethod method, PsiCodeBlock body) {
        final PsiStatement[] statements = body.getStatements();
        if (statements.length != 1 || !(statements[0] instanceof PsiExpressionStatement statement)
                || !(statement.getExpression() instanceof PsiAssignmentExpression assignment)
                || assignment.getOperationTokenType() != JavaTokenType.EQ) {
            return null;
        }
        final PsiParameter parameter = method.getParameterList().getParameter(0);
        if (!(PsiUtil.skipParenthesizedExprDown(assignment.getRExpression()) instanceof PsiReferenceExpression value)
                || value.getQualifierExpression() != null || parameter == null
                || !parameter.equals(value.resolve())) {
            return null;
        }
        return fieldOfClass(owner, assignment.getLExpression());
    }

    // The field that the expression names, if it is `f` or `this.f` and `f` is of the class or of a superclass
    private static @Nullable PsiField fieldOfClass(PsiClass owner, @Nullable PsiExpression expression) {
        if (!(PsiUtil.skipParenthesizedExprDown(expression) instanceof PsiReferenceExpression reference)) {
            return null;
        }
        final PsiExpression qualifier = reference.getQualifierExpression();
        if (qualifier != null && !(qualifier instanceof PsiThisExpression self && self.getQualifier() == null)) {
            return null;
        }
        final PsiElement target = reference.resolve();
        return target instanceof PsiField field && field.getContainingClass() != null
                && InheritanceUtil.isInheritorOrSelf(owner, field.getContainingClass(), true) ? field : null;
    }
}
