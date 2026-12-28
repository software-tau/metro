package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiNameIdentifierOwner;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.kdoc.parser.KDocKnownTag;
import org.jetbrains.kotlin.kdoc.psi.api.KDoc;
import org.jetbrains.kotlin.kdoc.psi.impl.KDocSection;
import org.jetbrains.kotlin.kdoc.psi.impl.KDocTag;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;
import stau.metro.metrics.psi.CommentLineCounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/// The comments and the documentation of Kotlin declarations: the twins of the helpers of `LineCounts` that are
/// Java only (`countOwnCommentLines`, `countOwnJavadocLines`). Only the tree is read.
final class KotlinComments {

    private KotlinComments() {
    }

    /// The lines with a comment of the code of the class itself, KDoc included, each line once: the comments inside its
    /// declaration that are not inside one of its nested classes with a row ([KotlinRows#innerClassesWithRow]). What
    /// is declared in its local classes, object expressions and enum entries is its own, as the code of an anonymous
    /// or a local class is for Java.
    static int ownCommentLines(@NotNull KtClassOrObject aClass) {
        return ownLines(aClass, comment -> true);
    }

    /// Like [#ownCommentLines], but only the KDoc comments.
    static int ownDocLines(@NotNull KtClassOrObject aClass) {
        return ownLines(aClass, KDoc.class::isInstance);
    }

    /// The lines with a KDoc comment inside the element, itself included if it is one, each line once, as those with
    /// Javadoc of a method.
    static int docLines(@NotNull PsiElement element) {
        final CommentLineCounter counter = new CommentLineCounter(element);
        element.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement visited) {
                if (visited instanceof KDoc doc) {
                    counter.add(doc);
                } else {
                    super.visitElement(visited);
                }
            }
        });
        return counter.lines();
    }

    /// What the method coverage of a class counts: the functions and secondary constructors declared in its body;
    /// not its accessors, nor the functions of the bodies of its enum entries.
    static @NotNull List<KtDeclaration> documentableMethods(@NotNull KtClassOrObject aClass) {
        final List<KtDeclaration> methods = new ArrayList<>();
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtNamedFunction function ? function.getName() != null
                    : declaration instanceof KtSecondaryConstructor) {
                methods.add(declaration);
            }
        }
        return methods;
    }

    /// What the field coverage of a class counts: the properties of its body, the `val` and `var` parameters of
    /// its primary constructor and its enum entries.
    static @NotNull List<KtDeclaration> documentableFields(@NotNull KtClassOrObject aClass) {
        final List<KtDeclaration> fields = new ArrayList<>();
        for (final KtParameter parameter : aClass.getPrimaryConstructorParameters()) {
            if (parameter.hasValOrVar()) {
                fields.add(parameter);
            }
        }
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtProperty || declaration instanceof KtEnumEntry) {
                fields.add(declaration);
            }
        }
        return fields;
    }

    /// Whether the declaration has a KDoc comment before its name, or is a property of a class (of its body or of its
    /// primary constructor) that the KDoc of the class names with `@property`
    /// (`KDoc.findSectionByTag(KDocKnownTag.PROPERTY, name)`), or a `val` or `var` parameter of its primary
    /// constructor that it names with `@param` too.
    static boolean isDocumented(@NotNull KtDeclaration declaration) {
        if (docOf(declaration) != null) {
            return true;
        }
        final String name = declaration.getName();
        final KtClassOrObject owner = declaration instanceof KtProperty || declaration instanceof KtParameter
                ? PsiTreeUtil.getParentOfType(declaration, KtClassOrObject.class) : null;
        if (name == null || owner == null) {
            return false;
        }
        final KDoc classDoc = docOf(owner);
        if (classDoc == null) {
            return false;
        }
        return classDoc.findSectionByTag(KDocKnownTag.PROPERTY, name) != null
                || declaration instanceof KtParameter && hasParamTag(classDoc, name);
    }

    // The KDoc before the name of the declaration: getDocComment also gives one that is further on, at the start of the
    // expression that is the body of a function or the initializer of a property, which documents nothing
    private static @Nullable KDoc docOf(KtDeclaration declaration) {
        final KDoc doc = declaration.getDocComment();
        final PsiElement name = declaration instanceof PsiNameIdentifierOwner owner ? owner.getNameIdentifier() : null;
        return doc == null || name == null || doc.getTextRange().getStartOffset() < name.getTextRange().getStartOffset()
                ? doc : null;
    }

    // `@param` is not a section of the KDoc but a tag of the one it is written in, so findSectionByTag does not see it:
    // the default section, or that of the `@property` or `@constructor` before it
    private static boolean hasParamTag(@NotNull KDoc classDoc, @NotNull String name) {
        for (final KDocSection section : classDoc.getAllSections()) {
            for (final KDocTag tag : section.findTagsByName("param")) {
                if (name.equals(tag.getSubjectName())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int ownLines(@NotNull KtClassOrObject aClass, @NotNull Predicate<PsiComment> counted) {
        final Set<KtClassOrObject> inner = Set.copyOf(KotlinRows.innerClassesWithRow(aClass));
        final CommentLineCounter counter = new CommentLineCounter(aClass);
        aClass.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof PsiComment comment) {
                    // a comment is counted whole, with what it holds (a KDoc has its sections and tags inside)
                    if (counted.test(comment)) {
                        counter.add(comment);
                    }
                } else if (!(element instanceof KtClassOrObject nested && inner.contains(nested))) {
                    super.visitElement(element);
                }
            }
        });
        return counter.lines();
    }
}
