package stau.metro.metrics.psi;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.psi.*;
import com.intellij.psi.impl.file.PsiPackageImpl;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/// Where an element lies: the file type, package and module of the file that holds it. They read PSI, so they run
/// inside a read action.
///
/// The package of a file that holds code (a Java or Kotlin file) is the one it declares; the package of any other
/// file is that of its directory, but only inside a Java source root: a file under a resource root, outside the
/// source roots or a `module-info.java` belongs to no package. Neither does a synthetic element that lies in no file of
/// the project, such as the class of arrays (`_Dummy_.__Array__`, what `array.length` and `array.clone()` resolve
/// to); a light element (a Kotlin light class) lies in the file of its navigation element.
public final class ElementLocation {

    private ElementLocation() {
    }

    /// The file type of the element's file; `null` for no element, or one without a file.
    @Nullable
    public static FileType fileTypeOf(@Nullable PsiElement element) {
        final PsiFile file = element == null ? null : element.getContainingFile();
        return file == null ? null : file.getFileType();
    }

    /// The qualified name of the element's package; empty for the default package or no package.
    @NotNull
    public static String packageNameOf(PsiElement element) {
        final PsiFile file = element.getContainingFile();
        if (file instanceof PsiClassOwner owner && !isModuleDescriptor(file)) {
            return owner.getPackageName();
        }
        final PsiPackage aPackage = packageOf(element);
        return aPackage == null ? "" : aPackage.getQualifiedName();
    }

    /// The package of the element and its ancestors, innermost first, without the default package; just the default
    /// package for an element in it, and none for an element without a package.
    public static PsiPackage[] packageAndParentsOf(PsiElement element) {
        final PsiPackage aPackage = packageOf(element);
        if (aPackage == null) {
            return PsiPackage.EMPTY_ARRAY;
        }
        final List<PsiPackage> packages = new ArrayList<>();
        packages.add(aPackage);
        // by name, since a declared package that matches no directory may have ancestors that match none either
        String name = aPackage.getQualifiedName();
        for (int dot = name.lastIndexOf('.'); dot > 0; dot = name.lastIndexOf('.')) {
            name = name.substring(0, dot);
            packages.add(packageNamed(aPackage.getManager(), name));
        }
        return packages.toArray(PsiPackage.EMPTY_ARRAY);
    }

    /// The module of the element's file; `null` for no element, or one outside every module.
    @Nullable
    public static Module moduleOf(@Nullable PsiElement element) {
        return element == null ? null : ModuleUtilCore.findModuleForPsiElement(element);
    }

    /// The name of the element's module; empty for an element outside every module.
    public static String moduleNameOf(PsiElement element) {
        final Module module = moduleOf(element);
        return module == null ? "" : module.getName();
    }

    /// The package of the element's file (see the class comment); `null` when it belongs to none.
    @Nullable
    public static PsiPackage packageOf(PsiElement element) {
        final PsiFile file = projectFileOf(element);
        if (file == null || isModuleDescriptor(file)) {
            return null;
        }
        if (file instanceof PsiClassOwner owner) {
            return packageNamed(file.getManager(), owner.getPackageName());
        }
        final PsiDirectory directory = file.getContainingDirectory();
        return directory == null ? null : JavaDirectoryService.getInstance().getPackageInSources(directory);
    }

    // The package of that name; when no directory has it (a file may declare a package other than the one of its
    // directory) a package that holds just what is declared in it
    private static PsiPackage packageNamed(PsiManager manager, String name) {
        final PsiPackage found = JavaPsiFacade.getInstance(manager.getProject()).findPackage(name);
        return found != null ? found : new PsiPackageImpl(manager, name);
    }

    // The file of the element if it has a virtual file, else the one of its navigation element; null for an element
    // in no such file
    private static @Nullable PsiFile projectFileOf(PsiElement element) {
        final PsiFile file = element.getContainingFile();
        if (file == null || hasVirtualFile(file)) {
            return file;
        }
        final PsiElement navigationElement = element.getNavigationElement();
        final PsiFile navigationFile = navigationElement == element ? null : navigationElement.getContainingFile();
        return navigationFile != null && hasVirtualFile(navigationFile) ? navigationFile : null;
    }

    private static boolean hasVirtualFile(PsiFile file) {
        return file.getOriginalFile().getVirtualFile() != null;
    }

    private static boolean isModuleDescriptor(PsiFile file) {
        return file instanceof PsiJavaFile javaFile && javaFile.getModuleDeclaration() != null;
    }
}
