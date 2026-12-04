package stau.metro.ui.profile;

import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;

import javax.swing.*;

/// A profile in a list: a prebuilt one as the question it answers followed by its name (or as its name and "(system)" when
/// it has no question), an IDE one as its name and "(IDE)", a project one as its name and "(project)": an IDE profile and
/// a project profile of the same name are told apart.
public class ProfileListCellRenderer extends ColoredListCellRenderer<MetricsProfile> {

    @Override
    protected void customizeCellRenderer(@NotNull final JList<? extends MetricsProfile> list,
                                         @Nullable final MetricsProfile profile, final int index,
                                         final boolean selected, final boolean hasFocus) {
        if (profile == null) {
            return;
        }
        if (profile.isPrebuilt()) {
            final String question = MetricHelpBundle.find("profile." + profile.getPrebuiltId() + ".question");
            if (question == null) {
                append(profile.getName());
                append("  " + MetroBundle.message("profile.kind.system"), SimpleTextAttributes.GRAYED_ATTRIBUTES);
            } else {
                append(question);
                append("  " + profile.getName(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
            }
        } else {
            append(profile.getName());
            append("  " + MetroBundle.message(profile.isProjectProfile() ? "profile.kind.project" : "profile.kind.ide"),
                    SimpleTextAttributes.GRAYED_ATTRIBUTES);
        }
    }
}
