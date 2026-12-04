package stau.metro.metrics.kotlin;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.analysis.api.projectStructure.KaModule;
import org.jetbrains.kotlin.analysis.api.projectStructure.KaModuleProvider;
import org.jetbrains.kotlin.idea.KotlinFileType;
import org.jetbrains.kotlin.platform.jvm.JvmPlatformKt;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtImportDirective;
import stau.metro.core.DependencySink;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.RowContribution;

import java.util.ArrayList;
import java.util.List;

/// The Kotlin of the JVM: a `KtFile` that is not a script and whose platform is the JVM. Code of another platform
/// (common, JS, native) has no rows, since every platform of a multiplatform project has its own `actual class C`
/// with the same key. Two files of the JVM may still declare the same key (the same file in two modules, or in two
/// JVM source sets of a multiplatform project): the run gives each declaration a row of its own, qualified with its
/// module and, when that is not enough, its source root ([stau.metro.run.RowKeys]).
public final class KotlinLanguageSupport implements LanguageSupport {

    /// A file of the Kotlin file type: any other file is no `KtFile`.
    @Override
    public boolean mayHandle(@NotNull VirtualFile file) {
        return file.getFileType() == KotlinFileType.INSTANCE;
    }

    @Override
    public boolean handles(@NotNull PsiFile file) {
        return file instanceof KtFile ktFile && !ktFile.isScript()
                && isJvm(ktFile);
    }

    /// Whether the Analysis API puts the file in a module of the JVM platform: the target platform of its `KaModule`.
    private static boolean isJvm(@NotNull KtFile file) {
        final KaModule module = KaModuleProvider.Companion.getModule(file.getProject(), file, null);
        return JvmPlatformKt.isJvm(module.getTargetPlatform());
    }

    @Override
    public @Nullable LanguageMeasure measure(@NotNull Metric metric) {
        return KotlinComputations.measure(metric);
    }

    @Override
    public @Nullable RowContribution rowContribution(@NotNull Metric metric) {
        return KotlinContributions.contribution(metric.getId());
    }

    @Override
    public void collectDependencies(@NotNull PsiFile file, @NotNull DependencySink sink) {
        KotlinDependencyCollector.collect((KtFile) file, sink);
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

    /// Whether somebody wrote the method, for a method that Java sees of a class of a Kotlin source file
    /// ([KotlinMembers#isWritten]).
    @Override
    public @Nullable Boolean isWritten(@NotNull PsiMethod method) {
        return KotlinMembers.isWritten(method);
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
