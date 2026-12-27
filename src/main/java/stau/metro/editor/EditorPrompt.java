package stau.metro.editor;

import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.ui.awt.RelativePoint;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ai.PromptCopy;
import stau.metro.ai.PromptSubject;
import stau.metro.ai.PromptValue;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.Supplier;

/// Copies the prompt for an AI assistant ([PromptCopy]) of an element of a file, with the values that its code has now.
final class EditorPrompt {

    private EditorPrompt() {
    }

    /// Copies the prompt of one element of the file; to be called in the EDT.
    ///
    /// @param file  the file, or `null` if it is gone; asked for in a background thread, inside a read action
    /// @param asked tells the element among those of the file
    /// @param where the place of the confirmation
    static void copy(@NotNull Project project, @NotNull Supplier<@Nullable PsiFile> file,
                     @NotNull Predicate<MeasuredElement> asked, @NotNull Supplier<@Nullable RelativePoint> where) {
        PromptCopy.start(project, () -> {
            final PsiFile current = file.get();
            return current == null || DumbService.isDumb(project) ? null : subjectOf(current, asked);
        }, where);
    }

    /// The element with its values beyond a threshold; with those that the project accepted only if it has no other.
    ///
    /// @return `null` if the file does not have the element, or all of its values are within the thresholds
    static @Nullable PromptSubject subjectOf(@NotNull PsiFile file, @NotNull Predicate<MeasuredElement> asked) {
        for (final MeasuredElement element : FileMetrics.of(file, false).elements()) {
            if (asked.test(element)) {
                final List<LiveValue> values = element.beyond().isEmpty() ? element.accepted() : element.beyond();
                final PsiElement declaration = declarationOf(file, element);
                return values.isEmpty() || declaration == null ? null
                        : PromptSubject.of(element.level(), element.key(), declaration,
                        values.stream().map(EditorPrompt::promptValue).toList(), false);
            }
        }
        return null;
    }

    private static @Nullable PsiElement declarationOf(PsiFile file, MeasuredElement element) {
        return FileValues.of(file).keys(element.level()).entrySet().stream()
                .filter(entry -> element.key().equals(entry.getValue()))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    private static PromptValue promptValue(LiveValue value) {
        return new PromptValue(value.metric(), value.value(), value.assessment().limits(), true);
    }
}
