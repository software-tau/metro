package stau.metro.breakdown;

import com.intellij.openapi.util.NlsSafe;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.PartKind;
import stau.metro.i18n.MetroBundle;

/// Why each part of a value counts, in the language of the plugin.
final class PartTexts {

    private PartTexts() {
    }

    /// `if, 2 for nesting`: what the part is and how much of it comes from the code around it, if any does.
    static @NotNull @Nls String reason(@NotNull PsiElement element, @NotNull PartKind kind, int amount, int nesting) {
        final String what = what(element, kind, amount);
        return nesting == 0 ? what : MetroBundle.message("breakdown.reason.nested", what, nesting);
    }

    private static @Nls String what(PsiElement element, PartKind kind, int amount) {
        return switch (kind) {
            case BASE -> MetroBundle.message("breakdown.reason.base");
            case METHOD -> MetroBundle.message(isInitialization(element)
                    ? "breakdown.reason.initialization" : "breakdown.reason.method");
            case IF -> keyword("if");
            case ELSE_IF -> keyword("else if");
            case ELSE -> keyword("else");
            case LOOP -> MetroBundle.message("breakdown.reason.loop");
            // the word of the language: switch or when
            case SWITCH -> keyword(firstWord(element));
            case CASE -> MetroBundle.message("breakdown.reason.case");
            case GUARD -> MetroBundle.message("breakdown.reason.guard");
            case CONDITIONAL, ELVIS -> MetroBundle.message("breakdown.reason.operator", "?:");
            case TRY -> keyword("try");
            case CATCH -> keyword("catch");
            case FINALLY -> keyword("finally");
            case SYNCHRONIZED -> keyword("synchronized");
            case OPERATOR_SERIES -> MetroBundle.message("breakdown.reason.series", element.getText());
            case OPERATORS -> {
                final String operator = CodeExcerpt.hasOperator(element, "&&") ? "&&" : "||";
                yield amount == 1 ? MetroBundle.message("breakdown.reason.operator", operator)
                        : MetroBundle.message("breakdown.reason.operators", amount, operator);
            }
            case LABELED_JUMP -> MetroBundle.message("breakdown.reason.jump");
            case RECURSION -> MetroBundle.message("breakdown.reason.recursion");
            case LAMBDA -> MetroBundle.message("breakdown.reason.lambda");
            case LOCAL_FUNCTION -> MetroBundle.message("breakdown.reason.local-function");
            case LOCAL_CLASS -> MetroBundle.message("breakdown.reason.local-class");
            case INITIALIZER -> MetroBundle.message("breakdown.reason.initializer");
            case BLOCK -> MetroBundle.message("breakdown.reason.block");
        };
    }

    // The initialization of a class, whose row is the class itself
    private static boolean isInitialization(PsiElement method) {
        final LanguageSupport support = method instanceof PsiMethod
                ? null : LanguageSupport.forFile(method.getContainingFile());
        return support != null && support.isClassDeclaration(method);
    }

    // A word of the programming language, the same in every language of the plugin
    private static @NlsSafe String keyword(String word) {
        return word;
    }

    private static String firstWord(PsiElement element) {
        PsiElement leaf = element;
        while (leaf.getFirstChild() != null) {
            leaf = leaf.getFirstChild();
        }
        return leaf.getText();
    }
}
