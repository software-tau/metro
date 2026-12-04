package stau.metro.testutil;

import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.externalSystem.service.project.IdeModifiableModelsProvider;
import com.intellij.openapi.externalSystem.service.project.IdeModifiableModelsProviderImpl;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.projectRoots.ProjectJdkTable;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.CodeInsightTestFixture;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import kotlin.Unit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.analysis.api.platform.modification.UtilsKt;
import org.jetbrains.kotlin.idea.facet.FacetUtilsKt;
import org.jetbrains.kotlin.idea.facet.KotlinFacet;
import org.jetbrains.kotlin.idea.framework.KotlinSdkType;
import org.jetbrains.kotlin.platform.TargetPlatform;
import org.jetbrains.kotlin.platform.js.JsPlatforms;

import java.io.IOException;
import java.io.UncheckedIOException;

/// Gives the Kotlin of a test a platform other than the JVM, in the Kotlin facet of a module, as the import of a Gradle
/// project does. The Analysis API takes the platform of a Kotlin file from its module, which is what the language
/// support of Kotlin asks. A light project outlives the test and takes no new modules: [MetricTestCase] calls [#reset]
/// when the test ends.
public final class KotlinPlatforms {

    /// The name of the module of the JavaScript platform in [#WITH_JS_MODULE].
    private static final String JS_MODULE = "js";

    /// A light project with the test module (of the JVM) and a module of the JavaScript platform, with the source root
    /// `temp:///js_src`: a test that has Kotlin of both platforms adds the file of the JavaScript one with
    /// [#addJsFile]. The tests that use it share one project.
    public static final LightProjectDescriptor WITH_JS_MODULE =
            new LightJavaCodeInsightFixtureTestCase.ProjectDescriptor(LanguageLevel.JDK_21) {
                @Override
                public void setUpProject(@NotNull Project project, @NotNull SetupHandler handler) throws Exception {
                    super.setUpProject(project, handler);
                    WriteAction.run(() -> {
                        final Module js = createModule(project, FileUtil.getTempDirectory() + "/" + JS_MODULE + ".iml");
                        createContentEntry(js, createSourceRoot(js, JS_MODULE + "_src"));
                        declareJs(js);
                        removeKotlinSdks();
                    });
                }
            };

    private KotlinPlatforms() {
    }

    /// The module is of the platform from now on: the Kotlin files in it are Kotlin of that platform.
    public static void declare(@NotNull Module module, @NotNull TargetPlatform platform) {
        final Project project = module.getProject();
        final IdeModifiableModelsProvider models = new IdeModifiableModelsProviderImpl(project);
        FacetUtilsKt.getOrCreateConfiguredFacet(module, models, false, "", false, facet -> {
            FacetUtilsKt.configureFacet(facet, null, platform, models);
            return Unit.INSTANCE;
        });
        WriteAction.runAndWait(models::commit);
        modulesChanged(project);
    }

    /// The module is of the JavaScript platform: its Kotlin is not Kotlin of the JVM.
    public static void declareJs(@NotNull Module module) {
        declare(module, JsPlatforms.INSTANCE.getDefaultJsPlatform());
    }

    /// Adds a Kotlin file to the module of the JavaScript platform of [#WITH_JS_MODULE]; the rest of the Kotlin of the
    /// test stays Kotlin of the JVM.
    public static @NotNull PsiFile addJsFile(@NotNull CodeInsightTestFixture fixture, @NotNull String path,
                                             @NotNull String text) {
        final Project project = fixture.getProject();
        final Module js = ModuleManager.getInstance(project).findModuleByName(JS_MODULE);
        if (js == null) {
            throw new IllegalStateException("The test needs the project descriptor KotlinPlatforms.WITH_JS_MODULE");
        }
        final VirtualFile root = ModuleRootManager.getInstance(js).getSourceRoots()[0];
        return PsiManager.getInstance(project).findFile(VfsTestUtil.createFile(root, path, text));
    }

    /// Takes the Kotlin facet off the module, which is of the JVM again, and what the test put in the module of the
    /// JavaScript platform, and removes the Kotlin SDKs ([#removeKotlinSdks]).
    static void reset(@NotNull Module module) {
        WriteAction.runAndWait(KotlinPlatforms::removeKotlinSdks);
        final Project project = module.getProject();
        if (!module.isDisposed() && KotlinFacet.Companion.get(module) != null) {
            FacetUtilsKt.removeKotlinFacet(module, new IdeModifiableModelsProviderImpl(project), true);
            modulesChanged(project);
        }
        final Module js = ModuleManager.getInstance(project).findModuleByName(JS_MODULE);
        if (js != null) {
            try {
                ExtraModulesDescriptor.deleteChildren(KotlinPlatforms.class,
                        ModuleRootManager.getInstance(js).getSourceRoots());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    // The facet registers a Kotlin SDK in the table, and so does the startup activity of the Kotlin plugin
    // (CreateKotlinSdkActivity) when the project opens, at a time of its own; a light test fails on an SDK it leaves
    private static void removeKotlinSdks() {
        final ProjectJdkTable jdks = ProjectJdkTable.getInstance();
        for (Sdk sdk : jdks.getAllJdks()) {
            if (sdk.getSdkType() instanceof KotlinSdkType) {
                jdks.removeJdk(sdk);
            }
        }
    }

    // The Analysis API keeps the module of a file until it is told that the modules changed
    private static void modulesChanged(Project project) {
        WriteAction.runAndWait(() -> UtilsKt.publishGlobalModuleStateModificationEvent(project));
    }
}
