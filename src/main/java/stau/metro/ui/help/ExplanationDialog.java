package stau.metro.ui.help;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CompositeShortcutSet;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.accessibility.ScreenReader;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.core.Metric;
import stau.metro.help.RowContext;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/// The full explanation of a metric, in a window that does not block the IDE. A link of the explanation to another
/// metric shows that one in its place, and Back and Forward go through the ones shown, as in Quick Documentation.
public final class ExplanationDialog extends DialogWrapper {

    @NonNls
    private static final String DIMENSION_KEY = "StauMetro.ExplanationDialog";
    // Taller than wide, to show the first sections whole. No wider: the lines would get too long to read
    private static final int WIDTH = 540;
    private static final int HEIGHT = 560;

    @NonNls
    private static final String TOOLBAR_PLACE = "StauMetro.Explanation";

    private final JEditorPane description = new HelpEditorPane();
    private final PageHistory<Page> history = new PageHistory<>();
    private final HistoryAction back = new HistoryAction(MetroBundle.message("ui.explanation.back-action"),
            MetroBundle.message("ui.explanation.back-hint"), AllIcons.Actions.Back,
            history::canGoBack, () -> load(history.goBack(left())));
    private final HistoryAction forward = new HistoryAction(MetroBundle.message("ui.explanation.forward-action"),
            MetroBundle.message("ui.explanation.forward-hint"), AllIcons.Actions.Forward,
            history::canGoForward, () -> load(history.goForward(left())));
    private ActionToolbar toolbar;
    private Page page;
    // The metrics as the profile of the explanation shown has them; with their reference thresholds until one is shown
    private Function<Metric, MetricInstance> thresholds = MetricInstance::new;

    /// An explanation shown.
    ///
    /// @param place where the reader starts in it: where he left it, when he goes back or forward to it
    private record Page(@NotNull MetricInstance instance, @Nullable RowContext row, @NotNull HelpPane.Place place) {
    }

    public ExplanationDialog(final Project project) {
        super(project, false);
        setModal(false);
        init();
        // In the whole window, whichever of its components has the focus
        back.register(IdeActions.ACTION_GOTO_BACK, "LEFT", getRootPane());
        forward.register(IdeActions.ACTION_GOTO_FORWARD, "RIGHT", getRootPane());
    }

    /// Shows the explanation of a metric, with its name as the title.
    ///
    /// @param instance   the metric as the profile of the results has it: the explanation gives its thresholds in force
    /// @param row        the row the explanation was asked from, whose value it shows; `null` when it was asked from
    ///                   no row, as from the header of a column
    /// @param thresholds gives a metric as that profile has it, for the metrics that the explanation links to
    public void show(@NotNull final MetricInstance instance, @Nullable final RowContext row,
                     @NotNull final Function<Metric, MetricInstance> thresholds) {
        this.thresholds = thresholds;
        load(new Page(instance, row, HelpPane.Place.START));
        show();
    }

    private void load(final Page shown) {
        page = shown;
        HelpPane.loadDescription(shown.instance(), shown.row(), shown.place(), description);
        final String name = shown.instance().getMetric().getDisplayName();
        setTitle(name);
        // The text has the focus as the window opens
        description.getAccessibleContext().setAccessibleName(name);
        toolbar.updateActionsAsync();
    }

    // The page shown, as the reader leaves it for another
    private Page left() {
        return new Page(page.instance(), page.row(), HelpPane.placeIn(description));
    }

    // A link to another metric: its explanation with the thresholds of the same profile. The row was of the metric
    // shown before
    private void showLinked(final Metric metric) {
        history.leave(left());
        load(new Page(thresholds.apply(metric), null, HelpPane.Place.START));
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

    // The size is that of a window never resized: one that the user resized opens as it was left (the dimension key)
    @Override
    @Nullable
    protected JComponent createCenterPanel() {
        HelpPane.configureWithMargin(description);
        // A text takes Enter to break the line, also when it cannot be edited: here it goes on to the default button
        description.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "none");
        description.addHyperlinkListener(new DescriptionHyperlinkListener(this::showLinked));
        final JScrollPane scroll = ScrollPaneFactory.createScrollPane(description);
        scroll.setPreferredSize(JBUI.size(WIDTH, HEIGHT));
        toolbar = ActionManager.getInstance().createActionToolbar(TOOLBAR_PLACE, new DefaultActionGroup(back, forward),
                true);
        toolbar.setTargetComponent(description);
        final JPanel panel = new JPanel(new BorderLayout());
        panel.add(toolbar.getComponent(), BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    // The text, to read it and go through its links with the keyboard at once. Enter still closes the window while the
    // caret is at no link
    @Override
    public JComponent getPreferredFocusedComponent() {
        return description;
    }

    /// Back or Forward: a button at the top of the window, enabled when there is an explanation to go to.
    private static final class HistoryAction extends DumbAwareAction implements TooltipDescriptionProvider {

        private final BooleanSupplier available;
        private final Runnable go;

        HistoryAction(final String text, final String description, final Icon icon, final BooleanSupplier available,
                      final Runnable go) {
            super(text, description, icon);
            this.available = available;
            this.go = go;
        }

        // The shortcuts of Quick Documentation: those of the action of the IDE and an arrow, with Alt for a screen
        // reader, which moves through the text with the arrows
        void register(@NonNls final String ideAction, @NonNls final String arrow, final JComponent window) {
            registerCustomShortcutSet(new CompositeShortcutSet(
                    ActionManager.getInstance().getAction(ideAction).getShortcutSet(),
                    CustomShortcutSet.fromString(ScreenReader.isActive() ? "alt " + arrow : arrow)), window);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        // A shortcut is always taken: with nowhere to go here, it would move the editor behind the window
        @Override
        public void update(@NotNull final AnActionEvent event) {
            event.getPresentation().setEnabled(available.getAsBoolean() || !event.isFromActionToolbar());
        }

        @Override
        public void actionPerformed(@NotNull final AnActionEvent event) {
            if (available.getAsBoolean()) {
                go.run();
            }
        }
    }

    @TestOnly
    JEditorPane descriptionPane() {
        return description;
    }

    /// The buttons at the top of the window: Back, Forward
    @TestOnly
    List<AnAction> buttons() {
        return List.of(back, forward);
    }
}
