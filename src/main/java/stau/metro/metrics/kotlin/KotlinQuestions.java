package stau.metro.metrics.kotlin;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.util.ExceptionUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtElement;

import java.util.function.Supplier;

/// The questions that a metric asks the compiler about the names inside one declaration, for a metric that has an
/// answer for the names that do not resolve.
///
/// To resolve a name the compiler resolves the whole body around it, which overflows the stack on an expression of
/// thousands of operands. The metric then takes the names of that declaration as those that do not resolve, with a
/// warning, and keeps the values of the rest of the file. Nothing more is asked about the declaration, since each
/// question would overflow again.
final class KotlinQuestions {

    private static final Logger LOG = Logger.getInstance(KotlinQuestions.class);

    private final KtElement declaration;
    private boolean overflowed;

    KotlinQuestions(@NotNull KtElement declaration) {
        this.declaration = declaration;
    }

    /// The answer to the question, or `unresolved` if the compiler overflows the stack on it or did on an earlier one;
    /// any other failure, a cancellation included, is thrown.
    <T> T ask(@NotNull Supplier<T> question, T unresolved) {
        if (overflowed) {
            return unresolved;
        }
        try {
            return question.get();
        } catch (RuntimeException | StackOverflowError e) {
            if (!ExceptionUtil.causedBy(e, StackOverflowError.class)) {
                throw e;
            }
            overflowed = true;
            LOG.warn("The names of a declaration of " + declaration.getContainingKtFile().getVirtualFile()
                    + " are taken as unresolved: resolving them overflowed the stack");
            return unresolved;
        }
    }
}
