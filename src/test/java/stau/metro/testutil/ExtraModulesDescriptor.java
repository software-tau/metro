package stau.metro.testutil;

import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;

/// A light project with the test module (`main`) plus other modules, each with its own source root
/// `temp:///<name>_src`: the `dependent` one, which the test module depends on, and the `standalone` ones, which
/// nothing depends on.
///
/// A light project is reused only when the descriptors are equal, and this one, like the platform's, is equal only to
/// itself: a test class keeps its own instance in a static field, so each configuration has its own project.
public final class ExtraModulesDescriptor extends LightJavaCodeInsightFixtureTestCase.ProjectDescriptor {

    private final String dependent;
    private final String[] standalone;

    public ExtraModulesDescriptor(String dependent, String... standalone) {
        super(LanguageLevel.JDK_21);
        this.dependent = dependent;
        this.standalone = standalone;
    }

    @Override
    public void setUpProject(@NotNull Project project, @NotNull SetupHandler handler) throws Exception {
        super.setUpProject(project, handler);
        WriteAction.run(() -> {
            final Module lib = addModule(project, dependent);
            ModuleRootModificationUtil.addDependency(
                    ModuleManager.getInstance(project).findModuleByName(TEST_MODULE_NAME), lib);
            for (String name : standalone) {
                addModule(project, name);
            }
        });
    }

    private Module addModule(Project project, String name) {
        final Module module = createModule(project, FileUtil.getTempDirectory() + "/" + name + ".iml");
        // The tests that use this descriptor rely on the source root being named <name>_src
        createContentEntry(module, createSourceRoot(module, name + "_src"));
        return module;
    }

    /// Deletes what the test left under the roots: the temporary directory fixture only cleans `temp:///src`.
    public static void deleteChildren(Object requestor, VirtualFile... roots) throws IOException {
        WriteAction.runAndWait(() -> {
            for (VirtualFile root : roots) {
                for (VirtualFile child : root.getChildren()) {
                    child.delete(requestor);
                }
            }
        });
    }
}
