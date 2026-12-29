package stau.metro.core;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

/// Where a [LanguageSupport] puts the classes of a file and what they use, while the dependency map of a run is
/// built. Called inside the read action of that file.
public interface DependencySink {

    /// The class is one of the classes of the analysed scope; its node ([LanguageSupport#dependencyNodeOf]) is the
    /// class of the graph.
    void addNamedClass(@NotNull PsiClass aClass);

    /// The dependent uses the class. It becomes a dependency between the nodes of the two
    /// ([LanguageSupport#dependencyNodeOf]) unless the class is a compiled class, an anonymous or local one, the filter
    /// that `DependencyCollector.addClass` had, or the class of arrays, or its node is that of the dependent.
    ///
    /// @param place the code of the dependent that uses it: its [PsiElement#getTextOffset] is where the use is shown
    void addUse(@NotNull PsiClass dependent, @NotNull PsiClass used, @NotNull PsiElement place);
}
