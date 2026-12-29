package stau.metro.metrics.dependency;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.metrics.dependency.DependencyCycles.ClassUse;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

/// Finds, in the code as it is now, where a class uses another. It is the walk that a run counts the dependencies with
/// ([DependencyMap]), over the files of the class only, so what it finds is what makes the dependency and nothing else.
public final class DependencyPlaces {

    private DependencyPlaces() {
    }

    /// The uses that make the dependency, nested classes included, in the order of the code; none if the code has
    /// changed since the run and there is none left. Resolves references: to be called inside a read action, off the EDT
    /// and with the indexes ready.
    ///
    /// @return elements whose [PsiElement#getTextOffset] is where each use is
    public static @NotNull List<PsiElement> of(@NotNull Project project, @NotNull ClassUse use) {
        return find(project, use, DependencyMap::topLevelOf);
    }

    /// The uses of one class by another as [DependencyCouplings] has them, without those of the classes nested in them,
    /// which are others. To be called as [#of].
    public static @NotNull List<PsiElement> ofNamed(@NotNull Project project, @NotNull ClassUse use) {
        return find(project, use, UnaryOperator.identity());
    }

    private static List<PsiElement> find(Project project, ClassUse use, UnaryOperator<PsiClass> nodeOf) {
        final List<PsiElement> places = new ArrayList<>();
        final List<VirtualFile> files = use.from().files().stream().filter(VirtualFile::isValid)
                .sorted(Comparator.comparing(VirtualFile::getPath)).toList();
        for (final VirtualFile virtualFile : files) {
            final PsiFile file = PsiManager.getInstance(project).findFile(virtualFile);
            if (file != null) {
                final Uses uses = new Uses(use, nodeOf);
                uses.collectFrom(file);
                places.addAll(uses.places.stream().sorted(Comparator.comparingInt(PsiElement::getTextOffset)).toList());
            }
        }
        return places;
    }

    // A map that keeps the places of one dependency instead of the dependencies
    private static final class Uses extends DependencyMap {

        private final ClassUse use;
        private final UnaryOperator<PsiClass> nodeOf;
        private final Set<PsiElement> places = new LinkedHashSet<>();

        Uses(ClassUse use, UnaryOperator<PsiClass> nodeOf) {
            this.use = use;
            this.nodeOf = nodeOf;
        }

        void collectFrom(PsiFile file) {
            if (file instanceof PsiJavaFile) {
                collect(file);
                return;
            }
            final LanguageSupport support = LanguageSupport.forFile(file);
            if (support != null) {
                support.collectDependencies(file, this);
            }
        }

        @Override
        public void addNamedClass(@NotNull PsiClass aClass) {
            // only the uses matter
        }

        @Override
        void addDependency(@NotNull PsiClass dependent, @NotNull PsiClass dependency, @NotNull PsiElement place) {
            if (isOf(use.from(), dependent) && isOf(use.to(), dependency)) {
                places.add(place);
            }
        }

        // By name: the code of a class can see only one class of each name
        private boolean isOf(DependencyCycles.Node node, PsiClass aClass) {
            return node.name().equals(nameOf(nodeOf.apply(aClass)));
        }
    }
}
