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
import com.intellij.psi.impl.light.LightElement;
import com.intellij.psi.util.PsiUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.DependencySink;
import stau.metro.core.LanguageSupport;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.i18n.MetroBundle;
import stau.metro.metrics.dependency.DependencyCycles.ClassUse;
import stau.metro.metrics.dependency.DependencyCycles.Dependency;
import stau.metro.metrics.dependency.DependencyCycles.Group;
import stau.metro.metrics.dependency.DependencyCycles.Node;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.ElementLocation;
import stau.metro.metrics.psi.TestSources;
import stau.metro.run.SmartReadAction;
import stau.metro.run.TraversedFiles;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Function;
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
/// test class adds no dependency at all. The map also keeps the dependents with the uses from test code that those
/// rules leave out ([#calculateDependentsWithTests], [#calculateTransitiveDependentsWithTests]), for the variants of
/// the metrics that count tests.
///
/// It is built once per run, as the run input [#INPUT], and then only queried. It holds the PSI classes and packages
/// it found for the whole run (not a snapshot of their data), so a query reads PSI and belongs inside the read action
/// of a computation, in the thread of the run. Not thread-safe. The answers of a query that the graphs compute
/// (transitive counts, components, levels) are worked out the first time and kept. While it is built, the package and
/// the test condition of each class are looked up once and kept for the build, and a pair of classes that is already
/// registered is left out before any look up: the same pair is met once per reference.
///
/// While the build collects a file, what the file adds is kept apart and enters the map only once the file has been
/// collected: a write action may interrupt the read action of the file, which then collects it again, and the
/// classes of the interrupted attempt may be of PSI that the write changed. What the attempt looked up of a class
/// is kept apart in the same way.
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
    // The files of each file class, which can be several (a multifile class of Kotlin); any other class has one
    private final Map<PsiClass, Set<VirtualFile>> filesOfFileClasses = new HashMap<>();
    // The graphs only keep the successor function and only call it when queried, after construction
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiClass> classComponents = new ComponentGraph<>(this::topLevelSuccessors);
    private final Map<PsiClass, Set<PsiPackage>> packageDependencies = new HashMap<>();
    private final Map<PsiPackage, Set<PsiPackage>> packageToPackageDependencies = new HashMap<>();
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiPackage> packageComponents =
            new ComponentGraph<>(this::calculatePackageToPackageDependencies, packageToPackageDependencies::keySet);

    private final Map<PsiClass, Set<PsiClass>> dependents = new HashMap<>();
    // The dependents of the class with the uses from test code of production code that `dependents` leaves out
    private final Map<PsiClass, Set<PsiClass>> dependentsWithTests = new HashMap<>();
    // What the project index says of each class (its package and whether it is test code), asked once per class for
    // the whole run: a dependency is registered once per pair of classes, but met once per reference
    private final Map<PsiClass, ClassFacts> classFacts = new HashMap<>();
    private final Map<PsiClass, Set<PsiPackage>> packageDependents = new HashMap<>();
    private final Map<PsiPackage, Set<PsiPackage>> packageToPackageDependents = new HashMap<>();
    // While the build collects a file, what that file adds, made once it has been collected; otherwise null, and
    // an insertion is made at once
    private FileAttempt attempt = null;
    // The transitive counts are worked out on the components of these graphs, in one pass over them in reverse
    // topological order, so the members of a cycle share one count. Each graph gets the keys of the map it follows,
    // every element with a successor, so that it holds the set of reachable elements of a component only while a
    // component that depends on it still needs it
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiClass> dependencyComponents = new ComponentGraph<>(this::calculateDependencies,
            dependencies::keySet);
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiClass> dependentComponents = new ComponentGraph<>(this::calculateDependents,
            dependents::keySet);
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiClass> dependentWithTestsComponents =
            new ComponentGraph<>(this::calculateDependentsWithTests, dependentsWithTests::keySet);
    @SuppressWarnings("this-escape")
    private final ComponentGraph<PsiPackage> packageDependentComponents =
            new ComponentGraph<>(this::calculatePackageToPackageDependents, packageToPackageDependents::keySet);

    /// Builds the dependency map over the files that the run visits ([RunContext#getTraversedFiles], listed once per
    /// run), so this adds no file scan. It is the computation of [#INPUT], and runs without read access (it must not be called
    /// from inside a read action): it takes a smart-mode read action per Java file, waiting for indexing, and
    /// reports its progress to the indicator of the thread, if there is one. Of those files:
    /// each Java file, and each other file that a [LanguageSupport] handles, through that support. Another file is
    /// only read if a support
    /// [may handle][LanguageSupport#mayHandle] its type, so without any support registered, or without the files of
    /// a supported language, no other file is read.
    ///
    /// A write action may interrupt the read action of a file: the file is then collected again, in a new read action,
    /// and only the attempt that completes adds to the map, at its end, in a non-cancelable section.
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
            for (VirtualFile virtualFile : context.getTraversedFiles()) {
                collector.process(virtualFile);
            }
        } finally {
            dependencyMap.attempt = null;
            collector.warnIfSeveralFailures();
        }
        return dependencyMap;
    }

    /// Collects each Java file of the run, and each file of a [LanguageSupport], into the map, one smart-mode read
    /// action per file, and counts the files that fail.
    private static final class FileCollector {

        private final DependencyMap dependencyMap;
        private final Project project;
        private final PsiManager psiManager;
        private final ProgressIndicator progressIndicator = ProgressManager.getInstance().getProgressIndicator();
        private int failures = 0;

        FileCollector(DependencyMap dependencyMap, RunContext context) {
            this.dependencyMap = dependencyMap;
            this.project = context.getProject();
            this.psiManager = PsiManager.getInstance(project);
        }

        void process(VirtualFile virtualFile) {
            if (progressIndicator != null) {
                progressIndicator.setText(
                        MetroBundle.message("building.dependency.structure.progress.string",
                                virtualFile.getName()));
            }
            if (virtualFile.getFileType() == JavaFileType.INSTANCE) {
                SmartReadAction.run(project, () -> collectFile(virtualFile, false, () -> collect(virtualFile)));
            } else if (anySupportMayHandle(virtualFile)) {
                SmartReadAction.run(project,
                        () -> collectFile(virtualFile, true, () -> collectInLanguage(virtualFile)));
            }
        }

        // One attempt at a file, in its read action: the insertions wait until the attempt completes and are then made
        // in a section that no write action interrupts, with the failure of the file logged there, so that an attempt
        // that a write interrupts adds nothing and logs nothing. A failed file keeps what was collected before the
        // failure. The compiler of a language can overflow the stack on one file (an expression of thousands of
        // operands): for the file of a language support that is a failure of the file, and the map is kept.
        private void collectFile(VirtualFile virtualFile, boolean inLanguage, Runnable collection) {
            final FileAttempt fileAttempt = dependencyMap.beginFile(virtualFile);
            Throwable failure = null;
            try {
                collection.run();
            } catch (RuntimeException | StackOverflowError e) {
                if (e instanceof ControlFlowException || e instanceof CancellationException
                        || (e instanceof StackOverflowError && !inLanguage)) {
                    throw e;
                }
                // a failure while the read action is being cancelled is most likely the cancellation
                ProgressManager.checkCanceled();
                failure = e;
            }
            final Throwable fileFailure = failure;
            ProgressManager.getInstance().executeNonCancelableSection(() -> {
                dependencyMap.endFile(fileAttempt);
                if (fileFailure != null) {
                    logFailure(virtualFile, fileFailure);
                }
            });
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
            support.collectDependencies(file, dependencyMap);
        }

        private void collect(VirtualFile virtualFile) {
            final PsiFile file = psiManager.findFile(virtualFile);
            // the same files as the main traversal, which AnalysisScope filters with ProblemHighlightFilter: Java
            // files outside the Java source roots (a resource root, for example) are not analysed
            if (!(file instanceof PsiJavaFile) || !TraversedFiles.isTraversable(file)) {
                return;
            }
            dependencyMap.collect(file);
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

    // The state of one attempt at a file: its insertions, and what it found out, kept apart like the insertions
    private static final class FileAttempt {
        final VirtualFile file;
        final List<Runnable> insertions = new ArrayList<>();
        final Map<PsiClass, ClassFacts> facts = new HashMap<>();
        final Map<PsiClass, Set<PsiClass>> dependencies = new HashMap<>();

        FileAttempt(VirtualFile file) {
            this.file = file;
        }
    }

    // What the project index says of a class: the package of its file (`null` for none) and whether it is test code
    record ClassFacts(PsiPackage aPackage, boolean isTest) {
    }

    private FileAttempt beginFile(VirtualFile file) {
        attempt = new FileAttempt(file);
        return attempt;
    }

    // Makes the insertions of the attempt, which has completed, and keeps what it found out of the classes
    private void endFile(FileAttempt completed) {
        attempt = null;
        completed.insertions.forEach(Runnable::run);
        classFacts.putAll(completed.facts);
    }

    public Set<PsiClass> calculateDependents(PsiClass aClass) {
        return targetsOf(dependents, aClass);
    }

    /// The classes that depend on the class, those of test code included: [#calculateDependents] without the rule that
    /// a test class is no dependent of production code.
    public Set<PsiClass> calculateDependentsWithTests(PsiClass aClass) {
        return targetsOf(dependentsWithTests, aClass);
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

    /// Number of other classes that depend on the class, directly or through a chain of dependencies, test classes
    /// included: [#calculateTransitiveDependents] over [#calculateDependentsWithTests].
    public int calculateTransitiveDependentsWithTests(PsiClass aClass) {
        return dependentWithTestsComponents.reachableCount(aClass);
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

    static PsiClass topLevelOf(PsiClass aClass) {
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

    /// The dependency cycles of the map, to keep them once the run ends: they hold no PSI. Reads PSI, so it needs a read
    /// action, and the map must not change any more.
    ///
    /// @param ofClasses  whether to have those of the classes; the groups have the members that
    ///                   [#calculateStronglyConnectedComponents] gives
    /// @param ofPackages whether to have those of the packages, as [#calculateStronglyConnectedPackageComponents]
    public @NotNull DependencyCycles cycles(boolean ofClasses, boolean ofPackages) {
        final Map<PsiClass, Node> nodes = new HashMap<>();
        final List<Group> classes = !ofClasses ? List.of() : groups(classesByTopLevelClass.keySet(), classComponents,
                this::topLevelSuccessors, aClass -> nodes.computeIfAbsent(aClass, this::classNode), null);
        final List<Group> packages = !ofPackages ? List.of() : groups(packageToPackageDependencies.keySet(),
                packageComponents, this::calculatePackageToPackageDependencies,
                aPackage -> new Node(aPackage.getQualifiedName(), List.of()), usesBetweenPackages(nodes));
        return new DependencyCycles(classes, packages);
    }

    /// What each class of the analysed files is coupled to, to keep it once the run ends: it holds no PSI. To be called as
    /// [#cycles].
    public @NotNull DependencyCouplings couplings() {
        final Map<PsiClass, Node> nodes = new HashMap<>();
        final List<DependencyCouplings.Dependencies> couplings = new ArrayList<>();
        for (final Set<PsiClass> classes : classesByTopLevelClass.values()) {
            for (final PsiClass aClass : classes) {
                ProgressManager.checkCanceled();
                couplings.add(new DependencyCouplings.Dependencies(nodes.computeIfAbsent(aClass, this::classNode),
                        nodesOf(calculateDependencies(aClass), nodes), nodesOf(calculateDependents(aClass), nodes),
                        nodesOf(calculateDependentsWithTests(aClass), nodes)));
            }
        }
        return new DependencyCouplings(couplings);
    }

    private List<Node> nodesOf(Set<PsiClass> classes, Map<PsiClass, Node> nodes) {
        return classes.stream().map(aClass -> nodes.computeIfAbsent(aClass, this::classNode)).toList();
    }

    // The groups of more than one element, with the dependencies between the elements of each
    private static <T> List<Group> groups(Set<T> elements, ComponentGraph<T> graph, Function<T, Set<T>> successors,
                                          Function<T, Node> nodeOf,
                                          @Nullable Map<T, Map<T, Set<ClassUse>>> uses) {
        final Set<T> seen = new HashSet<>();
        final List<Group> groups = new ArrayList<>();
        for (final T element : elements) {
            ProgressManager.checkCanceled();
            final Set<T> members = graph.component(element).members();
            if (members.size() < 2 || !seen.add(element)) {
                continue;
            }
            seen.addAll(members);
            final Map<T, Node> nodes = new HashMap<>();
            members.forEach(member -> nodes.put(member, nodeOf.apply(member)));
            final List<Dependency> dependencies = new ArrayList<>();
            for (final T member : members) {
                for (final T successor : successors.apply(member)) {
                    if (nodes.containsKey(successor)) {
                        dependencies.add(new Dependency(nodes.get(member), nodes.get(successor), uses == null ? null
                                : List.copyOf(uses.get(member).get(successor))));
                    }
                }
            }
            groups.add(new Group(nodes.values(), dependencies));
        }
        return groups;
    }

    // The uses of a class of another package that make a package depend on another of its group, by top-level class
    private Map<PsiPackage, Map<PsiPackage, Set<ClassUse>>> usesBetweenPackages(Map<PsiClass, Node> nodes) {
        final Map<PsiPackage, Map<PsiPackage, Set<ClassUse>>> uses = new HashMap<>();
        for (final Map.Entry<PsiClass, Set<PsiClass>> entry : dependencies.entrySet()) {
            ProgressManager.checkCanceled();
            final PsiPackage from = classFacts.get(entry.getKey()).aPackage();
            if (from == null || packageComponents.component(from).members().size() < 2) {
                continue;
            }
            for (final PsiClass dependency : entry.getValue()) {
                final PsiPackage to = classFacts.get(dependency).aPackage();
                if (isBetweenPackages(classFacts.get(entry.getKey()), classFacts.get(dependency))
                        && packageComponents.component(from).members().contains(to)) {
                    uses.computeIfAbsent(from, key -> new HashMap<>()).computeIfAbsent(to, key -> new HashSet<>())
                            .add(new ClassUse(nodes.computeIfAbsent(topLevelOf(entry.getKey()), this::classNode),
                                    nodes.computeIfAbsent(topLevelOf(dependency), this::classNode)));
                }
            }
        }
        return uses;
    }

    // A dependency between classes of two packages that is one between the packages. src/main and src/test share
    // packages: as in Ca and Ce, a test class adds no package to package dependency
    private static boolean isBetweenPackages(ClassFacts dependent, ClassFacts dependency) {
        return dependent.aPackage() != null && dependency.aPackage() != null
                && !dependent.aPackage().equals(dependency.aPackage()) && !dependent.isTest() && !dependency.isTest();
    }

    private Node classNode(PsiClass aClass) {
        final PsiFile file = aClass.getNavigationElement().getContainingFile();
        final Set<VirtualFile> files = file == null || file.getVirtualFile() == null ? Set.of()
                : filesOfFileClasses.getOrDefault(aClass, Set.of(file.getVirtualFile()));
        return new Node(nameOf(aClass), files);
    }

    /// How a class of the map is named out of it.
    static @NotNull String nameOf(@NotNull PsiClass aClass) {
        final String name = aClass.getQualifiedName();
        return name == null ? String.valueOf(aClass.getName()) : name;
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
        final PsiClass topLevelClass = topLevelOf(node);
        insert(() -> add(topLevelClass, node, classesByTopLevelClass));
        if (attempt != null && node.getNavigationElement() instanceof PsiFile) {
            final VirtualFile file = attempt.file;
            insert(() -> add(node, file, filesOfFileClasses));
        }
    }

    /// The single definition of what a use is: a class that is not compiled or unnamed (anonymous, local or declared
    /// inside one of those: [ClassTraits#isUnnamed]) nor the class of arrays, which the platform makes up, as if it had
    /// source code, for `array.length` and `array.clone()`, and whose node is not that of the dependent
    /// ([LanguageSupport#dependencyNodeOf]). The dependency is between the nodes. A class that nobody wrote counts as
    /// the class that it is generated in. For a Java class `equals` is identity, as the check had been.
    @Override
    public void addUse(@NotNull PsiClass dependent, @NotNull PsiClass used, @NotNull PsiElement place) {
        final PsiClass written = writtenClassOf(used);
        if (ClassTraits.isCompiled(written) || ClassTraits.isUnnamed(written) || PsiUtil.isArrayClass(written)) {
            return;
        }
        final PsiClass dependentNode = nodeOf(dependent);
        final PsiClass usedNode = nodeOf(written);
        if (usedNode.equals(dependentNode)) {
            return;
        }
        addDependency(dependentNode, usedNode, place);
    }

    // The class itself, or, for a class of Java that nobody wrote and so has no row (the builder that Lombok
    // generates), the class that it is generated in
    private static PsiClass writtenClassOf(PsiClass aClass) {
        PsiClass written = aClass;
        while (written instanceof LightElement && written.getLanguage().isKindOf(JavaLanguage.INSTANCE)
                && written.getContainingClass() != null) {
            written = written.getContainingClass();
        }
        return written;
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

    // Works out, reading PSI, what the dependency adds to the maps, and adds it. What a pair adds depends on the
    // two classes alone, so a pair that is already registered, by an earlier reference of this file or by a file
    // collected before, adds nothing and is left before any look up.
    //
    // Not private so that who looks for the places of a dependency gets those of the uses that count, and no other
    void addDependency(@NotNull PsiClass dependent, @NotNull PsiClass dependency, @NotNull PsiElement place) {
        if (isRegistered(dependent, dependency)) {
            return;
        }
        if (attempt != null) {
            add(dependent, dependency, attempt.dependencies);
        }
        final ClassFacts dependentFacts = factsOf(dependent);
        final ClassFacts dependencyFacts = factsOf(dependency);
        final PsiPackage dependentPackage = dependentFacts.aPackage();
        final PsiPackage dependencyPackage = dependencyFacts.aPackage();
        final boolean dependentIsTest = dependentFacts.isTest();
        final boolean dependencyIsTest = dependencyFacts.isTest();
        // a use from test code is no dependent of production code: a well tested class is not more coupled
        final boolean isDependent = !dependentIsTest || dependencyIsTest;
        final boolean betweenPackages = isBetweenPackages(dependentFacts, dependencyFacts);
        insert(() -> {
            // every class keeps its own dependencies, a test class included
            add(dependent, dependency, dependencies);
            if (dependencyPackage != null) {
                add(dependent, dependencyPackage, packageDependencies);
            }
            add(dependency, dependent, dependentsWithTests);
            if (!isDependent) {
                return;
            }
            add(dependency, dependent, dependents);
            if (dependentPackage != null) {
                add(dependency, dependentPackage, packageDependents);
            }
            if (betweenPackages) {
                add(dependentPackage, dependencyPackage, packageToPackageDependencies);
                add(dependencyPackage, dependentPackage, packageToPackageDependents);
            }
        });
    }

    // At once, or once the file that the build is collecting has been collected
    private void insert(Runnable insertion) {
        if (attempt == null) {
            insertion.run();
        } else {
            attempt.insertions.add(insertion);
        }
    }

    private boolean isRegistered(PsiClass dependent, PsiClass dependency) {
        return contains(dependencies, dependent, dependency)
                || (attempt != null && contains(attempt.dependencies, dependent, dependency));
    }

    private static boolean contains(Map<PsiClass, Set<PsiClass>> map, PsiClass dependent, PsiClass dependency) {
        final Set<PsiClass> existing = map.get(dependent);
        return existing != null && existing.contains(dependency);
    }

    // The facts of the class, looked up once per class: in the files of the run the same classes are met again and
    // again. What an attempt at a file finds out is kept with the attempt, so that an attempt that a write action
    // interrupts keeps nothing of PSI that the write may have changed.
    private ClassFacts factsOf(PsiClass aClass) {
        final ClassFacts known = classFacts.get(aClass);
        if (known != null) {
            return known;
        }
        if (attempt != null) {
            final ClassFacts found = attempt.facts.get(aClass);
            if (found != null) {
                return found;
            }
        }
        final ClassFacts looked = lookUpFacts(aClass);
        (attempt == null ? classFacts : attempt.facts).put(aClass, looked);
        return looked;
    }

    // Reads the project index. Apart so that a test can count the look ups.
    ClassFacts lookUpFacts(PsiClass aClass) {
        return new ClassFacts(ElementLocation.packageOf(aClass), TestSources.isTest(aClass));
    }

    private static <K, V> void add(K k, V v, Map<K, Set<V>> map) {
        map.computeIfAbsent(k, x -> new HashSet<>()).add(v);
    }

    private static <K, V> Set<V> targetsOf(Map<K, Set<V>> m, K key) {
        final Set<V> existing = m.get(key);
        return (existing == null) ? Collections.emptySet() : Collections.unmodifiableSet(existing);
    }
}
