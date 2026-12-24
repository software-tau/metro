package stau.metro.run;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.MethodSignatures;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/// The keys that a run files the method, class and interface rows of one file under, for whoever has the element and
/// not a run: the editor, which looks up what is accepted of it. They are the plain keys, before a run qualifies
/// those that several elements share ([RowKeys]): one file does not tell whether another one has the same.
///
/// Reads PSI, so it needs a read action. It resolves nothing but the types of the overloads whose first seven
/// parameters have the same short types, as [MethodSignatures] does.
public final class FileRowKeys {

    private FileRowKeys() {
    }

    /// The key of a class or interface: its qualified name, `null` if it has none and so no row.
    static @Nullable String of(@NotNull PsiClass aClass) {
        return aClass.getQualifiedName();
    }

    /// The key of a method: its signature.
    static @NotNull String of(@NotNull PsiMethod method) {
        return MethodSignatures.of(method);
    }

    /// The key of each element of the file that a run can give a row of the level: the methods and classes of a Java
    /// file ([FileElements]), or what the [LanguageSupport] of the file gives rows to
    /// ([LanguageSupport#rowKeys]).
    ///
    /// @param level the level of the rows; no other than methods, classes and interfaces has elements of a file
    /// @return unmodifiable; empty for a file that no run measures
    public static @NotNull Map<PsiElement, String> of(@NotNull PsiFile file, @NotNull MetricLevel level) {
        if (level != MetricLevel.METHOD && level != MetricLevel.CLASS && level != MetricLevel.INTERFACE) {
            return Map.of();
        }
        if (!(file instanceof PsiJavaFile)) {
            final LanguageSupport support = LanguageSupport.forFile(file);
            return support == null ? Map.of() : Collections.unmodifiableMap(support.rowKeys(file, level));
        }
        final FileElements elements = FileElements.of(file);
        final Map<PsiElement, String> keys = new LinkedHashMap<>();
        if (level == MetricLevel.METHOD) {
            for (final PsiMethod method : elements.methods()) {
                keys.put(method, of(method));
            }
            return Collections.unmodifiableMap(keys);
        }
        for (final PsiClass aClass : elements.classes()) {
            if (level == MetricLevel.CLASS ? ClassTraits.isMeasuredClass(aClass)
                    : ClassTraits.isMeasuredInterface(aClass)) {
                keys.put(aClass, of(aClass));
            }
        }
        return Collections.unmodifiableMap(keys);
    }
}
