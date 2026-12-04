package stau.metro.metrics.psi;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.*;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.BitSet;
import java.util.function.Predicate;

/// Counts lines of PSI elements: the non-blank ones, those with only comments, and the lines of the comments, plus
/// the class-own helpers `countLinesWithoutInnerClasses`, `countOwnCommentLines` and `countOwnJavadocLines`.
public final class LineCounts {

    private LineCounts() {
    }

    /// The non-blank lines of the element (the lines of code, comments included): a line with only whitespace is not
    /// counted. A compiled element has none.
    public static int countLines(@Nullable PsiElement element) {
        if (element == null || element instanceof PsiCompiledElement) {
            return 0;
        }
        return countLines(textOf(element));
    }

    /**
     * The text of an element without copying it: a file gives its committed contents and any other element the slice
     * of them at its text range. An element without a containing file or a text range (a light element) gives its own
     * text.
     */
    static CharSequence textOf(@NotNull PsiElement element) {
        if (element instanceof PsiFile file) {
            return file.getViewProvider().getContents();
        }
        final PsiFile file = element.getContainingFile();
        final TextRange range = element.getTextRange();
        if (file != null && range != null) {
            return range.subSequence(file.getViewProvider().getContents());
        }
        final ASTNode node = element.getNode();
        return node != null ? node.getChars() : element.getText();
    }

    static int countLines(@Nullable CharSequence text) {
        if (text == null) {
            return 0;
        }
        int lines = 0;
        boolean onEmptyLine = true;
        for (int i = 0; i < text.length(); i++) {
            final char aChar = text.charAt(i);
            if (aChar == '\n' || aChar == '\r') {
                if (!onEmptyLine) {
                    lines++;
                    onEmptyLine = true;
                }
            } else if (aChar != ' ' && aChar != '\t') {
                onEmptyLine = false;
            }
        }
        if (!onEmptyLine) {
            lines++;
        }
        return lines;
    }

    /**
     * Physical lines of the element that hold comment text and nothing else but whitespace; a line with several
     * comments counts once. Unlike {@link #countCommentLines}, a line that also holds code is not counted.
     */
    public static int countCommentOnlyLines(@Nullable PsiElement element) {
        return countCommentOnlyLines(element, null);
    }

    /**
     * Like {@link #countCommentOnlyLines(PsiElement)}, but the subtrees for which {@code skipSubtree} holds are not
     * inspected. Their non-blank lines count as code lines, so that a comment outside the subtree that sits on its
     * first or last line (after the closing brace of a nested class, say) is not a comment-only line.
     */
    public static int countCommentOnlyLines(@Nullable PsiElement element, @Nullable Predicate<PsiElement> skipSubtree) {
        if (element == null || element instanceof PsiCompiledElement) {
            return 0;
        }
        final BitSet commentLines = new BitSet();
        final BitSet codeLines = new BitSet();
        element.accept(new PsiRecursiveElementWalkingVisitor() {
            private int line = 0;

            @Override
            public void visitElement(@NotNull PsiElement e) {
                if (e != element && skipSubtree != null && skipSubtree.test(e)) {
                    line = mark(textOf(e), line, codeLines);
                } else if (e instanceof PsiComment) {
                    // A whole comment, including the children of a doc comment
                    line = mark(textOf(e), line, commentLines);
                } else if (e.getFirstChild() == null) {
                    line = mark(textOf(e), line, e instanceof PsiWhiteSpace ? null : codeLines);
                } else {
                    super.visitElement(e);
                }
            }
        });
        commentLines.andNot(codeLines);
        return commentLines.cardinality();
    }

    // Marks each line from `line` on that has a non-whitespace char; returns the line the text ends on (PSI text uses '\n')
    private static int mark(CharSequence text, int line, @Nullable BitSet lines) {
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (c == '\n') {
                line++;
            } else if (lines != null && c != ' ' && c != '\t' && c != '\r') {
                lines.set(line);
            }
        }
        return line;
    }

    /// The lines of the text of the comments of the element, including those that also hold code: each comment adds
    /// its own non-blank lines, so two comments on one line count twice. Unlike [#countCommentOnlyLines(PsiElement)],
    /// which counts the lines that hold nothing but comments.
    public static int countCommentLines(PsiElement element) {
        int count = 0;
        for (PsiComment comment : PsiTreeUtil.findChildrenOfType(element, PsiComment.class)) {
            count += countLines(comment);
        }
        return count;
    }

    /// The lines of a class that are its own: those of [#countLines(PsiElement)] minus those of its inner classes.
    public static int countLinesWithoutInnerClasses(PsiClass aClass) {
        int lines = countLines(aClass);
        for (PsiClass innerClass : aClass.getInnerClasses()) {
            lines -= countLines(innerClass);
        }
        return lines;
    }

    /// The lines of the comments of the code that belongs to the row of a class (see [OwnCodeVisitor]), doc comments
    /// included.
    public static int countOwnCommentLines(PsiClass aClass) {
        final int[] lines = {0};
        aClass.accept(new OwnCodeVisitor() {
            @Override
            public void visitComment(@NotNull PsiComment comment) {
                super.visitComment(comment);
                lines[0] += countLines(comment);
            }
        });
        return lines[0];
    }

    /// Like [#countOwnCommentLines], but only the doc comments.
    public static int countOwnJavadocLines(PsiClass aClass) {
        final int[] lines = {0};
        aClass.accept(new OwnCodeVisitor() {
            @Override
            public void visitDocComment(@NotNull PsiDocComment comment) {
                super.visitDocComment(comment);
                lines[0] += countLines(comment);
            }
        });
        return lines[0];
    }
}
