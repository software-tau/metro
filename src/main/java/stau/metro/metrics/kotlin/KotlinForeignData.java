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
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtPrimaryConstructor;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtValueArgumentName;
import stau.metro.metrics.psi.ForeignData;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/// `method.atfd` and `class.atfd` of the Kotlin rows, the twins of `AccessToForeignDataMethodCalculator` and
/// `AccessToForeignDataClassCalculator`, by the rules of `ForeignData`: the distinct attributes of foreign classes
/// that the code refers to. Resolves with [KotlinTargets]; the walks use no recursion.
///
/// - An **attribute** of Kotlin is a property with state ([KotlinMembers#isStored]: not a computed, abstract or
///   extension property), a member or a top-level one, or a `val` or `var` parameter of a primary constructor; a
///   `const val` is a constant and is not one. Reading or writing it is accessing it, as is a reference `Point::x`.
///   An attribute of Java is a field or an accessor of one, as for Java; through its synthetic property too
///   (`person.name` for `getName()`).
/// - The class of a member is that of the node it belongs to ([KotlinGraph#nodeOf]): an object expression, a local
///   class or an enum entry is part of the class that contains it, and a companion object stands for the class that
///   contains it, whose statics it holds. A top-level property is of the file class. A declaration of a compiled file
///   is of its class, or of its package if it is top-level.
///
/// What is never an access: a parameter or a local variable (read from the tree, not resolved, as `KotlinCohesion`
/// does), the name of a named argument (`Point(x = 1)`), and what is inside a type, an annotation or KDoc.
final class KotlinForeignData {

    private KotlinForeignData() {
    }

    /// `method.atfd`: the code of the method row ([KotlinCode]), lambdas, local functions and object expressions
    /// included; for an `<init>` row, the initialization of its class, without the members that have rows of their own.
    static int ofMethod(@NotNull KtDeclaration method) {
        final KotlinCode code = KotlinCode.of(method);
        return count(code.roots(), code::skips, designClass(KotlinGraph.nodeOf(method)));
    }

    /// `class.atfd`: the code of the class, with its object expressions, local classes and enum entries, without its
    /// nested classes with a row (as `class.mpc`).
    static int ofClass(@NotNull KtClassOrObject aClass) {
        final Set<KtClassOrObject> nested = Set.copyOf(KotlinRows.innerClassesWithRow(aClass));
        return count(List.of(aClass), element -> element instanceof KtClassOrObject inner && nested.contains(inner),
                designClass(KotlinGraph.nodeOf(aClass)));
    }

    // The distinct foreign attributes that the roots refer to, without entering what `skipped` accepts
    private static int count(List<PsiElement> roots, Predicate<PsiElement> skipped, @Nullable PsiClass measured) {
        final Set<PsiElement> keys = new HashSet<>();
        final PsiRecursiveElementWalkingVisitor visitor = new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (skipped.test(element) || element instanceof KtTypeReference || element instanceof KtAnnotationEntry
                        || element instanceof KDoc || element instanceof KtValueArgumentName) {
                    return;
                }
                if (element instanceof KtNameReferenceExpression name && !KotlinCohesion.isLocal(name)) {
                    for (final PsiElement target : KotlinTargets.of(name)) {
                        final PsiElement key = foreignAttribute(target, measured);
                        if (key != null) {
                            keys.add(key);
                        }
                    }
                }
                super.visitElement(element);
            }
        };
        for (final PsiElement root : roots) {
            root.accept(visitor);
        }
        return keys.size();
    }

    // The attribute that the target is, if it is one and its class is foreign to `measured`; `null` otherwise
    private static @Nullable PsiElement foreignAttribute(PsiElement target, @Nullable PsiClass measured) {
        if (target instanceof PsiField || target instanceof PsiMethod) {
            final ForeignData.Attribute attribute = ForeignData.attributeOf(target);
            return attribute != null && ForeignData.isForeign(attribute.owner(), measured) ? attribute.key() : null;
        }
        final boolean attribute = switch (target) {
            case KtParameter parameter -> parameter.hasValOrVar() && parameter.getParent() != null
                    && parameter.getParent().getParent() instanceof KtPrimaryConstructor;
            case KtProperty property -> !property.isLocal() && !property.hasModifier(KtTokens.CONST_KEYWORD)
                    && KotlinMembers.isStored(property);
            default -> false;
        };
        return attribute && isForeign((KtDeclaration) target, measured) ? target : null;
    }

    // Whether the class of the Kotlin attribute is foreign to `measured`
    private static boolean isForeign(KtDeclaration attribute, @Nullable PsiClass measured) {
        final PsiClass node = designClass(KotlinGraph.nodeOf(attribute));
        if (node != null) {
            return ForeignData.isForeign(node, measured);
        }
        // of a compiled file: its class, or its package for a top-level declaration
        final KtClassOrObject owner = PsiTreeUtil.getParentOfType(attribute, KtClassOrObject.class);
        final FqName name = owner != null ? owner.getFqName() : attribute.getContainingKtFile().getPackageFqName();
        if (name == null || ForeignData.isStandardLibrary(name.asString() + ".")) {
            return false;
        }
        final PsiClass compiled = owner == null ? null
                : JavaPsiFacade.getInstance(attribute.getProject()).findClass(name.asString(),
                        attribute.getResolveScope());
        return compiled == null || ForeignData.isForeign(compiled, measured);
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
