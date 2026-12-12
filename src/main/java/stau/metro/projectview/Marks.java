package stau.metro.projectview;

import com.intellij.ide.projectView.ProjectViewNode;
import com.intellij.ide.projectView.impl.nodes.PackageElement;
import com.intellij.ide.util.treeView.AbstractTreeNode;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiDirectoryContainer;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiUtilCore;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.thresholds.Severity;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/// What the Project view marks: for each file, folder, package and module, how many hot spots are in it or beneath it
/// and the worst of their severities ([HotSpotPlaces#marks] works it out). Immutable, so the Project view reads it
/// from any thread, and each node is looked up in a map, without PSI.
final class Marks {

    /// Nothing marked.
    static final Marks NONE = new Marks(Map.of(), Map.of(), Map.of(), Map.of());

    /// The mark of a node: how many hot spots are in it or beneath it, and the worst severity among them.
    ///
    /// @param severity [Severity#WARNING] or [Severity#ERROR]
    record Mark(@NotNull Severity severity, int hotSpots) {

        @NotNull Mark plus(@NotNull Mark other) {
            return new Mark(severity.compareTo(other.severity) >= 0 ? severity : other.severity,
                    hotSpots + other.hotSpots);
        }
    }

    /// A package within one module: the package node of the Packages view when it shows the modules.
    record PackageInModule(@NotNull String module, @NotNull String name) {
    }

    // Files and folders by their virtual file, packages by their qualified name over all modules and within each
    // module, modules by their name
    private final Map<VirtualFile, Mark> files;
    private final Map<String, Mark> packages;
    private final Map<PackageInModule, Mark> packagesInModules;
    private final Map<String, Mark> modules;

    private Marks(@NotNull Map<VirtualFile, Mark> files, @NotNull Map<String, Mark> packages,
                  @NotNull Map<PackageInModule, Mark> packagesInModules, @NotNull Map<String, Mark> modules) {
        this.files = files;
        this.packages = packages;
        this.packagesInModules = packagesInModules;
        this.modules = modules;
    }

    boolean isEmpty() {
        return files.isEmpty() && packages.isEmpty() && modules.isEmpty();
    }

    /// The mark of a file or folder; `null` if nothing is marked in it.
    @Nullable Mark ofFile(@NotNull VirtualFile file) {
        return files.get(file);
    }

    /// The mark of a package over all modules, by its qualified name; `null` if nothing is marked in it.
    @Nullable Mark ofPackage(@NotNull String name) {
        return packages.get(name);
    }

    /// The mark of a package within a module; `null` if nothing is marked in it there.
    @Nullable Mark ofPackage(@NotNull String module, @NotNull String name) {
        return packagesInModules.get(new PackageInModule(module, name));
    }

    /// The mark of a module, by its name; `null` if nothing is marked in it.
    @Nullable Mark ofModule(@NotNull String name) {
        return modules.get(name);
    }

    /// The mark of a node of the Project view, from what the node holds: a module, a package of the Packages view
    /// (within its module when the view shows the modules; never one of a library), a folder, a file, or the element
    /// shown in place of its file (the class of a Java file with one class, or a Kotlin class named like its file,
    /// which is a child of its folder). An element inside a file node, or inside another element, is not marked: it
    /// would get the mark of its whole file.
    ///
    /// @return `null` if the node is none of these, or nothing is marked in it
    @Nullable Mark of(@NotNull ProjectViewNode<?> node) {
        if (isEmpty()) {
            return null;
        }
        final Object value = node.getValue();
        if (value instanceof Module module) {
            return modules.get(module.getName());
        }
        if (value instanceof PackageElement element) {
            if (element.isLibraryElement()) {
                return null;
            }
            final String name = element.getPackage().getQualifiedName();
            final Module module = element.getModule();
            return module == null ? packages.get(name) : ofPackage(module.getName(), name);
        }
        if (value instanceof PsiDirectory directory) {
            return files.get(directory.getVirtualFile());
        }
        if (value instanceof PsiFile || value instanceof PsiElement && standsForItsFile(node)) {
            // The node of a Kotlin class gives no file of its own: the file of the element it holds, then
            final VirtualFile file = node.getVirtualFile() != null ? node.getVirtualFile()
                    : PsiUtilCore.getVirtualFile((PsiElement) value);
            return file == null ? null : files.get(file);
        }
        return null;
    }

    // An element shown in place of its file is a child of a folder, a package or a module, not of a file or an element
    private static boolean standsForItsFile(@NotNull ProjectViewNode<?> node) {
        final AbstractTreeNode<?> parent = node.getParent();
        if (parent == null) {
            return false;
        }
        final Object parentValue = parent.getValue();
        return !(parentValue instanceof PsiElement)
                || parentValue instanceof PsiDirectory || parentValue instanceof PsiDirectoryContainer;
    }

    /// Adds up the marks of the hot spots, each in every node it is in.
    static final class Builder {

        private final Map<VirtualFile, Mark> files = new HashMap<>();
        private final Map<String, Mark> packages = new HashMap<>();
        private final Map<PackageInModule, Mark> packagesInModules = new HashMap<>();
        private final Map<String, Mark> modules = new HashMap<>();

        /// Counts one hot spot of the severity in each of the nodes given, which hold no node twice.
        void add(@NotNull Severity severity, @NotNull Collection<VirtualFile> inFiles,
                 @NotNull Collection<String> inPackages, @NotNull Collection<PackageInModule> inPackagesOfModules,
                 @NotNull Collection<String> inModules) {
            final Mark mark = new Mark(severity, 1);
            inFiles.forEach(file -> files.merge(file, mark, Mark::plus));
            inPackages.forEach(name -> packages.merge(name, mark, Mark::plus));
            inPackagesOfModules.forEach(name -> packagesInModules.merge(name, mark, Mark::plus));
            inModules.forEach(name -> modules.merge(name, mark, Mark::plus));
        }

        @NotNull Marks build() {
            return files.isEmpty() && packages.isEmpty() && modules.isEmpty() ? NONE
                    : new Marks(Map.copyOf(files), Map.copyOf(packages), Map.copyOf(packagesInModules),
                    Map.copyOf(modules));
        }
    }
}
