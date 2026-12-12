package stau.metro.projectview;

import com.intellij.ide.projectView.PresentationData;
import com.intellij.ide.projectView.ProjectViewNode;
import com.intellij.ide.projectView.ProjectViewNodeDecorator;
import com.intellij.openapi.project.Project;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.util.ui.NamedColorUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.StauMetroConfig;
import stau.metro.thresholds.Severity;

/// Marks the nodes of the Project view that have hot spots in the last run ([HotSpotMarks]), with the option on: after
/// the name, how many there are, in the colour of an error when one of them is in error and grey otherwise. The
/// Project view calls it for every node it shows, in any thread: it only looks the node up in the marks worked out
/// beforehand ([Marks#of]). Registered in `plugin.xml`.
public final class HotSpotDecorator implements ProjectViewNodeDecorator {

    @Override
    public void decorate(@NotNull ProjectViewNode<?> node, @NotNull PresentationData data) {
        final Project project = node.getProject();
        if (project == null || project.isDisposed() || !StauMetroConfig.getInstance().isMarkHotSpotsInProjectView()) {
            return;
        }
        // Not created before the first run marked: until then nothing is
        final HotSpotMarks service = project.getServiceIfCreated(HotSpotMarks.class);
        final Marks.Mark mark = service == null ? null : service.getMarks().of(node);
        if (mark == null) {
            return;
        }
        if (data.getColoredText().isEmpty()) {
            // Once a fragment is added the name is shown only as a fragment too
            final String name = data.getPresentableText();
            if (name == null || name.isEmpty()) {
                return;
            }
            data.addText(name, SimpleTextAttributes.REGULAR_ATTRIBUTES);
        }
        data.addText(" " + MetroBundle.message("projectview.hot.spots", mark.hotSpots()), attributes(mark.severity()));
    }

    private static @NotNull SimpleTextAttributes attributes(@NotNull Severity severity) {
        return severity == Severity.ERROR
                ? new SimpleTextAttributes(SimpleTextAttributes.STYLE_PLAIN, NamedColorUtil.getErrorForeground())
                : SimpleTextAttributes.GRAYED_ATTRIBUTES;
    }
}
