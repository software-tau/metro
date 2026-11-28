package stau.metro.ui.help;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.core.Metric;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;

/// The full explanation of a metric, in a window that does not block the IDE.
public final class ExplanationDialog extends DialogWrapper {

    @NonNls
    private static final String DIMENSION_KEY = "StauMetro.ExplanationDialog";

    private final JEditorPane description = new JEditorPane();

    public ExplanationDialog(final Project project) {
        super(project, false);
        setModal(false);
        setTitle(MetroBundle.message("ui.explanation.dialog-title"));
        init();
    }

    /// Shows the explanation of the metric, with its name as the title.
    public void show(final Metric metric) {
        HelpPane.loadDescription(metric, description);
        setTitle(metric.getDisplayName());
        show();
    }

    @Override
    @NonNls
    protected String getDimensionServiceKey() {
        return DIMENSION_KEY;
    }

    @NotNull
    @Override
    public Action[] createActions() {
        return new Action[]{getOKAction()};
    }

    @Override
    @Nullable
    protected JComponent createCenterPanel() {
        HelpPane.configure(description);
        description.addHyperlinkListener(new DescriptionHyperlinkListener());
        final JScrollPane scroll = ScrollPaneFactory.createScrollPane(description);
        scroll.setPreferredSize(JBUI.size(520, 400));
        return scroll;
    }

    @TestOnly
    JEditorPane descriptionPane() {
        return description;
    }
}
