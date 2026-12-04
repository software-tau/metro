package stau.metro.run;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiUtilCore;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// Where the element of a row is declared: its file, and the module and the source root of that file. Two elements
/// recorded under the same key are the same row when they come from the same file; from different files, they are two
/// elements with the same name (a class in two modules, or in the main and the test sources of one module), and
/// [MetricsResult] gives each a key qualified with the parts of its origin that tell them apart ([RowKeys]).
///
/// Only text is kept, no PSI or virtual file, so that a result does not hold on to them.
///
/// @param file       the URL of the file, which identifies the origin
/// @param module     the name of the module of the file, or `null` if it belongs to none
/// @param sourceRoot the source root of the file as shown: its path from the content root of its module, or its name
///                   when it is that content root; `null` if the file is in no source root
/// @param path       the file as shown: its path from its source root, or its whole path when it is in none
public record RowOrigin(@NotNull String file, @Nullable String module, @Nullable String sourceRoot,
                        @NotNull String path) {

    /// The origin of an element of the project, read in a read action.
    ///
    /// @return `null` if the element has no file (it is then filed with the row that already holds its key)
    public static @Nullable RowOrigin of(@NotNull PsiElement element) {
        VirtualFile file = PsiUtilCore.getVirtualFile(element);
        if (file == null) {
            final PsiElement navigation = element.getNavigationElement();
            if (navigation != null && navigation != element) {
                file = PsiUtilCore.getVirtualFile(navigation);
            }
        }
        return file == null ? null : of(element.getProject(), file);
    }

    /// The origin of a file of the project, read in a read action.
    public static @NotNull RowOrigin of(@NotNull Project project, @NotNull VirtualFile file) {
        final ProjectFileIndex index = ProjectFileIndex.getInstance(project);
        final Module module = index.getModuleForFile(file);
        final VirtualFile root = index.getSourceRootForFile(file);
        final String path = root == null ? null : VfsUtilCore.getRelativePath(file, root);
        return new RowOrigin(file.getUrl(), module == null ? null : module.getName(),
                root == null ? null : shownRoot(index, root),
                path == null || path.isEmpty() ? file.getPresentableUrl() : path);
    }

    private static @NotNull String shownRoot(ProjectFileIndex index, VirtualFile root) {
        final VirtualFile contentRoot = index.getContentRootForFile(root);
        final String path = contentRoot == null ? null : VfsUtilCore.getRelativePath(root, contentRoot);
        return path == null || path.isEmpty() ? root.getName() : path;
    }
}
