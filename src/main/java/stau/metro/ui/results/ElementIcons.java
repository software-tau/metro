package stau.metro.ui.results;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleType;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.util.IconUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsResult;

import javax.swing.*;
import java.util.HashMap;
import java.util.Map;

/**
 * The icon of each measured object of some results. It reads the file of the element, so it is worked out once
 * instead of at every paint; elements without an icon are remembered too.
 */
final class ElementIcons {

    private final MetricsResult results;
    private final MetricLevel level;
    private final Map<String, Icon> icons = new HashMap<>();

    ElementIcons(@NotNull MetricsResult results, @NotNull MetricLevel level) {
        this.results = results;
        this.level = level;
    }

    @Nullable Icon of(@NotNull String measuredObject) {
        if (!icons.containsKey(measuredObject)) {
            icons.put(measuredObject, compute(measuredObject));
        }
        return icons.get(measuredObject);
    }

    private @Nullable Icon compute(String measuredObject) {
        final SmartPsiElementPointer<?> pointer = results.getElementPointerForMeasuredObject(measuredObject);
        if (pointer != null) {
            if (level == MetricLevel.PACKAGE) {
                return AllIcons.Nodes.Package;
            }
            // A light icon from the file type, without restoring the element: the full icon of a PSI element may
            // need the indexes
            final VirtualFile file = ReadAction.computeBlocking(pointer::getVirtualFile);
            final Icon icon = file == null ? null : file.getFileType().getIcon();
            return icon != null ? icon : IconUtil.getEmptyIcon(true);
        }
        final Object original = results.getOriginalForMeasuredObject(measuredObject);
        if (original instanceof FileType fileType) {
            return fileType.getIcon();
        } else if (original instanceof Module module) {
            // A module removed since the run is not asked its type, though that does not fail in 2026.2 or 2026.3
            return module.isDisposed() ? AllIcons.Nodes.Module : ModuleType.get(module).getIcon();
        }
        return null;
    }
}
