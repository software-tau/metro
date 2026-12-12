package stau.metro.editor;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiNameIdentifierOwner;
import com.intellij.psi.PsiWhiteSpace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;

/// Where the editor shows what it measures: which files it measures, where the hint of an element goes and which part
/// of an element a problem marks. Language-neutral: a Kotlin declaration is read through the PSI interfaces only, so
/// that nothing here needs the Kotlin plugin. Reads PSI, so it runs inside a read action.
final class EditorElements {

    private EditorElements() {
    }

    /// Whether the editor measures the file: a Java source file, or a file that a [LanguageSupport] handles (a Kotlin
    /// file of the JVM that is not a script), as a run measures them. A compiled file is never measured.
    static boolean measures(@NotNull PsiFile file) {
        if (file instanceof PsiCompiledElement) {
            return false;
        }
        return file instanceof PsiJavaFile || LanguageSupport.forFile(file) != null;
    }

    /// Whether the element is the declaration of a class, judged by what it is and not by the values it has: a Java
    /// `PsiClass`, or what the [LanguageSupport] of the file takes as one. The `<init>` row of a Kotlin class is the
    /// class itself, so a method value on such an element is the initialization of the class.
    ///
    /// @param support the support of the file of the element ([LanguageSupport#forFile]), `null` for a Java file
    static boolean isClass(@NotNull PsiElement element, @Nullable LanguageSupport support) {
        return element instanceof PsiClass || support != null && support.isClassDeclaration(element);
    }

    /// The offset the hint of the element hangs from: the start of its first child that is not a comment or
    /// whitespace and has some text, so that the hint goes above the annotations or the first keyword of the
    /// declaration and below its doc comment. The start of the element if it has no such child.
    static int hintOffset(@NotNull PsiElement element) {
        for (PsiElement child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof PsiComment) && !(child instanceof PsiWhiteSpace) && child.getTextLength() > 0) {
                return child.getTextRange().getStartOffset();
            }
        }
        return element.getTextRange().getStartOffset();
    }

    /// The part of the element that a problem marks: its name, or else the first token among its children that is
    /// not a comment or whitespace (the `constructor` of a Kotlin secondary constructor, the `get` or `set` of an
    /// accessor, the `object` of a companion object without a name); the element itself if it has neither.
    static @NotNull PsiElement anchor(@NotNull PsiElement element) {
        if (element instanceof PsiNameIdentifierOwner owner) {
            final PsiElement name = owner.getNameIdentifier();
            if (name != null && name.getTextLength() > 0) {
                return name;
            }
        }
        for (PsiElement child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getFirstChild() == null && !(child instanceof PsiComment) && !(child instanceof PsiWhiteSpace)
                    && child.getTextLength() > 0) {
                return child;
            }
        }
        return element;
    }
}
