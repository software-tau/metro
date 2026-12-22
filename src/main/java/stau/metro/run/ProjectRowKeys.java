package stau.metro.run;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClassOwner;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiNameIdentifierOwner;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.UsageSearchContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/// The key that a run of the whole project gives an element, found without the run: its plain key ([FileRowKeys]), or
/// that key qualified ([RowKeys]) when another file of the project declares an element with the same one.
///
/// The other files are looked up in the word index, by a name that any file declaring the key has in its code, and
/// their rows are read as the run would. It is meant for a request of the user, not for a highlighting pass.
public final class ProjectRowKeys {

    private ProjectRowKeys() {
    }

    /// The key of the row of the element in a run of the whole project. In a read action and in smart mode; it checks
    /// for cancellation at each file.
    ///
    /// @param element a declaration of the file with a row of the level; not the file, whose row (the file class of
    ///                Kotlin) has no name in the code to look for: its key is the plain one
    /// @param plain   its key in [FileRowKeys]
    public static @NotNull String of(@NotNull PsiFile file, @NotNull MetricLevel level, @NotNull PsiElement element,
                                     @NotNull String plain) {
        final RowOrigin origin = RowOrigin.of(element);
        final String word = declaredWord(file, element, plain);
        if (origin == null || word == null) {
            return plain;
        }
        final Project project = file.getProject();
        final Set<RowOrigin> origins = new LinkedHashSet<>();
        origins.add(origin);
        for (final VirtualFile candidate : filesWith(project, word)) {
            ProgressManager.checkCanceled();
            final PsiFile other = candidate.isValid() ? PsiManager.getInstance(project).findFile(candidate) : null;
            if (other != null && !other.equals(file) && packageOf(other).equals(packageOf(file))
                    && TraversedFiles.isTraversable(other) && FileRowKeys.of(other, level).containsValue(plain)) {
                origins.add(RowOrigin.of(project, candidate));
            }
        }
        return origins.size() == 1 ? plain : RowKeys.qualified(plain, RowKeys.qualifiers(origins).get(origin));
    }

    private static Collection<VirtualFile> filesWith(Project project, String word) {
        final Set<VirtualFile> files = new LinkedHashSet<>();
        PsiSearchHelper.getInstance(project).processCandidateFilesForText(GlobalSearchScope.projectScope(project),
                UsageSearchContext.IN_CODE, true, word, file -> {
                    files.add(file);
                    return true;
                });
        return files;
    }

    /// The name of the outermost declaration around the element, itself included, that is part of its key: of the class
    /// for its members, of the function for one of a Kotlin file. A name that the key does not have (the property that
    /// holds an object expression) may differ in the other file. `null` if there is none.
    private static @Nullable String declaredWord(PsiFile file, PsiElement element, String plain) {
        final String inPackage = plain.startsWith(packageOf(file) + '.')
                ? plain.substring(packageOf(file).length() + 1) : plain;
        final Set<String> wordsOfKey = new HashSet<>(
                // `Shop$1` is the first class without a name of `Shop`
                StringUtil.getWordsIn(inPackage.replace('$', ' ')));
        String word = null;
        for (PsiElement each = element; each != null && !(each instanceof PsiFile); each = each.getParent()) {
            if (each instanceof PsiNameIdentifierOwner owner && owner.getNameIdentifier() != null
                    && owner.getName() != null) {
                // a Kotlin name in backticks may have several words
                for (final String part : StringUtil.getWordsIn(owner.getName())) {
                    if (wordsOfKey.contains(part)) {
                        word = part;
                        break;
                    }
                }
            }
        }
        return word;
    }

    private static String packageOf(PsiFile file) {
        return file instanceof PsiClassOwner owner ? owner.getPackageName() : "";
    }
}
