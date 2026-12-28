package stau.metro.metrics.dependency;

import com.intellij.analysis.AnalysisScope;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.impl.search.JavaOverridingMethodsSearcher;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.searches.ClassInheritorsSearch;
import com.intellij.psi.search.searches.DirectClassInheritorsSearch;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;
import stau.metro.core.LanguageSupport.UnseenOverride;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.FileInProgress;
import stau.metro.metrics.psi.MethodTraits;
import stau.metro.metrics.psi.SuperMethods;
import stau.metro.run.TraversedFiles;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The inheritors of the classes of a metrics run, shared by its hierarchy metrics (number of children and of
/// subclasses, overrides, leaf classes...), so each class is searched once however many metrics ask.
///
/// Only the classes that the run counts are inheritors: named, non-compiled Java classes and interfaces, and the
/// classes of the graph of a file that a language support handles ([#isSupportClass]), declared in a file the run
/// traverses ([TraversedFiles#isTraversed]). The search itself covers the whole project, so a class of the scope has
/// inheritors through ancestors outside the scope. The anonymous and local ones are inheritors only for
/// [#getInheritorsWithAnonymousAndLocal].
///
/// The searches run lazily, when a query asks, inside the read action of the computation, in the thread of the run,
/// and check the cancellation of the run's indicator. Not thread-safe. The answers are kept only while the run stays
/// in the file of the class asked about, so that no PSI of earlier files stays reachable: ask about the classes of one
/// file at a time, as the traversal does. They are dropped too when PSI changes ([FileInProgress]).
public final class InheritorMap {

    /// The map of the run. Creating it takes no read action and does not wait for indexing (the searches are done
    /// by the queries, in smart mode); it is not declared by the metrics, whose computations get it lazily with
    /// `context.get(InheritorMap.INPUT)`.
    public static final RunInput<InheritorMap> INPUT = RunInput.of("InheritorMap", InheritorMap::new);

    private final AnalysisScope scope;
    private final GlobalSearchScope searchScope;
    private final Map<PsiClass, List<PsiClass>> inheritorsPerClass = new HashMap<>();
    // with the anonymous and local ones, of the classes searched with them
    private final Map<PsiClass, List<PsiClass>> allInheritorsPerClass = new HashMap<>();
    // whether a class has a direct subclass, if it was searched for that alone
    private final Map<PsiClass, Boolean> directSubclassPerClass = new HashMap<>();
    // the overrides of the inheritors of a class that Java does not tell, by each method that they override
    private final Map<PsiClass, Map<PsiMethod, List<UnseenOverride>>> unseenOverridesPerClass = new HashMap<>();
    private final Map<VirtualFile, Boolean> traversedPerFile = new HashMap<>();
    // whether some metric of the run asks for the anonymous and local inheritors
    private boolean withAnonymousAndLocal = false;
    private int searches;
    private int directSearches;
    private final FileInProgress currentFile = new FileInProgress();

    private InheritorMap(@NotNull RunContext context) {
        scope = context.getScope();
        searchScope = GlobalSearchScope.projectScope(context.getProject());
    }

    /// Every Java class and interface, and every class of a language support ([#isSupportClass]), that inherits from
    /// `aClass`, directly or not, declared in a file the run traverses ([TraversedFiles#isTraversed]). Anonymous and
    /// local classes ([ClassTraits#isAnonymousOrLocal]) are left out, and so are compiled ones, those that a support
    /// does not measure (an object expression, a local class, an enum entry) and those of other languages. The order
    /// is that of the platform search and is not specified. Remembered per class while the run stays in the file of `aClass`.
    ///
    /// @param aClass a valid class
    /// @return a list the map keeps: the caller must not modify it; never `null`
    public @NotNull List<PsiClass> getInheritors(@NotNull PsiClass aClass) {
        enterFileOf(aClass);
        if (!inheritorsPerClass.containsKey(aClass)) {
            search(aClass);
        }
        return inheritorsPerClass.get(aClass);
    }

    /// The classes of [#getInheritors] and also the anonymous and local ones of Java, with the same conditions
    /// otherwise (the bodies of the constants of an enum are anonymous). Those of a language support are not among them:
    /// the support says what each extends ([LanguageSupport#superclassesOf]). Once a metric asks, every search of the
    /// run finds the anonymous and local ones, so that the search of a class serves this question and [#getInheritors];
    /// until then no search pays for them.
    ///
    /// @param aClass a valid class
    /// @return a list the map keeps: the caller must not modify it; never `null`
    public @NotNull List<PsiClass> getInheritorsWithAnonymousAndLocal(@NotNull PsiClass aClass) {
        enterFileOf(aClass);
        if (!allInheritorsPerClass.containsKey(aClass)) {
            withAnonymousAndLocal = true;
            search(aClass);
        }
        return allInheritorsPerClass.get(aClass);
    }

    // only the PSI of the file in progress is kept, and only while PSI does not change
    private void enterFileOf(PsiClass aClass) {
        // the file of the declaration: the node of a Kotlin class has a fake file of its own
        if (currentFile.enter(aClass.getNavigationElement().getContainingFile())) {
            inheritorsPerClass.clear();
            allInheritorsPerClass.clear();
            directSubclassPerClass.clear();
            unseenOverridesPerClass.clear();
        }
    }

    private void search(PsiClass aClass) {
        ProgressManager.checkCanceled();
        searches++;
        final List<PsiClass> inheritors = new ArrayList<>();
        final List<PsiClass> allInheritors = new ArrayList<>();
        ClassInheritorsSearch.search(aClass, searchScope, true, true, withAnonymousAndLocal).forEach(inheritor -> {
            ProgressManager.checkCanceled();
            if (isMeasured(inheritor)) {
                allInheritors.add(inheritor);
                if (!ClassTraits.isAnonymousOrLocal(inheritor)) {
                    inheritors.add(inheritor);
                }
            }
            return true;
        });
        inheritorsPerClass.put(aClass, inheritors);
        if (withAnonymousAndLocal) {
            allInheritorsPerClass.put(aClass, allInheritors);
        }
    }

    /// Whether some class that [#getInheritors] returns extends or implements `aClass` directly: the same test as
    /// Number of children. Uses the inheritors already found, if any; otherwise it searches only the direct
    /// inheritors, over the same scope, and stops at the first one that counts, so a class with many subclasses is
    /// not searched in full. Remembered per class as the inheritors are.
    public boolean hasDirectSubclass(@NotNull PsiClass aClass) {
        enterFileOf(aClass);
        final List<PsiClass> cached = inheritorsPerClass.get(aClass);
        if (cached != null) {
            for (PsiClass inheritor : cached) {
                if (inheritor.isInheritor(aClass, false)) {
                    return true;
                }
            }
            return false;
        }
        final Boolean known = directSubclassPerClass.get(aClass);
        if (known != null) {
            return known;
        }
        ProgressManager.checkCanceled();
        directSearches++;
        final boolean found = !DirectClassInheritorsSearch.search(aClass, searchScope, true).forEach(inheritor -> {
            ProgressManager.checkCanceled();
            return !(isCounted(inheritor) && inheritor.isInheritor(aClass, false));
        });
        directSubclassPerClass.put(aClass, found);
        return found;
    }

    /// How many members override a method, directly or not.
    ///
    /// @param all      with the abstract ones
    /// @param concrete those that are not abstract
    public record Overriding(int all, int concrete) {
    }

    /// The members that override `method`, directly or not, as `OverridingMethodsSearch` finds them and as the language
    /// of the inheritors tells ([LanguageSupport#unseenOverrides]), but only those declared in a class that
    /// [#getInheritors] would count (or in a superclass of one of them that implements an interface method for it).
    /// None for a method without a containing class.
    public @NotNull Overriding countOverriding(@NotNull PsiMethod method) {
        final PsiClass containingClass = method.getContainingClass();
        if (containingClass == null) {
            return new Overriding(0, 0);
        }
        final List<PsiClass> inheritors = getInheritors(containingClass);
        // each with whether it is abstract
        final Map<PsiMethod, Boolean> overriding = new HashMap<>();
        addOverriding(method, containingClass, inheritors, overriding);
        // those of the members that Java does not see
        int unseen = 0;
        int concreteUnseen = 0;
        for (final UnseenOverride override : unseenOverrides(containingClass, inheritors, method)) {
            final PsiMethod member = override.method();
            if (member == null) {
                unseen++;
                concreteUnseen += override.isAbstract() ? 0 : 1;
            } else if (isCounted(member.getContainingClass())) {
                overriding.put(member, override.isAbstract());
                // a method that overrides the member has its signature, not that of the method
                final PsiClass owner = member.getContainingClass();
                addOverriding(member, owner, inheritors.stream()
                        .filter(inheritor -> inheritor.isInheritor(owner, true)).toList(), overriding);
            }
        }
        return new Overriding(overriding.size() + unseen,
                Collections.frequency(overriding.values(), false) + concreteUnseen);
    }

    // Those of the inheritors of the class of the method that have its signature
    private void addOverriding(PsiMethod method, PsiClass containingClass, List<PsiClass> inheritors,
                               Map<PsiMethod, Boolean> overriding) {
        for (final PsiClass inheritor : inheritors) {
            ProgressManager.checkCanceled();
            final PsiMethod found =
                    JavaOverridingMethodsSearcher.findOverridingMethod(inheritor, method, containingClass);
            if (found != null && isCounted(found.getContainingClass())
                    && (inheritor.equals(found.getContainingClass()) || !hasUnseen(inheritor, method))) {
                overriding.put(found, MethodTraits.isAbstract(found));
            }
        }
    }

    // Whether the class overrides the method with a member of its own that Java does not see: then what it inherits
    // from a superclass does not implement the method for it
    private static boolean hasUnseen(PsiClass aClass, PsiMethod method) {
        return SuperMethods.unseenOverrides(aClass).stream().anyMatch(override -> override.method() == null
                && SuperMethods.withTheirs(override.overridden()).contains(method));
    }

    // Those of the inheritors of the class that override the method, directly or not
    private List<UnseenOverride> unseenOverrides(PsiClass aClass, List<PsiClass> inheritors, PsiMethod method) {
        Map<PsiMethod, List<UnseenOverride>> overrides = unseenOverridesPerClass.get(aClass);
        if (overrides == null) {
            overrides = new HashMap<>();
            for (final PsiClass inheritor : inheritors) {
                ProgressManager.checkCanceled();
                for (final UnseenOverride override : SuperMethods.unseenOverrides(inheritor)) {
                    for (final PsiMethod overridden : SuperMethods.withTheirs(override.overridden())) {
                        overrides.computeIfAbsent(overridden, key -> new ArrayList<>()).add(override);
                    }
                }
            }
            unseenOverridesPerClass.put(aClass, overrides);
        }
        return overrides.getOrDefault(method, List.of());
    }

    /// The number of searches of inheritors that the map has done, for the tests.
    public int searches() {
        return searches;
    }

    /// The number of searches of direct subclasses that the map has done, for the tests.
    public int directSearches() {
        return directSearches;
    }

    /// Whether the class is one that a language support measures: a class of the graph
    /// ([LanguageSupport#graphClasses]) of the file of its navigation element, if a support handles that file;
    /// `false` for a Java class and for a class without a file.
    public static boolean isSupportClass(@NotNull PsiClass aClass) {
        final PsiFile file = aClass.getNavigationElement().getContainingFile();
        if (file == null) {
            return false;
        }
        final LanguageSupport support = LanguageSupport.forFile(file);
        return support != null && support.graphClasses(file).contains(aClass);
    }

    private boolean isCounted(@Nullable PsiClass aClass) {
        return aClass != null && !ClassTraits.isAnonymousOrLocal(aClass) && isMeasured(aClass);
    }

    private boolean isMeasured(@NotNull PsiClass aClass) {
        return !(aClass instanceof PsiCompiledElement)
                && (aClass.getLanguage().isKindOf(JavaLanguage.INSTANCE) || isSupportClass(aClass))
                && isTraversed(aClass);
    }

    private boolean isTraversed(@NotNull PsiClass aClass) {
        final PsiFile file = aClass.getNavigationElement().getContainingFile();
        final VirtualFile virtualFile = file == null ? null : file.getVirtualFile();
        if (virtualFile == null) {
            return false;
        }
        return traversedPerFile.computeIfAbsent(virtualFile, f -> TraversedFiles.isTraversed(scope, aClass));
    }
}
