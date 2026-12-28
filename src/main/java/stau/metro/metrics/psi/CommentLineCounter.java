package stau.metro.metrics.psi;

import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

/// The lines that the comments of an element hold, each line once however many comments it has: `/* a */ /* b */` is
/// one line, and so is the one where a comment of several lines ends and another starts. The comments are handed over
/// in document order, and each one [#add]s the lines that none before it had. The text of the element is gone through
/// once, whatever the number of its comments.
///
/// Only the comments handed over count, so a caller that leaves some out (those of a nested class, say) gets the lines
/// of the others.
public final class CommentLineCounter {

    private final CharSequence text;
    private int offset;
    private boolean lineCounted = false;
    private int lines = 0;

    /// A counter for the comments inside the element, or for the element if it is a comment.
    public CommentLineCounter(@NotNull PsiElement element) {
        text = element.getContainingFile().getViewProvider().getContents();
        offset = element.getTextRange().getStartOffset();
    }

    /// Adds the lines with text of the comment and returns how many of them are new. A comment inside the previous one
    /// adds nothing.
    public int add(@NotNull PsiComment comment) {
        final int before = lines;
        goTo(comment.getTextRange().getStartOffset(), false);
        goTo(comment.getTextRange().getEndOffset(), true);
        return lines - before;
    }

    /// The lines of all the comments added.
    public int lines() {
        return lines;
    }

    private void goTo(int end, boolean inComment) {
        final int last = Math.min(end, text.length());
        for (; offset < last; offset++) {
            final char aChar = text.charAt(offset);
            if (aChar == '\n' || aChar == '\r') {
                lineCounted = false;
            } else if (inComment && !lineCounted && aChar != ' ' && aChar != '\t') {
                lineCounted = true;
                lines++;
            }
        }
    }
}
