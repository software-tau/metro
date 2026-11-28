package stau.metro.metrics.psi;

import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.jps.model.java.JavaModuleSourceRootTypes;

/// Whether an element or a file is test or production code, by where the project index places its file:
///
/// - test: under a test source root or a test resource root;
/// - production: under any other source or resource root;
/// - test code and production code: the same, but leaving out the resource roots.
///
/// A file outside every source root (in the content only, or without a virtual file) is neither. They read the
/// project index, so they run inside a read action.
public final class TestSources {

    private TestSources() {
    }

    public static boolean isTest(PsiFile file) {
        return isTest(virtualFileOf(file), file);
    }

    public static boolean isProduction(PsiElement element) {
        return isProduction(virtualFileOf(element), element);
    }

    public static boolean isProduction(PsiFile file) {
        return isProduction(virtualFileOf(file), file);
    }

    public static boolean isTest(PsiElement element) {
        return isTest(virtualFileOf(element), element);
    }

    public static boolean isProductionCode(PsiFile file) {
        final VirtualFile virtualFile = virtualFileOf(file);
        return isProduction(virtualFile, file) && !isResource(virtualFile, file);
    }

    public static boolean isTestCode(PsiFile file) {
        final VirtualFile virtualFile = virtualFileOf(file);
        return isTest(virtualFile, file) && !isResource(virtualFile, file);
    }

    private static boolean isTest(VirtualFile virtualFile, PsiElement element) {
        return virtualFile != null && index(element).isInTestSourceContent(virtualFile);
    }

    private static boolean isProduction(VirtualFile virtualFile, PsiElement element) {
        if (virtualFile == null) {
            return false;
        }
        final ProjectFileIndex index = index(element);
        return index.isInSourceContent(virtualFile) && !index.isInTestSourceContent(virtualFile);
    }

    private static boolean isResource(VirtualFile virtualFile, PsiElement element) {
        return index(element).isUnderSourceRootOfType(virtualFile, JavaModuleSourceRootTypes.RESOURCES);
    }

    private static ProjectFileIndex index(PsiElement element) {
        return ProjectFileIndex.getInstance(element.getProject());
    }

    // The virtual file of the element's file; a light element (a Kotlin light class) is judged by the file of its
    // navigation element
    private static VirtualFile virtualFileOf(PsiElement element) {
        final VirtualFile virtualFile = virtualFileOf(element.getContainingFile());
        if (virtualFile != null) {
            return virtualFile;
        }
        final PsiElement navigationElement = element.getNavigationElement();
        return navigationElement == element ? null : virtualFileOf(navigationElement.getContainingFile());
    }

    private static VirtualFile virtualFileOf(PsiFile file) {
        return file == null ? null : file.getOriginalFile().getVirtualFile();
    }
}
