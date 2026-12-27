package stau.metro.metrics.kotlin;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.FilenameIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.LocalSearchScope;
import com.intellij.psi.search.SearchScope;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.idea.KotlinFileType;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtTypeAlias;
import stau.metro.core.DependencySink;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.PartCollector;
import stau.metro.core.RowContribution;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.settings.RunSettings;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Kotlin: a `KtFile` that is not a script and whose platform is the JVM, and, when the settings ask for them, the
/// scripts and the files of the other platforms of a multiplatform project ([KotlinFiles]). Two files may declare the
/// same key (the same file in two modules, the `expect class C` of `commonMain` and the `actual class C` of `jvmMain`
/// and `iosMain`): the run gives each declaration a row of its own, qualified with its module (the source set, in a
/// project imported from Gradle) and, when that is not enough, its source root ([stau.metro.run.RowKeys]).
///
/// Only the files of the JVM that are not scripts have the classes that Java sees ([#hasJavaView]); the metrics
/// computed on them ([KotlinJavaView]) leave the others out.
public final class KotlinLanguageSupport implements LanguageSupport {

    /// The extension of a Kotlin script.
    private static final String SCRIPT_EXTENSION = "kts";

    /// A file of the Kotlin file type: any other file is no `KtFile`.
    @Override
    public boolean mayHandle(@NotNull VirtualFile file) {
        return file.getFileType() == KotlinFileType.INSTANCE;
    }

    /// A Kotlin file that the run measures ([KotlinFiles#isMeasured]): of the JVM, or a script or a file of another
    /// platform that the settings include.
    @Override
    public boolean handles(@NotNull PsiFile file) {
        return KotlinFiles.isMeasured(file);
    }

    /// The Kotlin computation of the metric; for one that needs the classes that Java sees ([KotlinJavaView#needs]),
    /// only for the files that have them.
    @Override
    public @Nullable LanguageMeasure measure(@NotNull Metric metric) {
        final LanguageMeasure measure = KotlinComputations.measure(metric);
        return measure != null && KotlinJavaView.needs(metric) ? KotlinJavaView.measureWithJavaView(measure) : measure;
    }

    /// The Kotlin contribution of the metric; for one that needs the classes that Java sees ([KotlinJavaView#needs]),
    /// only for the files that have them.
    @Override
    public @Nullable RowContribution rowContribution(@NotNull Metric metric) {
        final RowContribution contribution = KotlinContributions.contribution(metric.getId());
        return contribution != null && KotlinJavaView.needs(metric)
                ? KotlinJavaView.contributionWithJavaView(contribution) : contribution;
    }

    /// The keys of [KotlinKeys], those that every computation uses: the functions, constructors, accessors and `<init>`
    /// rows; the classes and objects, with the file for its file class row; or the interfaces.
    @Override
    public @NotNull Map<PsiElement, String> rowKeys(@NotNull PsiFile file, @NotNull MetricLevel level) {
        final KtFile kotlinFile = (KtFile) file;
        if (level == MetricLevel.METHOD) {
            return new LinkedHashMap<>(KotlinKeys.ofMethods(kotlinFile));
        }
        final Map<PsiElement, String> keys = new LinkedHashMap<>();
        KotlinKeys.ofClasses(kotlinFile).forEach((aClass, key) -> {
            if (level == MetricLevel.CLASS && KotlinComputations.isMeasuredClass(aClass)
                    || level == MetricLevel.INTERFACE && KotlinComputations.isMeasuredInterface(aClass)) {
                keys.put(aClass, key);
            }
        });
        if (level == MetricLevel.CLASS && KotlinRows.hasFileClassRow(kotlinFile)) {
            keys.put(kotlinFile, KotlinKeys.ofFileClass(kotlinFile));
        }
        return keys;
    }

    /// The parts of the metrics that count the decisions, the nesting or the methods of the element ([KotlinParts]).
    @Override
    public @Nullable Integer collectParts(@NotNull Metric metric, @NotNull PsiElement element,
                                          @NotNull PartCollector parts) {
        return KotlinParts.collect(metric, element, parts);
    }

    /// A file without the classes that Java sees has no node, so nothing to collect: its references are not resolved.
    @Override
    public void collectDependencies(@NotNull PsiFile file, @NotNull DependencySink sink) {
        if (KotlinFiles.hasJavaView(file)) {
            KotlinDependencyCollector.collect((KtFile) file, sink);
        }
    }

    /// A Kotlin source file of the JVM ([KotlinFiles#hasJavaView]); not a script nor a file of another platform.
    @Override
    public boolean hasJavaView(@NotNull PsiFile file) {
        return KotlinFiles.hasJavaView(file);
    }

    /// A file of the JVM declares the classes that Java sees in it: its classes, and the class of its top-level
    /// functions and properties. Any other file (a script, a file of another platform) declares them as it would on
    /// the JVM, read from its tree: a declaration that is not a type alias.
    @Override
    public boolean declaresClasses(@NotNull PsiFile file) {
        if (KotlinFiles.hasJavaView(file)) {
            return LanguageSupport.super.declaresClasses(file);
        }
        return file instanceof KtFile kotlinFile
                && kotlinFile.getDeclarations().stream().anyMatch(declaration -> !(declaration instanceof KtTypeAlias));
    }

    /// For a metric that needs the classes that Java sees ([KotlinJavaView#needs]): that it has no value for the
    /// scripts and the files of other platforms.
    @Override
    public @Nullable String helpNote(@NotNull Metric metric) {
        return KotlinJavaView.needs(metric) ? MetricHelpBundle.find("help.kotlin.java-view") : null;
    }

    /// The `.kts` files of the scope, from the index of file names, when the settings measure scripts: those without a
    /// script configuration are not analysed by the IDE.
    @Override
    public @NotNull Collection<VirtualFile> unanalysedFiles(@NotNull Project project, @NotNull SearchScope scope) {
        if (!RunSettings.effective(project).measureKotlinScripts()) {
            return List.of();
        }
        if (scope instanceof GlobalSearchScope global) {
            return FilenameIndex.getAllFilesByExt(project, SCRIPT_EXTENSION, global);
        }
        final List<VirtualFile> files = new ArrayList<>();
        if (scope instanceof LocalSearchScope local) {
            for (final VirtualFile file : local.getVirtualFiles()) {
                if (SCRIPT_EXTENSION.equals(file.getExtension())) {
                    files.add(file);
                }
            }
        }
        return files;
    }

    /// A script that the settings measure ([KotlinFiles#isMeasuredScript]), with a script configuration or not.
    @Override
    public boolean measuresUnanalysed(@NotNull PsiFile file) {
        return file instanceof KtFile ktFile && ktFile.isScript() && KotlinFiles.isMeasuredScript(ktFile);
    }

    /// A class, an object or an object expression, which is the declaration of the `<init>` row of its class too
    /// ([KotlinRows#isInitRow]).
    @Override
    public boolean isClassDeclaration(@NotNull PsiElement element) {
        return element instanceof KtClassOrObject;
    }

    /// A companion object is part of the class that declares it ([KotlinGraph#dependencyNodeOf]).
    @Override
    public @NotNull PsiClass dependencyNodeOf(@NotNull PsiClass aClass) {
        return KotlinGraph.dependencyNodeOf(aClass);
    }

    @Override
    public @NotNull List<PsiClass> graphClasses(@NotNull PsiFile file) {
        return new ArrayList<>(KotlinGraph.nodes((KtFile) file).values());
    }

    /// The object expressions, the local classes and the enum entries with a body, and the classes inside them, of a
    /// file whose classes Java sees ([KotlinGraph#unnamedClasses]).
    @Override
    public @NotNull List<PsiClass> unnamedClasses(@NotNull PsiFile file) {
        return KotlinFiles.hasJavaView(file) ? KotlinGraph.unnamedClasses((KtFile) file) : List.of();
    }

    /// What an object expression, a local class or the body of an enum entry extends ([KotlinGraph#superclassesOf]).
    @Override
    public @NotNull List<PsiClass> superclassesOf(@NotNull PsiClass unnamed) {
        return KotlinGraph.superclassesOf(unnamed);
    }

    /// What a method of an object expression or of a local class overrides ([KotlinHiddenFunctions#unseenSupers]).
    @Override
    public @NotNull List<PsiElement> unseenSuperMethods(@NotNull PsiMethod method) {
        return KotlinHiddenFunctions.unseenSupers(method);
    }

    /// Whether somebody wrote the method, for a method that Java sees of a class of a Kotlin source file
    /// ([KotlinMembers#isWritten]).
    @Override
    public @Nullable Boolean isWritten(@NotNull PsiMethod method) {
        return KotlinMembers.isWritten(method);
    }

    /// Whether a class that Java sees of a Kotlin source file is declared `sealed`, read from its declaration.
    @Override
    public @Nullable Boolean isSealed(@NotNull PsiClass aClass) {
        return aClass.getNavigationElement() instanceof KtClassOrObject kotlin
                ? kotlin.hasModifier(KtTokens.SEALED_KEYWORD) : null;
    }

    /// The attributes of a class of the graph of a Kotlin source file ([KotlinMembers#attributeMembers]).
    @Override
    public @Nullable List<PsiMember> attributes(@NotNull PsiClass aClass) {
        return KotlinMembers.attributeMembers(aClass);
    }

    /// An element inside a Kotlin `import`, which names the declaration and does not call it (decision 6 of the
    /// design). The walk up stops at a declaration, since an import is never inside one, and an element of another
    /// language is not walked at all.
    @Override
    public boolean namesWithoutUsing(@NotNull PsiElement element) {
        return element instanceof KtElement
                && PsiTreeUtil.getParentOfType(element, KtImportDirective.class, false, KtDeclaration.class) != null;
    }
}
