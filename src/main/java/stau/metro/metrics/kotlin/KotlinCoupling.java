package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtProperty;
import stau.metro.metrics.psi.ForeignData;

import java.util.Map;

/// What a foreign operation is for `method.cint` and `method.cdisp` of the Kotlin rows, the twins of
/// `CouplingIntensityCalculator` and `CouplingDispersionCalculator` (by the rules of `ForeignOperations`). The walk
/// that finds them is that of [KotlinMethodUses].
///
/// - The code is that of the row ([KotlinCode]), measured against the class of `method.atfd`
///   ([KotlinForeignData#measuredClassOf]).
/// - A call is what [KotlinCalls#isCall] takes (as for `class.rfc`); the supertype call of an object expression is
///   not one, and a callable reference (`Foo::bar`) is not one either. What it calls is [KotlinTargets#called]. An
///   operation is a function that a call calls, of Kotlin or of Java; not a constructor nor a class (a call that
///   creates an object), and not a getter or setter of Java ([ForeignData#attributeOf]), which is an access to data.
/// - The name of a property is an operation too when what it resolves to runs code instead of holding data, as
///   `getFullName()` written in Java is: a property of Kotlin without state ([KotlinMembers#isStored]: a computed,
///   abstract or extension property), or a method of Java that is not an accessor of a field, read with the syntax of
///   a property (`person.fullName` for a computing `getFullName()`). Reading such a property of Kotlin and writing
///   it are two operations, as its getter and its setter are for Java ([PropertyAccessor]).
/// - An operator (`a + b`, `list[i]`, a `for` loop over an iterator, `a in b`) is not a call, as for `class.rfc`,
///   even if a function that somebody wrote runs underneath (`operator fun plus`): the operations are what is
///   written as a call or read as a property.
/// - It is foreign by the class it belongs to ([KotlinForeignData#placeOf]): a member is of its class (a companion
///   object stands for the class that contains it), a top-level function or property of the class of its file, an
///   extension included; a local function is of the class whose code it is part of, so never foreign.
final class KotlinCoupling {

    private KotlinCoupling() {
    }

    /// Adds what a call calls, if it is an operation foreign to `measured`, with the key of its class. A function that
    /// the compiler generates (`copy`, `values`) is one of its class, but for a `componentN`, which reads a property.
    static void addCalled(@NotNull KotlinTargets.Called called, @Nullable PsiClass measured,
                          @NotNull Map<Object, PsiElement> operations) {
        final PsiElement target = called.declaration();
        if (called.generated() != null) {
            if (!called.isComponent()) {
                add(called, target instanceof PsiClass aClass ? KotlinForeignData.placeOf(aClass, measured)
                        : KotlinForeignData.placeOf((KtDeclaration) target, measured), operations);
            }
        } else if (target instanceof KtNamedFunction function) {
            add(function, KotlinForeignData.placeOf(function, measured), operations);
        } else if (target instanceof PsiMethod method) {
            addJava(method, measured, operations);
        }
    }

    /// The getter or the setter of a property of Kotlin without state, as an operation: reading the property calls
    /// one, writing it the other.
    record PropertyAccessor(@NotNull KtProperty property, boolean setter) {
    }

    /// Adds a target of the name of a property (not a call, nor a callable reference), if it is an operation foreign
    /// to `measured`: a property without state, read, written or both (`reads` and `writes`), or a method of Java
    /// that is not an accessor.
    static void addProperty(@NotNull PsiElement target, @Nullable PsiClass measured, boolean reads, boolean writes,
                            @NotNull Map<Object, PsiElement> operations) {
        if (target instanceof KtProperty property && !property.isLocal()
                && !property.hasModifier(KtTokens.CONST_KEYWORD) && !KotlinMembers.isStored(property)) {
            final KotlinForeignData.Place place = KotlinForeignData.placeOf(property, measured);
            if (reads) {
                add(new PropertyAccessor(property, false), place, operations);
            }
            if (writes) {
                add(new PropertyAccessor(property, true), place, operations);
            }
        } else if (target instanceof PsiMethod method) {
            addJava(method, measured, operations);
        }
    }

    // A method of Java, or that Java sees, that is not a constructor nor an accessor
    private static void addJava(PsiMethod method, @Nullable PsiClass measured,
                                Map<Object, PsiElement> operations) {
        final PsiClass owner = method.getContainingClass();
        if (owner == null || method.isConstructor() || ForeignData.attributeOf(method) != null) {
            return;
        }
        add(ForeignData.operationKey(method), KotlinForeignData.placeOf(owner, measured), operations);
    }

    private static void add(Object key, KotlinForeignData.Place place, Map<Object, PsiElement> operations) {
        if (place.isForeign()) {
            operations.put(key, place.classKey());
        }
    }
}
