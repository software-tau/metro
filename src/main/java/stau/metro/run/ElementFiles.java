package stau.metro.run;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.util.PsiUtilCore;
import org.jetbrains.annotations.Nullable;

/// The file of the element of a row.
public final class ElementFiles {

    private ElementFiles() {
    }

    /// The file an element is declared in: from its pointer, or from the element when it has no file of its own, as a
    /// light class that stands for Kotlin code. In a read action.
    ///
    /// @param pointer what a run keeps of the element ([MetricsResult#getElementPointerForMeasuredObject]), null for
    ///                none
    /// @return null for an element without a file, or that is no longer there
    public static @Nullable VirtualFile fileOf(@Nullable SmartPsiElementPointer<?> pointer) {
        if (pointer == null) {
            return null;
        }
        final VirtualFile file = pointer.getVirtualFile();
        if (file != null) {
            return file;
        }
        final PsiElement element = pointer.getElement();
        if (element == null) {
            return null;
        }
        final VirtualFile own = PsiUtilCore.getVirtualFile(element);
        return own != null ? own : PsiUtilCore.getVirtualFile(element.getNavigationElement());
    }
}
