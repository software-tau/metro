package stau.metro.export;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsRun;

/// Finds where the methods, classes and interfaces of a run are declared, from the elements the run keeps for
/// navigation: the file of the element relative to a root directory, and the lines from the start of the declaration
/// (its annotations and modifiers, not the comment that documents it) to its end. A light element (a Kotlin light
/// class or method) is located at its navigation element, the Kotlin declaration.
///
/// Packages, modules, file types and the project have no file of their own and are never located. Neither is an element
/// whose file is outside the root, nor one the pointer of the run no longer finds (its file was deleted, say), nor any
/// element of a run read from a snapshot, which keeps no elements.
///
/// Each call reads the PSI in a read action of its own; it may be called from any thread but not from inside a write
/// action.
public final class PsiSourceLocator implements SourceLocator {

    private final MetricsRun run;
    private final @Nullable VirtualFile root;

    /// @param root the directory the paths are relative to; `null` locates nothing
    public PsiSourceLocator(@NotNull MetricsRun run, @Nullable VirtualFile root) {
        this.run = run;
        this.root = root;
    }

    /// The locator of a run of the project, with the paths relative to the directory of the project.
    public static @NotNull SourceLocator of(@NotNull Project project, @NotNull MetricsRun run) {
        return new PsiSourceLocator(run, ProjectUtil.guessProjectDir(project));
    }

    @Override
    public @Nullable SourceLocation locate(@NotNull MetricLevel level, @NotNull String element) {
        if (root == null
                || level != MetricLevel.METHOD && level != MetricLevel.CLASS && level != MetricLevel.INTERFACE) {
            return null;
        }
        final SmartPsiElementPointer<?> pointer = run.getResults(level).getElementPointerForMeasuredObject(element);
        return pointer == null ? null : ReadAction.computeBlocking(() -> locate(pointer, root));
    }

    // In a read action
    private static @Nullable SourceLocation locate(@NotNull SmartPsiElementPointer<?> pointer,
                                                   @NotNull VirtualFile root) {
        final PsiElement element = pointer.getElement();
        if (element == null || !element.isValid()) {
            return null;
        }
        final PsiElement source = element.getNavigationElement();
        final PsiFile file = source == null ? null : source.getContainingFile();
        final TextRange range = source == null ? null : source.getTextRange();
        if (file == null || range == null) {
            return null;
        }
        final VirtualFile virtualFile = file.getOriginalFile().getVirtualFile();
        final String path = virtualFile == null ? null : VfsUtilCore.getRelativePath(virtualFile, root, '/');
        if (path == null || path.isEmpty()) {
            return null;
        }
        final int start = declarationStart(source, range);
        final int end = Math.max(start, range.getEndOffset() - 1);
        final CharSequence text = textOf(file);
        return new SourceLocation(path, lineOf(text, start), lineOf(text, end));
    }

    // The start of the first child that is not a comment or blank: the declaration without its documentation comment
    static int declarationStart(@NotNull PsiElement element, @NotNull TextRange range) {
        for (PsiElement child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof PsiComment) && !(child instanceof PsiWhiteSpace) && child.getTextLength() > 0) {
                return child.getTextRange().getStartOffset();
            }
        }
        return range.getStartOffset();
    }

    // The text the offsets of the PSI are in: the document while it is committed, else the text of the PSI itself
    private static @NotNull CharSequence textOf(@NotNull PsiFile file) {
        final PsiDocumentManager documents = PsiDocumentManager.getInstance(file.getProject());
        final Document document = documents.getCachedDocument(file);
        return document != null && documents.isCommitted(document)
                ? document.getImmutableCharSequence() : file.getText();
    }

    // The line of the offset, from 1
    private static int lineOf(@NotNull CharSequence text, int offset) {
        return StringUtil.offsetToLineNumber(text, Math.min(offset, text.length())) + 1;
    }
}
