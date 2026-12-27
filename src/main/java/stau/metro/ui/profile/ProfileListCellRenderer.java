package stau.metro.ui.profile;

import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetricHelpBundle;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;

import javax.swing.*;

/// A profile in a list: a prebuilt one as the question it answers followed by its name (or as its name and "(built-in)"
/// when it has no question), an IDE one as its name and "(IDE)", a project one as its name and "(project)": an IDE
/// profile and a project profile of the same name are told apart.
public class ProfileListCellRenderer extends ColoredListCellRenderer<MetricsProfile> {

    private final boolean questionWhenClosed;

    public ProfileListCellRenderer() {
        this(true);
    }

    /// @param questionWhenClosed whether a closed combo box shows the question of a prebuilt profile too, as its list
    ///                           does; one without room for both shows only the name, which the files and the results use
    public ProfileListCellRenderer(boolean questionWhenClosed) {
        this.questionWhenClosed = questionWhenClosed;
    }

    /// The name of a profile followed by "(IDE)" or "(project)", for a title: an IDE profile and a project profile can
    /// have the same name. A prebuilt one is only its name.
    public static @Nls String nameAndKind(@NotNull final MetricsProfile profile) {
        return profile.isPrebuilt() ? profile.getName() : profile.getName() + " " + kind(profile);
    }

    private static @Nls String kind(final MetricsProfile profile) {
        return MetroBundle.message(profile.isProjectProfile() ? "profile.kind.project" : "profile.kind.ide");
    }

    @Override
    protected void customizeCellRenderer(@NotNull final JList<? extends MetricsProfile> list,
                                         @Nullable final MetricsProfile profile, final int index,
                                         final boolean selected, final boolean hasFocus) {
        if (profile == null) {
            return;
        }
        if (profile.isPrebuilt() && index < 0 && !questionWhenClosed) {
            append(profile.getName());
        } else if (profile.isPrebuilt()) {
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
            append("  " + kind(profile), SimpleTextAttributes.GRAYED_ATTRIBUTES);
        }
    }
}
