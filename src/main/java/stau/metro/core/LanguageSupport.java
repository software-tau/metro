package stau.metro.core;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassOwner;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReference;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.SearchScope;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/// What a language other than Java gives a run. Implementations are registered at `stau.metro.languageSupport`.
///
/// A file that a support handles gets its method, class and interface values from the [LanguageMeasure]s of that
/// support, not from [MethodMeasure] and [ClassMeasure], which see Java only; and, for a package, module or project
/// metric with a [RowContribution] of that support, adds to its rows through the contribution. Without any support
/// registered (the optional language plugin is missing) the run is the same as with Java alone.
///
/// Called on the thread of the run, inside its read action.
public interface LanguageSupport {

    ExtensionPointName<LanguageSupport> EXTENSION_POINT_NAME =
            ExtensionPointName.create("stau.metro.languageSupport");

    /// The support that handles the file; `null` for a `PsiJavaFile`, without asking any support.
    static @Nullable LanguageSupport forFile(@NotNull PsiFile file) {
        if (file instanceof PsiJavaFile) {
            return null;
        }
        for (final LanguageSupport support : EXTENSION_POINT_NAME.getExtensionList()) {
            if (support.handles(file)) {
                return support;
            }
        }
        return null;
    }

    /// Whether this support may measure the file, judged by its type without reading it: `false` only for a file that
    /// [#handles] would reject. Asked while the dependency map is built, before any read action, so that a file of no
    /// supported language (an XML file, a properties file...) costs nothing; `true` by default.
    default boolean mayHandle(@NotNull VirtualFile file) {
        return true;
    }

    /// Whether this support measures the file; reads its PSI.
    boolean handles(@NotNull PsiFile file);

    /// A new computation of a method, class or interface metric for this language, for one run; `null` if the
    /// metric is not covered.
    @Nullable LanguageMeasure measure(@NotNull Metric metric);

    /// The key that the computations of this support ([#measure]) file the value of each element of the file under, for
    /// a level of methods, classes or interfaces; none by default. An element can have a key in two levels, such as a
    /// class whose initialization is measured as a method. Called inside a read action, for a file that this support
    /// handles.
    default @NotNull Map<PsiElement, String> rowKeys(@NotNull PsiFile file, @NotNull MetricLevel level) {
        return Map.of();
    }

    /// Tells the collector what adds up to the value of the metric for an element that has a row of this language
    /// ([#rowKeys]), by the walk of the computation that a run does ([#measure]). Called inside a read action, off the
    /// EDT.
    ///
    /// @return the value, which is the sum of the amounts told; `null` (the default) if the element has no value for the
    ///         metric, or its value is not told in parts
    default @Nullable Integer collectParts(@NotNull Metric metric, @NotNull PsiElement element,
                                           @NotNull PartCollector parts) {
        return null;
    }

    /// The groups of linked methods that `class.lcom` counts for an element that has a class row of this language, found
    /// by the walk that counts them. Called inside a read action, off the EDT.
    ///
    /// @return as many as the value says; `null` (the default) if the element has no value for the metric
    default @Nullable List<MethodGroup> methodGroups(@NotNull PsiElement element) {
        return null;
    }

    /// What `class.rfc` counts for an element that has a class row of this language, found by the walk that counts it.
    /// Called inside a read action, off the EDT.
    ///
    /// @return `null` (the default) if the element has no value for the metric
    default @Nullable ClassResponse response(@NotNull PsiElement element) {
        return null;
    }

    /// What the files of this language add to the rows of a package, module or project metric, for one run;
    /// `null` if the metric has no contribution, so that its accumulator visits the file as any other.
    @Nullable RowContribution rowContribution(@NotNull Metric metric);

    /// Puts the classes of the file and what they use into the dependency map; nothing by default. Called while the
    /// map is built, inside the read action of the file, for a file that this support handles and that the main
    /// traversal would visit.
    default void collectDependencies(@NotNull PsiFile file, @NotNull DependencySink sink) {
    }

    /// The node of the dependency graph that a class of a file of this support is part of: the class itself by
    /// default, or the class that the language folds it into (a Kotlin companion object is part of the class that
    /// declares it). The dependency map applies it to every class that it is given, from a file of any language, so
    /// that a use of the class is a use of its node and the two are no dependency of each other. Asked only for a
    /// source class whose navigation element is in a file that this support handles.
    default @NotNull PsiClass dependencyNodeOf(@NotNull PsiClass aClass) {
        return aClass;
    }

    /// The classes of the file in the dependency graph, as `PsiClass`: those that [#collectDependencies] adds,
    /// before the map folds them into their nodes ([#dependencyNodeOf]); none by default.
    default @NotNull List<PsiClass> graphClasses(@NotNull PsiFile file) {
        return List.of();
    }

    /// The classes of the file without a qualified name, as `PsiClass`: those that this language has for the anonymous
    /// and local classes of Java, and the classes declared inside them; none by default. They are not in the dependency
    /// graph ([#graphClasses]). Called inside a read action, for a file that this support handles.
    default @NotNull List<PsiClass> unnamedClasses(@NotNull PsiFile file) {
        return List.of();
    }

    /// For one of the [#unnamedClasses] of this language: the classes and interfaces that it extends, directly or not,
    /// of any language, as `PsiClass`; none by default. The view that Java has of the class may leave out some.
    default @NotNull List<PsiClass> superclassesOf(@NotNull PsiClass unnamed) {
        return List.of();
    }

    /// For a method that Java sees of one of the [#unnamedClasses] of this language: the declarations that it overrides
    /// directly, of any language, when the view that Java has of its class may leave out some supertype; none by default,
    /// and when `PsiMethod#findSuperMethods` gives them all.
    default @NotNull List<PsiElement> unseenSuperMethods(@NotNull PsiMethod method) {
        return List.of();
    }

    /// For a class that Java sees of a class of a source file of this language: its members that override methods of
    /// its supertypes without Java telling it, because their signatures are not the same for Java or it does not see
    /// the member; none by default. Asked only of a class that is not physical.
    default @NotNull List<UnseenOverride> unseenOverrides(@NotNull PsiClass aClass) {
        return List.of();
    }

    /// A member of a class that overrides methods without Java telling it ([#unseenOverrides]).
    ///
    /// @param method     the method that Java sees of the member, of the class or of the superclass that it is
    ///                   inherited from; `null` if Java does not see it
    /// @param isAbstract whether the member is abstract
    /// @param overridden the methods that it overrides directly, as Java sees them, also those that Java can tell
    record UnseenOverride(@Nullable PsiMethod method, boolean isAbstract, @NotNull List<PsiMethod> overridden) {
    }

    /// Whether the element is the declaration of a class of this language, whatever the metrics that give it a row: a
    /// class has rows for the metrics of its level and, in a language whose classes have initialization code, also for
    /// the metrics of a method (the `<init>` row of a Kotlin class is the class itself). A `PsiClass` by default.
    default boolean isClassDeclaration(@NotNull PsiElement element) {
        return element instanceof PsiClass;
    }

    /// Whether the element names a declaration without using it, as an import of the language does. Asked of
    /// every registered support for a reference from any file, from the threads of a search; `false` by default.
    default boolean namesWithoutUsing(@NotNull PsiElement element) {
        return false;
    }

    /// Hands over the calls of a method (a `PsiMethod`, or its declaration in this language) that code of this language
    /// writes in the scope and the searches of the platform do not give, such as those of a constructor with the name
    /// of a type alias; none by default. Called inside a read action, off the EDT; the processor can be called from
    /// several threads, and it may get a call that those searches gave.
    default void processMissedCalls(@NotNull PsiElement method, @NotNull GlobalSearchScope scope,
                                    @NotNull Processor<? super PsiReference> processor) {
    }

    /// For a method that Java sees of a class of this language, of a source file or of a library: whether somebody
    /// wrote it (`true`) or the language adds it to the class (`false`); `null` (the default) for a method of any other
    /// class. Asked only of a method that is not physical.
    default @Nullable Boolean isWritten(@NotNull PsiMethod method) {
        return null;
    }

    /// For a class that Java sees of a source file of this language: its methods that Java does not see (a Kotlin
    /// function with a value class in its signature) or sees as private when they are not (a constructor with one),
    /// those that somebody wrote ([#isWritten]) and the accessors of its properties ([#isPropertyAccessor]); none by
    /// default. Each one is a light method with the modifiers of its declaration, which is its navigation element, and
    /// with what it overrides. The factors of MOOD count them. Asked only of a class that is not physical.
    default @NotNull List<PsiMethod> hiddenMethods(@NotNull PsiClass aClass) {
        return List.of();
    }

    /// How many of the [#hiddenMethods] that somebody wrote in its supertypes a class of a source file of this language
    /// inherits; none by default. Asked only of a class that is not physical.
    default int countHiddenInherited(@NotNull PsiClass aClass) {
        return 0;
    }

    /// For a method of a class of a source file of this language, that Java sees or not ([#hiddenMethods]): whether it
    /// is the accessor, written or not, of a property that the class declares; `false` by default. Asked only of a
    /// method that is not physical.
    default boolean isPropertyAccessor(@NotNull PsiMethod method) {
        return false;
    }

    /// Whether a method that Java sees as abstract has a body in this language: one of an interface of a library whose
    /// compiler left the bodies out of the interface; `false` by default. Asked only of a method that is not physical.
    default boolean hasUnseenBody(@NotNull PsiMethod method) {
        return false;
    }

    /// For a class that Java sees of a source file of this language: whether it is declared `sealed`, which its Java
    /// view may not show (a Kotlin `sealed` class or interface); `null` (the default) for a class of any other
    /// language.
    default @Nullable Boolean isSealed(@NotNull PsiClass aClass) {
        return null;
    }

    /// The attributes of a class of this language that Java sees, each as the member that carries its visibility:
    /// its getter, which may be one of the [#hiddenMethods], or its field if it has no getter; `null` (the default) for
    /// a class of any other language.
    default @Nullable List<PsiMember> attributes(@NotNull PsiClass aClass) {
        return null;
    }

    /// Whether Java sees the classes of a file that this support handles, so that they are in the dependency graph
    /// ([#graphClasses]) and the computations that Java does on the classes of the graph take them; `true` by
    /// default. A file without them (a Kotlin script, a Kotlin file of a platform other than the JVM) still gets its
    /// rows and contributions from the support, but the accumulators with a Java visitor leave it out
    /// ([stau.metro.metrics.VisitingAccumulator]), and so does the dependency map.
    default boolean hasJavaView(@NotNull PsiFile file) {
        return true;
    }

    /// Whether a file that this support handles declares a class, for `project.packages`, which counts the packages
    /// that hold one; by default, whether Java sees a class in it. A support whose files may have no Java view
    /// ([#hasJavaView]) answers for those from their own tree, so that they count as the same file of the JVM would.
    default boolean declaresClasses(@NotNull PsiFile file) {
        return file instanceof PsiClassOwner owner && owner.getClasses().length > 0;
    }

    /// A note for the help of the metric about the files of this language, as trusted HTML of the help bundle in the
    /// language of the plugin; `null` (the default) if there is nothing to say. The help shows it in its Kotlin part,
    /// which it has only while a support is registered.
    default @Nullable String helpNote(@NotNull Metric metric) {
        return null;
    }

    /// The files of the search scope that this support measures although the IDE does not analyse them in batch
    /// ([com.intellij.codeInsight.daemon.ProblemHighlightFilter], which `AnalysisScope` follows), for the main
    /// traversal to add them: Kotlin scripts without a script configuration, say. Only listed: [#measuresUnanalysed]
    /// says which are measured. None by default. Called inside a read action.
    default @NotNull Collection<VirtualFile> unanalysedFiles(@NotNull Project project, @NotNull SearchScope scope) {
        return List.of();
    }

    /// Whether this support measures the file although the IDE does not analyse it in batch; `false` by default.
    default boolean measuresUnanalysed(@NotNull PsiFile file) {
        return false;
    }
}
