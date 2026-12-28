package stau.metro.metrics.kotlin;

import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.kdoc.psi.api.KDoc;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtPrimaryConstructor;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtValueArgumentName;
import stau.metro.metrics.psi.ForeignData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/// `method.atfd` and `class.atfd` of the Kotlin rows, the twins of `AccessToForeignDataMethodCalculator` and
/// `AccessToForeignDataClassCalculator`, by the rules of `ForeignData`: the distinct attributes of foreign classes
/// that the code refers to. Resolves with [KotlinTargets]; the walks use no recursion.
///
/// - An **attribute** of Kotlin is a property with state ([KotlinMembers#isStored]: not a computed, abstract or
///   extension property), a member or a top-level one, or a `val` or `var` parameter of a primary constructor; a
///   `const val` is a constant and is not one. Reading or writing it is accessing it, as is a reference `Point::x` or
///   an entry of a destructuring declaration that reads it ([#readsAComponent]).
///   An attribute of Java is a field or an accessor of one, as for Java; through its synthetic property too
///   (`person.name` for `getName()`).
/// - The class of a member is that of the node it belongs to ([KotlinGraph#nodeOf]): an object expression, a local
///   class or an enum entry is part of the class that contains it, and a companion object stands for the class that
///   contains it, whose statics it holds. A top-level property is of the file class. A declaration of a compiled file
///   is of its class, or of its package if it is top-level.
///
/// What is never an access: a parameter or a local variable (read from the tree, not resolved, as `KotlinCohesion`
/// does), the name of a named argument (`Point(x = 1)`), and what is inside a type, an annotation or KDoc.
///
/// The walk of a method row is that of [KotlinMethodUses], which sorts its attributes with [#addAttribute] for
/// `method.atfd`, `method.fdp`, `method.laa` and `method.noav`; the same classes decide whether an operation is
/// foreign for `method.cint` and `method.cdisp` ([#placeOf]).
final class KotlinForeignData {

    /// Where a declaration belongs for the code measured: `FOREIGN` with the key of its class
    /// (`ForeignData.classKey`, or the declaration of a compiled class or file), `OWN`, or `NEITHER` for the
    /// standard library.
    record Place(@NotNull Kind kind, @Nullable PsiElement classKey) {

        enum Kind { FOREIGN, OWN, NEITHER }

        private static final Place OWN = new Place(Kind.OWN, null);
        private static final Place NEITHER = new Place(Kind.NEITHER, null);

        boolean isForeign() {
            return kind == Kind.FOREIGN;
        }
    }

    private KotlinForeignData() {
    }

    /// `class.atfd`: the code of the class, with its object expressions, local classes and enum entries, without its
    /// nested classes with a row (as `class.mpc`).
    static int ofClass(@NotNull KtClassOrObject aClass) {
        final Set<KtClassOrObject> nested = Set.copyOf(KotlinRows.innerClassesWithRow(aClass));
        return foreignOf(List.of(aClass), element -> element instanceof KtClassOrObject inner && nested.contains(inner),
                designClass(KotlinGraph.nodeOf(aClass))).size();
    }

    /// The class that the code of the method row is measured against: the node of its class, a companion object
    /// standing for the class that contains it, or the file class for a top-level function; `null` without a node.
    static @Nullable PsiClass measuredClassOf(@NotNull KtDeclaration method) {
        return designClass(KotlinGraph.nodeOf(method));
    }

    /// Whether the target of a reference is an attribute of Kotlin: a property with state that is not local nor a
    /// `const val`, or a `val` or `var` parameter of a primary constructor.
    static boolean isKotlinAttribute(@NotNull PsiElement target) {
        return switch (target) {
            case KtParameter parameter -> parameter.hasValOrVar() && parameter.getParent() != null
                    && parameter.getParent().getParent() instanceof KtPrimaryConstructor;
            case KtProperty property -> !property.isLocal() && !property.hasModifier(KtTokens.CONST_KEYWORD)
                    && KotlinMembers.isStored(property);
            default -> false;
        };
    }

    // The distinct foreign attributes that the roots refer to, without entering what `skipped` accepts
    private static Map<PsiElement, PsiElement> foreignOf(List<PsiElement> roots, Predicate<PsiElement> skipped,
                                                         @Nullable PsiClass measured) {
        final Map<PsiElement, PsiElement> foreign = new HashMap<>();
        final Set<PsiElement> own = new HashSet<>();
        final PsiRecursiveElementWalkingVisitor visitor = new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (skipped.test(element) || isNeverAUse(element)) {
                    return;
                }
                if (element instanceof KtNameReferenceExpression name && !KotlinCohesion.isLocal(name)
                        || readsAComponent(element)) {
                    for (final PsiElement target : KotlinTargets.of(element)) {
                        addAttribute(target, measured, foreign, own);
                    }
                }
                super.visitElement(element);
            }
        };
        for (final PsiElement root : roots) {
            root.accept(visitor);
        }
        return foreign;
    }

    /// Whether a walk of code leaves the element and what is inside it out, as nothing in it is a use: a type, an
    /// annotation, KDoc, or the name of a named argument.
    static boolean isNeverAUse(@NotNull PsiElement element) {
        return element instanceof KtTypeReference || element instanceof KtAnnotationEntry || element instanceof KDoc
                || element instanceof KtValueArgumentName;
    }

    /// Whether the element is an entry of a destructuring declaration (`val (x, y) = point`, in a loop or a lambda
    /// too), which reads a component of the value: the property of a data class, which is what the entry resolves to,
    /// or what a `componentN` that somebody wrote returns. Not `_`, which reads nothing.
    static boolean readsAComponent(@NotNull PsiElement element) {
        return element instanceof KtDestructuringDeclarationEntry entry && !"_".equals(entry.getName());
    }

    /// Adds the target to the foreign or the own attributes, if it is an attribute of a class foreign or own to
    /// `measured`; one of the standard library that is not own goes to neither.
    static void addAttribute(@NotNull PsiElement target, @Nullable PsiClass measured,
                             @NotNull Map<PsiElement, PsiElement> foreign, @NotNull Set<PsiElement> own) {
        final PsiElement key;
        final Place place;
        if (target instanceof PsiField || target instanceof PsiMethod) {
            final ForeignData.Attribute attribute = ForeignData.attributeOf(target);
            if (attribute == null) {
                return;
            }
            key = attribute.key();
            place = placeOf(attribute.owner(), measured);
        } else if (isKotlinAttribute(target)) {
            key = target;
            place = placeOf((KtDeclaration) target, measured);
        } else {
            return;
        }
        switch (place.kind()) {
            case FOREIGN -> foreign.put(key, place.classKey());
            case OWN -> own.add(key);
            case NEITHER -> {
            }
        }
    }

    /// Where a class of Java, or one that Java sees, belongs for code of `measured` (`ForeignData`), a companion object
    /// standing for the class that contains it.
    static @NotNull Place placeOf(@NotNull PsiClass aClass, @Nullable PsiClass measured) {
        final PsiClass owner = ForeignData.designClassOf(aClass);
        if (ForeignData.isOwn(owner, measured)) {
            return Place.OWN;
        }
        return ForeignData.isStandardLibrary(owner) ? Place.NEITHER
                : new Place(Place.Kind.FOREIGN, ForeignData.classKey(owner));
    }

    /// Where a Kotlin declaration belongs for code of `measured`, by the class of its node ([#designClass]); for one
    /// of a compiled file, by its class, or as foreign, with its file as its class, if it is top-level or its class
    /// is not found; never foreign if it is of the standard library.
    static @NotNull Place placeOf(@NotNull KtDeclaration declaration, @Nullable PsiClass measured) {
        final PsiClass node = designClass(KotlinGraph.nodeOf(declaration));
        if (node != null) {
            return placeOf(node, measured);
        }
        // of a compiled file: its class, or its package for a top-level declaration
        final KtClassOrObject owner = PsiTreeUtil.getParentOfType(declaration, KtClassOrObject.class);
        final FqName name = owner != null ? owner.getFqName() : declaration.getContainingKtFile().getPackageFqName();
        if (name == null || ForeignData.isStandardLibrary(name.asString() + ".")) {
            return Place.NEITHER;
        }
        final PsiClass compiled = owner == null ? null
                : JavaPsiFacade.getInstance(declaration.getProject()).findClass(name.asString(),
                        declaration.getResolveScope());
        if (compiled != null) {
            return placeOf(compiled, measured);
        }
        return new Place(Place.Kind.FOREIGN, owner != null ? owner : declaration.getContainingKtFile());
    }

    // The node that stands for the class in the design: a companion object stands for the class that contains it
    private static @Nullable PsiClass designClass(@Nullable PsiClass node) {
        if (node != null && node.getNavigationElement() instanceof KtObjectDeclaration object && object.isCompanion()) {
            final KtClassOrObject outer = PsiTreeUtil.getParentOfType(object, KtClassOrObject.class);
            final PsiClass outerNode = outer == null ? null : KotlinGraph.nodeOf(outer);
            if (outerNode != null) {
                return outerNode;
            }
        }
        return node;
    }
}
