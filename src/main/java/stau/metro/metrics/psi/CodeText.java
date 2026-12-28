package stau.metro.metrics.psi;

import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiWhiteSpace;
import org.jetbrains.annotations.NotNull;

/// The text of a piece of code without its layout, for the measures that tell elements apart by their text (the
/// operands of Halstead), so that reformatting the code does not change them.
public final class CodeText {

    private CodeText() {
    }

    /// The text of the tokens of the element, without the whitespace and the comments between them, and with a single
    /// space between two tokens that would otherwise run together (`new A`): `MAX + 1` and `MAX+1` give the same
    /// text, and so do `a.b` and `a /* x */ .b`. The text inside a token, that of a string literal say, is kept as it
    /// is. Java and Kotlin alike.
    public static @NotNull String withoutLayout(@NotNull PsiElement element) {
        final String text = element.getText();
        if (!mayHaveLayout(text)) {
            return text;
        }
        final StringBuilder compact = new StringBuilder(text.length());
        append(element, compact);
        return compact.toString();
    }

    /// The text without layout of the elements from the first to the last, two children of the same element: that of
    /// `MAX + 1` in `MAX + 1 + size`.
    public static @NotNull String withoutLayout(@NotNull PsiElement first, @NotNull PsiElement last) {
        final StringBuilder compact = new StringBuilder();
        for (PsiElement element = first; element != null; element = element == last ? null : element.getNextSibling()) {
            append(element, compact);
        }
        return compact.toString();
    }

    private static void append(PsiElement element, StringBuilder compact) {
        element.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement child) {
                if (child instanceof PsiWhiteSpace || child instanceof PsiComment) {
                    return;
                }
                if (child.getFirstChild() != null) {
                    super.visitElement(child);
                    return;
                }
                final String token = child.getText();
                if (!token.isEmpty() && !compact.isEmpty()
                        && Character.isJavaIdentifierPart(compact.charAt(compact.length() - 1))
                        && Character.isJavaIdentifierPart(token.charAt(0))) {
                    compact.append(' ');
                }
                compact.append(token);
            }
        });
    }

    // whether the text may hold whitespace or a comment; most operands have neither and keep their text as it is
    private static boolean mayHaveLayout(String text) {
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (Character.isWhitespace(c) || c == '/') {
                return true;
            }
        }
        return false;
    }
}
