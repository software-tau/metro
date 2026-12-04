package stau.metro.metrics.dependency;

import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.diagnostic.ControlFlowException;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.util.PsiUtil;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.DependencySink;
import stau.metro.core.LanguageSupport;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.ElementLocation;
import stau.metro.metrics.psi.TestSources;
import stau.metro.run.SmartReadAction;
import stau.metro.run.TraversedFiles;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/// Which classes (and packages) of the analysed scope depend on which, collected from the Java files by a
/// `DependencyCollector` and from the files of a [LanguageSupport] by that support
/// ([LanguageSupport#collectDependencies]), and the graphs over them that the dependency metrics read: direct and
/// transitive dependencies and dependents, cycles (strongly connected components) and levels. Only the named classes
/// of the files of the scope are analysed ([#isAnalysed]); their dependencies may be any source class. Other files add
/// nothing.
///
/// Test code (a class under a test source root) keeps its own dependencies, but is not a dependent of production code:
/// a use of a production class from a test class is one of the test class's dependencies, and adds nothing to the
/// dependents of the production class, nor to its dependent packages, its transitive dependents or its coupling. A use
/// of a test class from another test class counts both ways. Between packages, which src/main and src/test share, a
/// test class adds no dependency at all.
///
/// It is built once per run, as the run input [#INPUT], and then only queried. It holds the PSI classes and packages
/// it found for the whole run (not a snapshot of their data), so a query reads PSI and belongs inside the read action
/// of a computation, in the thread of the run. Not thread-safe. The answers of a query that the graphs compute
/// (transitive counts, components, levels) are worked out the first time and kept.
public class DependencyMap implements DependencySink {

    private static final Logger LOG = Logger.getInstance(DependencyMap.class);

    /// The dependency map of the run, shared by every metric that declares it (`requiring(DependencyMap.INPUT)`).
    /// It is the expensive input: it visits every Java file of the scope, so the runner computes it before the
    /// traversal ([stau.metro.run.MetricPass#prepare]), in the thread of the run and without read access, and it
    /// may wait for indexing. See [#build(RunContext, Supplier)] for how a failure is handled. If it is asked for
    /// without being declared, it would be built lazily inside a read action, which the assertions of
    /// [SmartReadAction] reject.
    public static final RunInput<DependencyMap> INPUT =
            RunInput.of("dependencyMap", context -> build(context, DependencyMap::new));

    // The node of each class given to the map that is not of Java ([LanguageSupport#dependencyNodeOf])
    private final Map<PsiClass, PsiClass> nodes = new HashMap<>();
    private final Map<PsiClass, Set<PsiClass>> dependencies = new HashMap<>();
    // Named classes by top-level class: a nested class counts as part of its top-level class in the cycles
    private final Map<PsiClass, Set<PsiClass>> classesByTopLevelClass = new HashMap<>();
    // The graphs only keep the successor function and only call it when queried, after construction
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiClass> classComponents = new ComponentGraph<>(this::topLevelSuccessors);
    private final Map<PsiClass, Set<PsiPackage>> packageDependencies = new HashMap<>();
    private final Map<PsiPackage, Set<PsiPackage>> packageToPackageDependencies = new HashMap<>();
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiPackage> packageComponents =
            new ComponentGraph<>(this::calculatePackageToPackageDependencies);

    private final Map<PsiClass, Set<PsiClass>> dependents = new HashMap<>();
    private final Map<PsiClass, Boolean> testClasses = new HashMap<>();
    private final Map<PsiClass, Set<PsiPackage>> packageDependents = new HashMap<>();
    private final Map<PsiPackage, Set<PsiPackage>> packageToPackageDependents = new HashMap<>();
    // The transitive counts are worked out on the components of these graphs, in one pass over them in reverse
    // topological order, so the members of a cycle share one count
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiClass> dependencyComponents = new ComponentGraph<>(this::calculateDependencies);
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiClass> dependentComponents = new ComponentGraph<>(this::calculateDependents);
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiPackage> packageDependentComponents =
            new ComponentGraph<>(this::calculatePackageToPackageDependents);

    /// Builds the dependency map over the scope of the run, whose files the runner has already collected, so this
    /// adds no file scan. It is the computation of [#INPUT], and runs without read access (it must not be called
    /// from inside a read action): it takes a smart-mode read action per Java file, waiting for indexing, and
    /// reports its progress to the indicator of the thread, if there is one. Only the files the main traversal would
    /// visit ([TraversedFiles#isTraversable], with [TraversedFiles#generatedFilesLeftOutByTheScope]) are collected:
    /// each Java file, and each other file that a [LanguageSupport] handles, through that support. Another file is
    /// only read if a support
    /// [may handle][LanguageSupport#mayHandle] its type, so without any support registered, or without the files of
    /// a supported language, no other file is read.
    ///
    /// A file whose collection throws a `RuntimeException` is skipped and the map is kept, with what was collected
    /// of it: the first such failure is logged as an error with its stack trace, the rest at debug level, and one
    /// warning with the count closes the build. A `StackOverflowError` of the file of a language support (whose
    /// compiler can overflow the stack on one huge expression) is handled the same way. A cancellation
    /// (`ControlFlowException`, `CancellationException`) and any other `Error` are not caught: the map is lost,
    /// nothing is kept in the context, and the next metric that declares the input builds it again.
    ///
    /// Package-private so that a test can build its own map with the same pass.
    ///
    /// @param context the context of the run, for its project and scope
    /// @param newMap  creates the empty map to fill
    static DependencyMap build(RunContext context, Supplier<DependencyMap> newMap) {
        final DependencyMap dependencyMap = newMap.get();
        final FileCollector collector = new FileCollector(dependencyMap, context);
        try {
            context.getScope().accept(collector);
            // the generated sources, which the scope does not list, when the settings include them
            for (VirtualFile generated : SmartReadAction.compute(context.getProject(),
                    () -> TraversedFiles.generatedFilesLeftOutByTheScope(context.getScope()))) {
                collector.process(generated);
            }
        } finally {
            collector.warnIfSeveralFailures();
        }
        return dependencyMap;
    }

    /// Collects each Java file of the scope, and each file of a [LanguageSupport], into the map, one smart-mode read
    /// action per file, and counts the files that fail.
    private static final class FileCollector implements Processor<VirtualFile> {

        private final DependencyMap dependencyMap;
        private final Project project;
        private final PsiManager psiManager;
        private final ProgressIndicator progressIndicator = ProgressManager.getInstance().getProgressIndicator();
        private final int allFilesCount;
        private int visited = 0;
        private int failures = 0;
        private final Set<VirtualFile> collected = new HashSet<>();

        FileCollector(DependencyMap dependencyMap, RunContext context) {
            this.dependencyMap = dependencyMap;
            this.project = context.getProject();
            this.psiManager = PsiManager.getInstance(project);
            this.allFilesCount = context.getScope().getFileCount();
        }

        @Override
        public boolean process(VirtualFile virtualFile) {
            if (!collected.add(virtualFile)) {
                return true; // a generated source that the scope listed too
            }
            if (progressIndicator != null) {
                progressIndicator.setText(
                        MetroBundle.message("building.dependency.structure.progress.string",
                                virtualFile.getName()));
                progressIndicator.setFraction(Math.min(1.0, (double) visited / (double) allFilesCount));
            }
            visited++;
            if (virtualFile.getFileType() == JavaFileType.INSTANCE) {
                SmartReadAction.run(project, () -> collect(virtualFile));
            } else if (anySupportMayHandle(virtualFile)) {
                SmartReadAction.run(project, () -> collectInLanguage(virtualFile));
            }
            return true;
        }

        // by the type of the file, before any read action: a project without the files of a language pays nothing
        private static boolean anySupportMayHandle(VirtualFile virtualFile) {
            for (final LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
                if (support.mayHandle(virtualFile)) {
                    return true;
                }
            }
            return false;
        }

        // A file of a language support, with the same rules as a Java file
        private void collectInLanguage(VirtualFile virtualFile) {
            final PsiFile file = psiManager.findFile(virtualFile);
            if (file == null || !TraversedFiles.isTraversable(file)) {
                return;
            }
            final LanguageSupport support = LanguageSupport.forFile(file);
            if (support == null || !support.mayHandle(virtualFile)) {
                return;
            }
            try {
                support.collectDependencies(file, dependencyMap);
            } catch (RuntimeException e) {
                if (e instanceof ControlFlowException || e instanceof CancellationException) {
                    throw e;
                }
                logFailure(virtualFile, e);
            } catch (StackOverflowError e) {
                // the compiler of a language can overflow the stack on one file (an expression of thousands of
                // operands): that file is lost, the map is kept
                logFailure(virtualFile, e);
            }
        }

        private void collect(VirtualFile virtualFile) {
            final PsiFile file = psiManager.findFile(virtualFile);
            // the same files as the main traversal, which AnalysisScope filters with ProblemHighlightFilter: Java
            // files outside the Java source roots (a resource root, for example) are not analysed
            if (!(file instanceof PsiJavaFile) || !TraversedFiles.isTraversable(file)) {
                return;
            }
            try {
                dependencyMap.collect(file);
            } catch (RuntimeException e) {
                if (e instanceof ControlFlowException || e instanceof CancellationException) {
                    throw e;
                }
                logFailure(virtualFile, e);
            }
        }

        private void logFailure(VirtualFile virtualFile, Throwable e) {
            final String message = "Dependency map failed on " + virtualFile.getPath();
            // the first failure has its stack trace in the error; the rest only go to debug
            if (++failures == 1) {
                LOG.error(message, e);
            } else {
                LOG.debug(message, e);
            }
        }

        private void warnIfSeveralFailures() {
            if (failures > 1) {
                LOG.warn("Dependency map failed on " + failures
                        + " files; only the first failure was logged with its stack trace");
            }
        }
    }

    public Set<PsiClass> calculateDependents(PsiClass aClass) {
        return targetsOf(dependents, aClass);
    }

    public Set<PsiPackage> calculatePackageDependents(PsiClass aClass) {
        return targetsOf(packageDependents, aClass);
    }

    public Set<PsiPackage> calculatePackageToPackageDependents(PsiPackage aPackage) {
        return targetsOf(packageToPackageDependents, aPackage);
    }

    /// Number of other classes that depend on the class, directly or through a chain of dependencies.
    public int calculateTransitiveDependents(PsiClass aClass) {
        return dependentComponents.reachableCount(aClass);
    }

    /// Number of other packages that depend on the package, directly or through a chain of dependencies.
    public int calculateTransitivePackageDependents(PsiPackage aPackage) {
        return packageDependentComponents.reachableCount(aPackage);
    }

    public Set<PsiClass> calculateDependencies(PsiClass aClass) {
        return targetsOf(dependencies, aClass);
    }

    /// Number of other classes the class depends on, directly or through a chain of dependencies.
    public int calculateTransitiveDependencies(PsiClass aClass) {
        return dependencyComponents.reachableCount(aClass);
    }

    private Set<PsiClass> topLevelSuccessors(PsiClass topLevelClass) {
        final Set<PsiClass> members = classesByTopLevelClass.getOrDefault(topLevelClass, Set.of(topLevelClass));
        final Set<PsiClass> successors = new LinkedHashSet<>();
        for (final PsiClass member : members) {
            for (final PsiClass dependency : calculateDependencies(member)) {
                successors.add(topLevelOf(dependency));
            }
        }
        successors.remove(topLevelClass);
        return successors;
    }

    private static PsiClass topLevelOf(PsiClass aClass) {
        final PsiClass topLevelClass = PsiUtil.getTopLevelClass(aClass);
        return (topLevelClass == null) ? aClass : topLevelClass;
    }

    public Set<PsiClass> calculateStronglyConnectedComponents(PsiClass aClass) {
        return classComponents.component(topLevelOf(aClass)).members();
    }

    public int calculateLevelOrder(PsiClass aClass) {
        return classComponents.component(topLevelOf(aClass)).levelOrder();
    }

    public int calculateAdjustedLevelOrder(PsiClass aClass) {
        return classComponents.component(topLevelOf(aClass)).adjustedLevelOrder();
    }

    public Set<PsiPackage> calculatePackageDependencies(PsiClass aClass) {
        return targetsOf(packageDependencies, aClass);
    }

    /// Number of other packages the package depends on, directly or through a chain of dependencies.
    public int calculateTransitivePackageDependencies(PsiPackage aPackage) {
        return packageComponents.reachableCount(aPackage);
    }

    public Set<PsiPackage> calculateStronglyConnectedPackageComponents(PsiPackage aPackage) {
        return packageComponents.component(aPackage).members();
    }

    public int calculatePackageLevelOrder(PsiPackage aPackage) {
        return packageComponents.component(aPackage).levelOrder();
    }

    public int calculatePackageAdjustedLevelOrder(PsiPackage aPackage) {
        return packageComponents.component(aPackage).adjustedLevelOrder();
    }

    public Set<PsiPackage> calculatePackageToPackageDependencies(PsiPackage aPackage) {
        return targetsOf(packageToPackageDependencies, aPackage);
    }

    /// Whether the class is a named class of the files the map was built over (the analysed scope): of its Java files,
    /// or one that a [LanguageSupport] added.
    public boolean isAnalysed(PsiClass aClass) {
        return classesByTopLevelClass.getOrDefault(topLevelOf(aClass), Set.of()).contains(aClass);
    }

    /// Collects the classes and the dependencies of one file (or other element) into the map; [#build(RunContext,
    /// Supplier)] calls it for each file. Reads PSI, so it needs a read action.
    public void collect(PsiElement element) {
        element.accept(new DependencyCollector(this));
    }

    /// Adds the node of the class ([LanguageSupport#dependencyNodeOf]): a class that its language folds into
    /// another is no class of the map of its own.
    @Override
    public void addNamedClass(@NotNull PsiClass aClass) {
        final PsiClass node = nodeOf(aClass);
        classesByTopLevelClass.computeIfAbsent(topLevelOf(node), k -> new HashSet<>()).add(node);
    }

    /// The single definition of what a use is: a class that is not compiled or unnamed (anonymous, local or declared
    /// inside one of those: [ClassTraits#isUnnamed]), and whose node is not that of the dependent
    /// ([LanguageSupport#dependencyNodeOf]). The dependency is between the nodes. For a Java class `equals` is
    /// identity, as the check had been.
    @Override
    public void addUse(@NotNull PsiClass dependent, @NotNull PsiClass used) {
        if (ClassTraits.isCompiled(used) || ClassTraits.isUnnamed(used)) {
            return;
        }
        final PsiClass dependentNode = nodeOf(dependent);
        final PsiClass usedNode = nodeOf(used);
        if (usedNode.equals(dependentNode)) {
            return;
        }
        addDependency(dependentNode, usedNode);
    }

    // A Java class is its own node; any other asks the support of the file of its navigation element, once
    private PsiClass nodeOf(PsiClass aClass) {
        if (aClass.getLanguage().isKindOf(JavaLanguage.INSTANCE)) {
            return aClass;
        }
        return nodes.computeIfAbsent(aClass, DependencyMap::computeNodeOf);
    }

    private static PsiClass computeNodeOf(PsiClass aClass) {
        final PsiFile file = aClass.getNavigationElement().getContainingFile();
        final LanguageSupport support = (file == null) ? null : LanguageSupport.forFile(file);
        return (support == null) ? aClass : support.dependencyNodeOf(aClass);
    }

    private void addDependency(@NotNull PsiClass dependent, @NotNull PsiClass dependency) {
        final PsiPackage dependentPackage = ElementLocation.packageOf(dependent);
        final PsiPackage dependencyPackage = ElementLocation.packageOf(dependency);
        final boolean dependentIsTest = isTest(dependent);
        final boolean dependencyIsTest = isTest(dependency);

        // every class keeps its own dependencies, a test class included
        add(dependent, dependency, dependencies);
        if (dependencyPackage != null) {
            add(dependent, dependencyPackage, packageDependencies);
        }

        // a use from test code is no dependent of production code: a well tested class is not more coupled
        if (dependentIsTest && !dependencyIsTest) {
            return;
        }
        add(dependency, dependent, dependents);
        if (dependentPackage != null) {
            add(dependency, dependentPackage, packageDependents);
        }

        if (dependentPackage == null || dependencyPackage == null || dependentPackage.equals(dependencyPackage)) {
            return;
        }
        // src/main and src/test share packages: as in Ca and Ce, a test class adds no package to package dependency
        if (dependentIsTest || dependencyIsTest) {
            return;
        }
        add(dependentPackage, dependencyPackage, packageToPackageDependencies);
        add(dependencyPackage, dependentPackage, packageToPackageDependents);
    }

    // Whether the class is test code, looked up in the project index once per class
    private boolean isTest(PsiClass aClass) {
        return testClasses.computeIfAbsent(aClass, TestSources::isTest);
    }

    private static <K, V> void add(K k, V v, Map<K, Set<V>> map) {
        map.computeIfAbsent(k, x -> new HashSet<>()).add(v);
    }

    private static <K, V> Set<V> targetsOf(Map<K, Set<V>> m, K key) {
        final Set<V> existing = m.get(key);
        return (existing == null) ? Collections.emptySet() : Collections.unmodifiableSet(existing);
    }
}
