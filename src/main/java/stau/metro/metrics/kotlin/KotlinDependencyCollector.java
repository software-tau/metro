package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.kdoc.psi.api.KDoc;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtTypeAlias;
import stau.metro.core.DependencySink;

import java.util.List;

/// Collects the classes of a Kotlin file and what they use into the dependency map, by "El grafo en Kotlin" of the
/// design: every Kotlin reference written in the code of a node, with all its targets, is a use of the classes of
/// the graph that hold them ([KotlinGraph#classesOf]); the sink folds a companion object into its class
/// ([KotlinGraph#dependencyNodeOf]) and filters out the node itself and what is compiled, anonymous or local.
///
/// The code is that of the declarations of the file: the classes and the top-level functions and properties. The
/// imports, the package line, the annotations of the file, the `typealias` declarations and KDoc name without using
/// and are not walked. The walk uses no recursion and checks for cancellation at each element it resolves
/// ([KotlinTargets#of]).
final class KotlinDependencyCollector {

    private KotlinDependencyCollector() {
    }

    /// Adds every node of the file and, for every Kotlin reference of its code outside KDoc, imports and the
    /// package line, the use of the classes of its targets by the node the reference lies in. References are asked
    /// only of the kinds of node that can have one ([KotlinTargets#canHaveReferences]).
    static void collect(@NotNull KtFile file, @NotNull DependencySink sink) {
        KotlinGraph.nodes(file).values().forEach(sink::addNamedClass);
        final PsiRecursiveElementWalkingVisitor visitor = new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KDoc) {
                    return;
                }
                if (KotlinTargets.canHaveReferences(element)) {
                    addUses(element, sink);
                }
                super.visitElement(element);
            }
        };
        for (final KtDeclaration declaration : file.getDeclarations()) {
            if (!(declaration instanceof KtTypeAlias)) {
                declaration.accept(visitor);
            }
        }
    }

    private static void addUses(PsiElement element, DependencySink sink) {
        final List<PsiElement> targets = KotlinTargets.of(element);
        if (targets.isEmpty()) {
            return;
        }
        final PsiClass dependent = KotlinGraph.nodeOf(element);
        if (dependent == null) {
            return;
        }
        for (final PsiElement target : targets) {
            for (final PsiClass used : KotlinGraph.classesOf(target)) {
                sink.addUse(dependent, used, element);
            }
        }
    }
}
