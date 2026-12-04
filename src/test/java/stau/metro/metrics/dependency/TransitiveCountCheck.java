package stau.metro.metrics.dependency;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassOwner;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.AllClassesSearch;
import com.intellij.testFramework.PlatformTestUtil;
import stau.metro.core.SimpleRunContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.ToIntFunction;

/// Compares the transitive counts of a [DependencyMap] built over a whole project with those of
/// [ReachableCounts.BreadthFirstWalk], the algorithm the bit set propagation of [ComponentGraph] replaced, over the
/// same direct dependencies and dependents, for every class and package of the map. For the golden tests, whose
/// fixture is the corpus of every case the metrics treat differently.
public final class TransitiveCountCheck {

    /// What was compared: the classes and packages, and the counts that differ, one line each.
    public record Result(int classes, int packages, List<String> mismatches) {
    }

    private TransitiveCountCheck() {
    }

    /// Builds the map over the project in a pooled thread, as a run does, then compares. Called from the test
    /// thread, which has read access.
    public static Result compare(Project project) {
        final DependencyMap map = buildInBackground(project);
        final Set<PsiClass> classes = closure(seedClasses(project), aClass -> union(
                map.calculateDependencies(aClass), map.calculateDependents(aClass)));
        final Set<PsiPackage> seedPackages = new LinkedHashSet<>();
        for (final PsiClass aClass : classes) {
            seedPackages.addAll(map.calculatePackageDependencies(aClass));
            seedPackages.addAll(map.calculatePackageDependents(aClass));
            final PsiPackage own = packageOf(project, aClass);
            if (own != null) {
                seedPackages.add(own);
            }
        }
        final Set<PsiPackage> packages = closure(seedPackages, aPackage -> union(
                map.calculatePackageToPackageDependencies(aPackage), map.calculatePackageToPackageDependents(aPackage)));

        final List<String> mismatches = new ArrayList<>();
        compare("dependencies", classes, map::calculateTransitiveDependencies,
                new ReachableCounts.BreadthFirstWalk<>(map::calculateDependencies), PsiClass::getQualifiedName,
                mismatches);
        compare("dependents", classes, map::calculateTransitiveDependents,
                new ReachableCounts.BreadthFirstWalk<>(map::calculateDependents), PsiClass::getQualifiedName,
                mismatches);
        compare("package dependencies", packages, map::calculateTransitivePackageDependencies,
                new ReachableCounts.BreadthFirstWalk<>(map::calculatePackageToPackageDependencies),
                PsiPackage::getQualifiedName, mismatches);
        compare("package dependents", packages, map::calculateTransitivePackageDependents,
                new ReachableCounts.BreadthFirstWalk<>(map::calculatePackageToPackageDependents),
                PsiPackage::getQualifiedName, mismatches);
        return new Result(classes.size(), packages.size(), mismatches);
    }

    private static <T> void compare(String what, Collection<T> elements, ToIntFunction<T> bitSets,
                                    ReachableCounts.BreadthFirstWalk<T> walk, Function<T, String> name,
                                    List<String> mismatches) {
        for (final T element : elements) {
            final int expected = walk.reachableCount(element);
            final int actual = bitSets.applyAsInt(element);
            if (actual != expected) {
                mismatches.add("transitive " + what + " of " + name.apply(element) + ": " + actual + ", walk "
                        + expected);
            }
        }
    }

    private static DependencyMap buildInBackground(Project project) {
        final SimpleRunContext context = new SimpleRunContext(project, new AnalysisScope(project));
        final CompletableFuture<DependencyMap> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                future.complete(ProgressManager.getInstance().runProcess(
                        () -> DependencyMap.build(context, DependencyMap::new), new EmptyProgressIndicator()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 60_000);
    }

    private static Set<PsiClass> seedClasses(Project project) {
        final Set<PsiClass> out = new LinkedHashSet<>();
        AllClassesSearch.search(GlobalSearchScope.projectScope(project), project).forEach(aClass -> {
            out.add(aClass);
            return true;
        });
        return out;
    }

    private static PsiPackage packageOf(Project project, PsiClass aClass) {
        final PsiFile file = aClass.getContainingFile();
        return (file instanceof PsiClassOwner owner)
                ? JavaPsiFacade.getInstance(project).findPackage(owner.getPackageName())
                : null;
    }

    private static <T> Set<T> union(Set<T> first, Set<T> second) {
        final Set<T> out = new LinkedHashSet<>(first);
        out.addAll(second);
        return out;
    }

    // every element linked to a seed by any chain of edges, in either direction
    private static <T> Set<T> closure(Set<T> seeds, Function<T, Set<T>> neighbours) {
        final Set<T> out = new LinkedHashSet<>(seeds);
        final Deque<T> pending = new ArrayDeque<>(seeds);
        while (!pending.isEmpty()) {
            for (final T neighbour : neighbours.apply(pending.poll())) {
                if (out.add(neighbour)) {
                    pending.add(neighbour);
                }
            }
        }
        return out;
    }
}
