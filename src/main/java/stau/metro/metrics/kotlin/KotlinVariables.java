package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCallableDeclaration;
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstructor;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry;
import org.jetbrains.kotlin.psi.KtFunctionLiteral;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtNullableType;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtSuperTypeListEntry;
import org.jetbrains.kotlin.psi.KtTypeElement;
import org.jetbrains.kotlin.psi.KtTypeParameter;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtUserType;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// What a variable is for `method.noav` of the Kotlin rows, the twin of `NumAccessedVariablesCalculator`: the
/// distinct variables that the code of a method row ([KotlinCode]) names, lambdas, local functions and object
/// expressions included. The walk that finds them is that of [KotlinMethodUses].
///
/// - A local variable: a parameter (of a function, a lambda, a `catch`, a `for` loop, or a primary constructor
///   without `val` or `var`), the implicit `it` of a lambda (which resolves to the lambda), a local `val` or `var`, or
///   an entry of a destructuring declaration. Those in scope are read from the tree and not resolved
///   (`KotlinExpressions.Constants#localDeclarationOf`): resolving inside an expression of thousands of operands makes
///   the compiler recurse as deep as the expression. The rest (`it`) is resolved ([#localOf]).
/// - The receiver of an extension, which is the parameter that Java sees for it (`static d(Customer c)`): named by
///   `this` (or `this@d`), or used without a qualifier through a member of its type, of one of its supertypes or of
///   `Any`, or through an extension of one of them (`fun String.shout() = uppercase()`) ([Receiver]). The tree and the
///   headers of the classes tell most of them. The compiler is asked for the rest ([KotlinTypes#takesTheReceiverOf]):
///   inside a lambda, a class or a local extension, where the name may take another implicit receiver
///   (`with(other) { name }`, `with(dog) { age }` inside an extension of `Animal`), and when the headers do not show
///   the member (a type alias, a type parameter, a function type, a class that Kotlin maps to one of Java).
/// - An attribute by the rules of `method.atfd` ([KotlinForeignData#addAttribute]), own or foreign: not one of the
///   standard library that is not own. A `const val`, a Java constant and a computed property are not variables. In
///   an `<init>` row, each attribute that the initialization gives a value (a property with an initializer or a
///   delegate, a `val` or `var` parameter of the primary constructor) is accessed, as a Java constructor assigns
///   its fields; a `val` parameter of the primary constructor is one variable, while Java names a parameter and a
///   field.
///
/// The name of a named argument and what is inside a type, an annotation or KDoc are never uses. Without the classes
/// that Java sees (a script, a file of another platform) no attribute is own, but the foreign ones and those of the
/// code measured count all the same, so the metric has a value for every row.
final class KotlinVariables {

    private KotlinVariables() {
    }

    /// What stands for the local variable that the target of the name is, if it is one (see the class comment), the
    /// receiver of an extension named by `this` included (its receiver type, which `this` resolves to); `null`
    /// otherwise.
    static @Nullable PsiElement localOf(@NotNull PsiElement target, @NotNull KtNameReferenceExpression name) {
        return switch (target) {
            case KtParameter parameter -> KotlinForeignData.isKotlinAttribute(parameter) ? null : parameter;
            case KtProperty property when property.isLocal() -> property;
            case KtDestructuringDeclarationEntry entry -> entry;
            case KtFunctionLiteral lambda -> "it".equals(name.getReferencedName()) ? lambda : null;
            case KtTypeReference type -> type.getParent() instanceof KtCallableDeclaration extension
                    && extension.getReceiverTypeReference() == type ? type : null;
            default -> null;
        };
    }

    /// The receiver of the extension whose row is the method (a function or an accessor of a property with a
    /// receiver type), and whether a name uses it without a qualifier. `key` is its receiver type, which `this`
    /// resolves to. What each target tells is kept for the walk of the row, so that a member named many times is
    /// looked up once.
    static final class Receiver {

        private final KtTypeReference key;
        // the declaration of the class of the receiver type (Kotlin or Java), a type parameter, or null for another
        private final @Nullable PsiElement type;
        private final Map<PsiElement, Boolean> uses = new HashMap<>();

        private Receiver(KtTypeReference key, @Nullable PsiElement type) {
            this.key = key;
            this.type = type;
        }

        /// The receiver of the row of the method; `null` for a row that is not that of an extension.
        static @Nullable Receiver of(@NotNull KtDeclaration method) {
            final KtTypeReference receiver = switch (method) {
                case KtNamedFunction function -> function.getReceiverTypeReference();
                case KtPropertyAccessor accessor -> accessor.getProperty().getReceiverTypeReference();
                default -> null;
            };
            return receiver == null ? null : new Receiver(receiver, declarationOf(receiver));
        }

        /// What stands for the receiver among the variables: its receiver type.
        @NotNull KtTypeReference key() {
            return key;
        }

        /// Whether the name, resolving to the targets, uses the receiver without a qualifier: it is not the selector
        /// of a qualified expression nor a callable reference, it names a member of the type of the receiver, of one
        /// of its supertypes (`Any` included), or an extension of one of them, and no other implicit receiver around
        /// the name is the one it takes. A name without targets may be a member that is not declared anywhere: the
        /// `invoke` of a function type.
        boolean isUsedBy(@NotNull KtNameReferenceExpression name, @NotNull List<PsiElement> targets) {
            if (name.getParent() instanceof KtCallableReferenceExpression) {
                return false;
            }
            final PsiElement expression = name.getParent() instanceof KtCallExpression call
                    && call.getCalleeExpression() == name ? call : name;
            if (expression.getParent() instanceof KtQualifiedExpression qualified
                    && qualified.getSelectorExpression() == expression) {
                return false;
            }
            boolean takesOne = targets.isEmpty();
            boolean ofTheType = false;
            for (final PsiElement target : targets) {
                if (isExtension(target) || ownerOf(target) != null) {
                    takesOne = true;
                    ofTheType |= uses.computeIfAbsent(target, this::isOfTheType);
                }
            }
            if (!takesOne || ofTheType && !mayTakeAnother(name)) {
                return ofTheType;
            }
            final Boolean takesThis = KotlinTypes.takesTheReceiverOf(name, key);
            return takesThis == null ? ofTheType : takesThis;
        }

        // Whether something between the name and the extension may give it another implicit receiver: a lambda (the
        // tree does not tell whether it has one), a class, or a local or anonymous function with a receiver
        private boolean mayTakeAnother(KtNameReferenceExpression name) {
            for (PsiElement element = name.getParent(); element != null && element != key.getParent();
                    element = element.getParent()) {
                if (element instanceof KtFunctionLiteral || element instanceof KtClassOrObject
                        || element instanceof KtNamedFunction function && function.getReceiverTypeReference() != null) {
                    return true;
                }
            }
            return false;
        }

        // Whether the headers of the classes show that the target is a member of the type of the receiver or of a
        // supertype, or an extension of one
        private boolean isOfTheType(PsiElement target) {
            if (type == null || type instanceof KtTypeParameter) {
                return false;
            }
            if (isExtension(target)) {
                final PsiElement extended = declarationOf(((KtCallableDeclaration) target).getReceiverTypeReference());
                return extended instanceof KtTypeParameter || extended != null && isSubtype(type, extended);
            }
            final PsiElement owner = ownerOf(target);
            return owner != null && isSubtype(type, owner);
        }
    }

    private static boolean isExtension(PsiElement target) {
        return target instanceof KtCallableDeclaration callable && callable.getReceiverTypeReference() != null;
    }

    // The class that declares the member, its declaration of Kotlin or its class of Java; `null` for anything else and
    // for a member that takes no instance of it: a static one, an enum entry, or a nested class that is not inner
    private static @Nullable PsiElement ownerOf(PsiElement target) {
        final PsiElement named = switch (target) {
            case KtConstructor<?> constructor -> constructor.getContainingClassOrObject();
            case PsiMethod method when method.isConstructor() -> method.getContainingClass();
            default -> target;
        };
        if (named instanceof PsiMember member && !(named instanceof KtDeclaration)) {
            return member.hasModifierProperty(PsiModifier.STATIC) ? null : member.getContainingClass();
        }
        final boolean member = named instanceof KtDeclaration declaration
                && (declaration.getParent() instanceof KtClassBody
                && (!(declaration instanceof KtClassOrObject) || declaration.hasModifier(KtTokens.INNER_KEYWORD))
                || declaration instanceof KtParameter parameter && KotlinForeignData.isKotlinAttribute(parameter));
        return member ? PsiTreeUtil.getParentOfType(named, KtClassOrObject.class) : null;
    }

    // The declaration that a type names, through a `?`: a class of Kotlin or of Java, or a type parameter
    private static @Nullable PsiElement declarationOf(@NotNull KtTypeReference type) {
        KtTypeElement element = type.getTypeElement();
        if (element instanceof KtNullableType nullable) {
            element = nullable.getInnerType();
        }
        if (!(element instanceof KtUserType user) || user.getReferenceExpression() == null) {
            return null;
        }
        for (final PsiElement target : KotlinTargets.of(user.getReferenceExpression())) {
            // the type of a supertype call (`Animal(1)`) resolves to the constructor
            final PsiElement declaration = switch (target) {
                case KtConstructor<?> constructor -> constructor.getContainingClassOrObject();
                case PsiMethod method when method.isConstructor() -> method.getContainingClass();
                default -> target;
            };
            if (declaration instanceof KtClassOrObject || declaration instanceof PsiClass
                    || declaration instanceof KtTypeParameter) {
                return declaration;
            }
        }
        return null;
    }

    // Whether the class `sub` is `sup` or a subtype of it, both a class of Kotlin or of Java. Classes are compared by
    // qualified name, so that a class of the Kotlin built-ins (`kotlin.String`), which Java sees under another name or
    // not at all, is found; `Any` is a supertype of every class. The supertypes of a Kotlin class are those written
    // in its header; for a class of Java, those that Java knows
    private static boolean isSubtype(PsiElement sub, PsiElement sup) {
        final String name = qualifiedName(sup);
        if (name == null) {
            return false;
        }
        if ("kotlin.Any".equals(name) || "java.lang.Object".equals(name)) {
            return true;
        }
        final Deque<PsiElement> pending = new ArrayDeque<>(List.of(sub));
        final Set<PsiElement> seen = new HashSet<>();
        final PsiClass javaSup = sup instanceof PsiClass aClass ? aClass : null;
        while (!pending.isEmpty()) {
            final PsiElement current = pending.pop();
            if (!seen.add(current)) {
                continue;
            }
            if (name.equals(qualifiedName(current))) {
                return true;
            }
            if (current instanceof KtClassOrObject aClass) {
                for (final KtSuperTypeListEntry entry : aClass.getSuperTypeListEntries()) {
                    final PsiElement supertype = entry.getTypeReference() == null ? null
                            : declarationOf(entry.getTypeReference());
                    if (supertype != null && !(supertype instanceof KtTypeParameter)) {
                        pending.push(supertype);
                    }
                }
            } else if (current instanceof PsiClass aClass && javaSup != null
                    && InheritanceUtil.isInheritorOrSelf(aClass, javaSup, true)) {
                return true;
            } else if (current instanceof PsiClass aClass) {
                pending.addAll(List.of(aClass.getSupers()));
            }
        }
        return false;
    }

    private static @Nullable String qualifiedName(PsiElement aClass) {
        return switch (aClass) {
            case KtClassOrObject kotlin -> kotlin.getFqName() == null ? null : kotlin.getFqName().asString();
            case PsiClass java -> java.getQualifiedName();
            default -> null;
        };
    }
}
