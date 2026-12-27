package stau.metro.breakdown;

import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.PartKind;

/// The code of a part of a value in one line: the beginning of a statement or of a declaration, up to its body, or a
/// whole expression, without its line breaks nor its comments. Reads PSI, and nothing of the language of the code.
final class CodeExcerpt {

    private static final int MAX_LENGTH = 100;
    // How much of an element is read: enough for what is shown, with the indentation of the lines in between
    private static final int MAX_READ = 1000;
    private static final char ELLIPSIS = '…';

    private CodeExcerpt() {
    }

    /// `if (a > b && c)`, `total(int from, int to)`, `a || b`.
    static @NotNull String of(@NotNull PsiElement element, @NotNull PartKind kind) {
        return switch (kind) {
            case OPERATOR_SERIES -> {
                final PsiElement chain = chainOf(element);
                yield excerpt(chain, chain.getTextRange().getStartOffset(), true);
            }
            case OPERATORS, CONDITIONAL, ELVIS, RECURSION ->
                    excerpt(element, element.getTextRange().getStartOffset(), true);
            case BLOCK -> "{ … }";
            default -> of(element);
        };
    }

    /// The beginning of a statement, or of a declaration from its name.
    static @NotNull String of(@NotNull PsiElement element) {
        return excerpt(element, element.getTextOffset(), false);
    }

    // The largest expression with only that operator, which Kotlin has as one expression inside another
    private static PsiElement chainOf(PsiElement operator) {
        PsiElement chain = operator.getParent();
        while (chain.getParent() != null && chain.getParent().getClass() == chain.getClass()
                && chain.getParent().getFirstChild() == chain && hasOperator(chain.getParent(), operator.getText())) {
            chain = chain.getParent();
        }
        return chain;
    }

    /// Whether the operator is one of the direct children of the expression.
    static boolean hasOperator(@NotNull PsiElement expression, @NotNull String operator) {
        for (PsiElement child = expression.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.textMatches(operator)) {
                return true;
            }
        }
        return false;
    }

    // The text of the element from the offset. Only the beginning of it, up to the brace of its body or the end of its
    // first line outside parentheses, unless the whole is asked for
    private static String excerpt(PsiElement element, int from, boolean whole) {
        final int end = element.getTextRange().getEndOffset();
        final CharSequence text = element.getContainingFile().getViewProvider().getContents()
                .subSequence(from, Math.min(end, from + MAX_READ));
        final StringBuilder excerpt = new StringBuilder();
        int parentheses = 0;
        // the quote that opened the string or the character being read, whose parentheses and braces are only text
        char quote = 0;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            final char aChar = text.charAt(i);
            final PsiComment comment = aChar == '/' && quote == 0 ? commentAt(element, from + i) : null;
            if (comment != null) {
                i = comment.getTextRange().getEndOffset() - from - 1;
                continue;
            }
            if (quote != 0) {
                quote = aChar == quote && !escaped ? 0 : quote;
                escaped = aChar == '\\' && !escaped;
            } else if (aChar == '"' || aChar == '\'') {
                quote = aChar;
            } else if (!whole && parentheses <= 0 && !excerpt.isEmpty() && (aChar == '\n' || aChar == '{')) {
                return excerpt.toString().stripTrailing();
            } else {
                parentheses += aChar == '(' ? 1 : aChar == ')' ? -1 : 0;
            }
            if (!Character.isWhitespace(aChar)) {
                excerpt.append(aChar);
            } else if (!excerpt.isEmpty() && excerpt.charAt(excerpt.length() - 1) != ' ') {
                excerpt.append(' ');
            }
            if (excerpt.length() > MAX_LENGTH) {
                return excerpt.substring(0, MAX_LENGTH - 1).stripTrailing() + ELLIPSIS;
            }
        }
        return excerpt.toString().stripTrailing();
    }

    private static @Nullable PsiComment commentAt(PsiElement element, int offset) {
        return PsiTreeUtil.getParentOfType(element.getContainingFile().findElementAt(offset), PsiComment.class, false);
    }
}
