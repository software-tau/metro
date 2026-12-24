package stau.metro.metrics.psi;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiLocalVariable;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.PsiUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
///   library (`java.*`, `javax.*`, `kotlin.*`) are never foreign: their data is not that of the design. Nor is the
///   class of arrays, to which `array.length` and `array.clone()` belong ([#isStandardLibrary(PsiClass)]).
///
/// The value is the number of distinct attributes accessed. The same rules sort the attributes that a method accesses
/// for `method.fdp` and `method.laa` ([#accessesOfMethod]): an attribute that is not foreign is **own** if its class
/// is the class measured, one of its superclasses or an anonymous or local class inside it ([#isOwn]); the rest, of
/// the standard library, is neither.
public final class ForeignData {

    /// The packages of the standard library, whose data is never foreign.
    private static final List<String> STANDARD_LIBRARY = List.of("java.", "javax.", "kotlin.");

    private ForeignData() {
    }

    /// An attribute: `key` is the same for a field and for its accessors (the field, or the declaration of the other
    /// language for a class that Java sees of it); `owner` is the class that declares it.
    public record Attribute(@NotNull PsiElement key, @NotNull PsiClass owner) {
    }

    /// The distinct attributes and local variables that some code accesses, sorted: `foreign` maps the key of each
    /// foreign attribute to the key of its class ([#classKey]); `own` holds the keys of the own ones; `locals` the
    /// parameters and local variables it names, for `method.noav`. Those of the standard library that are not own are
    /// in none of them.
    public record Accesses(@NotNull Map<PsiElement, PsiElement> foreign, @NotNull Set<PsiElement> own,
                           @NotNull Set<PsiElement> locals) {

        /// The distinct classes of the foreign attributes (`method.fdp`).
        public int providers() {
            return new HashSet<>(foreign.values()).size();
        }

        /// `method.laa`: the own attributes over the own and foreign ones; nothing when there are none.
        public void locality(@NotNull Measurement out) {
            final int total = own.size() + foreign.size();
            if (total > 0) {
                out.ratio(own.size(), total);
            }
        }

        /// `method.noav`: the distinct variables, local ones and attributes, own or foreign.
        public int variables() {
            final Set<PsiElement> variables = new HashSet<>(locals);
            variables.addAll(own);
            variables.addAll(foreign.keySet());
            return variables.size();
        }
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

    /// Whether the class is of the standard library: by its name, or because it is the class of arrays, which the
    /// platform makes up for `array.length` and `array.clone()` and whose twin in Kotlin is `kotlin.Array`.
    public static boolean isStandardLibrary(@NotNull PsiClass aClass) {
        return PsiUtil.isArrayClass(aClass) || isStandardLibrary(aClass.getQualifiedName());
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
        return !isStandardLibrary(owner) && !isOwn(owner, measured);
    }

    /// Whether data or operations declared in `owner` are own to code of `measured`: `owner` is that class, one of
    /// its superclasses or interfaces, or an anonymous or local class inside it. Never for a `null` `measured`.
    public static boolean isOwn(@NotNull PsiClass owner, @Nullable PsiClass measured) {
        return measured != null && (InheritanceUtil.isInheritorOrSelf(measured, owner, true)
                || ClassTraits.isUnnamed(owner) && PsiTreeUtil.isAncestor(measured, owner, true));
    }

    /// The class that code of the method is measured against: the class with a row that contains it; for a method
    /// of an anonymous or local class, the class whose code that class is part of.
    public static @Nullable PsiClass measuredClassOf(@NotNull PsiMethod method) {
        PsiClass measured = method.getContainingClass();
        while (measured != null && ClassTraits.isUnnamed(measured)) {
            measured = PsiTreeUtil.getParentOfType(measured, PsiClass.class);
        }
        return measured;
    }

    /// What stands for the class in a set of classes: the class itself, or, for a class that Java sees of another
    /// language (Kotlin), its declaration, which is the same however many times it is resolved.
    public static @NotNull PsiElement classKey(@NotNull PsiClass aClass) {
        if (aClass.isPhysical()) {
            return aClass;
        }
        final PsiElement declaration = aClass.getNavigationElement();
        return declaration != null ? declaration : aClass;
    }

    /// What stands for a method among the operations that some code calls: the method itself, or, for a method that
    /// Java sees of another language (Kotlin), its declaration, which is the same however many times it is resolved,
    /// with its name and its number of parameters, since one declaration gives several methods (the getter and the
    /// setter of a property, the overloads of `@JvmOverloads`).
    public static @NotNull Object operationKey(@NotNull PsiMethod method) {
        final PsiElement declaration = method.getNavigationElement();
        if (method.isPhysical() || declaration == null || declaration == method) {
            return method;
        }
        return new SeenMethod(declaration, method.getName(), method.getParameterList().getParametersCount());
    }

    // A method that Java sees of the declaration of another language
    private record SeenMethod(PsiElement declaration, String name, int parameters) {
    }

    /// `method.atfd`: the distinct foreign attributes that the code of the method refers to, that of its lambdas,
    /// anonymous and local classes included. The class it is measured against is [#measuredClassOf] the method.
    public static int ofMethod(@NotNull PsiMethod method) {
        return accessesOfMethod(method).foreign().size();
    }

    /// [#accessesOfMethod(PsiMethod)] worked out once per method and run for the metrics that share it (`method.atfd`,
    /// `method.fdp`, `method.laa` and `method.noav`), kept while its file is in progress ([CurrentFileCache]).
    public static @NotNull Accesses accessesOfMethod(@NotNull PsiMethod method, @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).methodValue(method, Accesses.class, ForeignData::accessesOfMethod);
    }

    /// The distinct attributes that the code of the method refers to, as [#ofMethod] walks it, sorted into foreign
    /// and own (`method.fdp`, `method.laa`), and the parameters and local variables it names (`method.noav`): those
    /// of its lambdas, `catch` clauses, loops, patterns and resources too.
    public static @NotNull Accesses accessesOfMethod(@NotNull PsiMethod method) {
        final PsiClass measured = measuredClassOf(method);
        final Map<PsiElement, PsiElement> foreign = new HashMap<>();
        final Set<PsiElement> own = new HashSet<>();
        final Set<PsiElement> locals = new HashSet<>();
        method.accept(new JavaWalkingVisitor() {
            @Override
            public void visitReferenceExpression(@NotNull PsiReferenceExpression expression) {
                super.visitReferenceExpression(expression);
                final PsiElement target = expression.resolve();
                if (target instanceof PsiLocalVariable || target instanceof PsiParameter) {
                    locals.add(target);
                    return;
                }
                final Attribute attribute = target == null ? null : attributeOf(target);
                if (attribute == null) {
                    return;
                }
                if (isOwn(attribute.owner(), measured)) {
                    own.add(attribute.key());
                } else if (!isStandardLibrary(attribute.owner())) {
                    foreign.put(attribute.key(), classKey(attribute.owner()));
                }
            }
        });
        return new Accesses(foreign, own, locals);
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
