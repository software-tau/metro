package stau.metro.ui.charts;

import com.intellij.ide.util.PsiNavigationSupport;
import com.intellij.openapi.application.ReadAction;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.util.OpenSourceUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// Opens the code of an element of the map in the editor.
final class CodeNavigation {

    private CodeNavigation() {
    }

    /// Opens the element at its position in the editor and gives it the focus.
    ///
    /// @return false when there is no pointer, or it no longer finds its element or a place to open it at
    static boolean open(@Nullable SmartPsiElementPointer<?> pointer) {
        final Navigatable target = pointer == null ? null : ReadAction.computeBlocking(() -> positionOf(pointer));
        if (target == null || !target.canNavigate()) {
            return false;
        }
        OpenSourceUtil.navigate(true, target);
        return true;
    }

    /// Called in a read action. A PSI element reads its file when it navigates, so it is given as its position in the
    /// file, as the results table does.
    private static @Nullable Navigatable positionOf(@NotNull SmartPsiElementPointer<?> pointer) {
        final PsiElement element = pointer.getElement();
        if (element == null) {
            return null;
        }
        final Navigatable position = PsiNavigationSupport.getInstance().getDescriptor(element);
        return position != null ? position : element instanceof Navigatable navigatable ? navigatable : null;
    }
}
