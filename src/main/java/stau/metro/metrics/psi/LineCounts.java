package stau.metro.metrics.psi;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.*;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/// Counts lines of PSI elements: the non-blank ones, those with only comments, and the lines of the comments, plus
/// the class-own helpers `countLinesWithoutInnerClasses`, `countLinesOutside`, `countOwnCommentLines` and `countOwnJavadocLines`.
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
                    line = mark(e.getFirstChild() == null ? leafText(e) : textOf(e), line, commentLines);
                } else if (e.getFirstChild() == null) {
                    line = mark(leafText(e), line, e instanceof PsiWhiteSpace ? null : codeLines);
                } else {
                    super.visitElement(e);
                }
            }
        });
        commentLines.andNot(codeLines);
        return commentLines.cardinality();
    }

    // The text of a leaf from its node: textOf finds the file and the offset of the leaf by walking up the tree, which
    // for every leaf of a deep tree (a chain of thousands of calls) makes the count quadratic
    private static CharSequence leafText(PsiElement leaf) {
        final ASTNode node = leaf.getNode();
        return node != null ? node.getChars() : textOf(leaf);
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

    /// The lines of the element with text of a comment, including those that also hold code; a line with several
    /// comments counts once ([CommentLineCounter]). Unlike [#countCommentOnlyLines(PsiElement)], which counts the lines
    /// that hold nothing but comments.
    public static int countCommentLines(PsiElement element) {
        final CommentLineCounter counter = new CommentLineCounter(element);
        PsiTreeUtil.findChildrenOfType(element, PsiComment.class).forEach(counter::add);
        return counter.lines();
    }

    /// The lines of a class that are its own: those of [#countLinesOutside] with its inner classes as the nested
    /// elements. A line shared with an inner class (`class A { class B {} }`) still counts for the outer class when
    /// it holds code of it. The nested annotation types are inner classes too, although they have no row
    /// ([ClassTraits#hasRow]): their lines count for no class.
    public static int countLinesWithoutInnerClasses(PsiClass aClass) {
        return countLinesOutside(aClass, List.of(aClass.getInnerClasses()));
    }

    /// The non-blank lines of `element` that are its own and not those of the `nested` elements, counted per line and
    /// not by subtracting the total of each nested element, which takes a line shared by several of them away once
    /// for each. A line is its own if it holds code of the element outside the nested ones, or a comment of the
    /// element and nothing of a nested one. A line that a nested element shares with a comment of the element only
    /// belongs to the nested element, as it does for [#countCommentOnlyLines(PsiElement, Predicate)]. A nested element
    /// that is not inside `element` is ignored.
    public static int countLinesOutside(@Nullable PsiElement element, @NotNull Collection<? extends PsiElement> nested) {
        if (element == null || element instanceof PsiCompiledElement) {
            return 0;
        }
        final TextRange range = element.getTextRange();
        final List<TextRange> nestedRanges = new ArrayList<>();
        if (range != null) {
            for (final PsiElement n : nested) {
                final TextRange nestedRange = n.getTextRange();
                if (!(n instanceof PsiCompiledElement) && nestedRange != null && range.contains(nestedRange)
                        && n.getContainingFile() == element.getContainingFile()) {
                    nestedRanges.add(nestedRange.shiftLeft(range.getStartOffset()));
                }
            }
        }
        if (nestedRanges.isEmpty()) {
            return countLines(element);
        }
        final CharSequence text = textOf(element);
        final Cover inNested = new Cover(nestedRanges);
        final List<TextRange> commentRanges = new ArrayList<>();
        for (final PsiComment comment : PsiTreeUtil.findChildrenOfType(element, PsiComment.class)) {
            commentRanges.add(comment.getTextRange().shiftLeft(range.getStartOffset()));
        }
        final Cover inComment = new Cover(commentRanges);
        int lines = 0;
        boolean code = false;
        boolean comment = false;
        boolean nestedText = false;
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            final boolean nestedHere = inNested.covers(i);
            final boolean commentHere = inComment.covers(i);
            if (c == '\n' || c == '\r') {
                if (code || comment && !nestedText) {
                    lines++;
                }
                code = false;
                comment = false;
                nestedText = false;
            } else if (c != ' ' && c != '\t') {
                if (nestedHere) {
                    nestedText = true;
                } else if (commentHere) {
                    comment = true;
                } else {
                    code = true;
                }
            }
        }
        return code || comment && !nestedText ? lines + 1 : lines;
    }

    // Whether an offset is inside any of some ranges; asked for increasing offsets
    private static final class Cover {
        private final List<TextRange> ranges;
        private int next = 0;
        private int end = -1;

        Cover(List<TextRange> ranges) {
            this.ranges = ranges;
            ranges.sort(Comparator.comparingInt(TextRange::getStartOffset));
        }

        boolean covers(int offset) {
            while (next < ranges.size() && ranges.get(next).getStartOffset() <= offset) {
                end = Math.max(end, ranges.get(next++).getEndOffset());
            }
            return offset < end;
        }
    }

    /// The lines of the comments of the code that belongs to the row of a class (see [OwnCodeVisitor]), doc comments
    /// included, each line once ([CommentLineCounter]). Those of a nested annotation type count for no class, as its
    /// lines do.
    public static int countOwnCommentLines(PsiClass aClass) {
        final CommentLineCounter counter = new CommentLineCounter(aClass);
        aClass.accept(new OwnCodeVisitor() {
            @Override
            public void visitComment(@NotNull PsiComment comment) {
                super.visitComment(comment);
                counter.add(comment);
            }
        });
        return counter.lines();
    }

    /// Like [#countOwnCommentLines], but only the doc comments.
    public static int countOwnJavadocLines(PsiClass aClass) {
        final CommentLineCounter counter = new CommentLineCounter(aClass);
        aClass.accept(new OwnCodeVisitor() {
            @Override
            public void visitDocComment(@NotNull PsiDocComment comment) {
                super.visitDocComment(comment);
                counter.add(comment);
            }
        });
        return counter.lines();
    }
}
