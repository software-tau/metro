package stau.metro.editor;

import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.vfs.VirtualFile;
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
import stau.metro.settings.ExcludedCode;

/// Where the editor shows what it measures: which files it measures, where the hint of an element goes and which part
/// of an element a problem marks. Language-neutral: a Kotlin declaration is read through the PSI interfaces only, so
/// that nothing here needs the Kotlin plugin. Reads PSI, so it runs inside a read action.
final class EditorElements {

    private EditorElements() {
    }

    /// Whether the editor measures the file: a Java source file, or a file that a [LanguageSupport] handles (a Kotlin
    /// file of the JVM, and a script or a file of another platform when the settings ask for them), as a run measures
    /// them. A compiled file is never measured: not a Java class file, nor the decompiled file of a Kotlin library
    /// class. The latter is a `KtFile` that is not a [PsiCompiledElement], so it is told by the type of the file it is
    /// read from, a binary one (a class file, a `.kotlin_builtins` file), as the library classes are told elsewhere
    /// ([stau.metro.metrics.psi.ClassTraits#isCompiled]); the editor package does not use Kotlin classes. Nor is a file
    /// of the code that the project does not measure ([ExcludedCode]), nor the code in a string of another file, which
    /// is a text there and no class of the project.
    static boolean measures(@NotNull PsiFile file) {
        if (file instanceof PsiCompiledElement
                || InjectedLanguageManager.getInstance(file.getProject()).isInjectedFragment(file)) {
            return false;
        }
        // the type of the virtual file: the file itself says Kotlin for the decompiled view of a class file
        final VirtualFile virtualFile = file.getVirtualFile();
        if (virtualFile != null && (virtualFile.getFileType().isBinary()
                || ExcludedCode.contains(file.getProject(), virtualFile))) {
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
