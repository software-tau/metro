package stau.metro.core;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;

/// Where a [LanguageSupport] puts the classes of a file and what they use, while the dependency map of a run is
/// built. Called inside the read action of that file.
public interface DependencySink {

    /// The class is one of the classes of the analysed scope.
    void addNamedClass(@NotNull PsiClass aClass);

    /// The dependent uses the class. It becomes a dependency unless the class is the dependent itself, a compiled
    /// class or an anonymous or local one: the filter that `DependencyCollector.addClass` had.
    void addUse(@NotNull PsiClass dependent, @NotNull PsiClass used);
}
