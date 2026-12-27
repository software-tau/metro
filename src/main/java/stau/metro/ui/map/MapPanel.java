package stau.metro.ui.map;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CustomShortcutSet;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.popup.ListSeparator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.pom.Navigatable;
import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.ui.CollectionComboBoxModel;
import com.intellij.ui.ContextHelpLabel;
import com.intellij.ui.GroupedComboBoxRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPanelWithEmptyText;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.StatusText;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.concurrency.CancellablePromise;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.ContextMenuKey;
import stau.metro.ui.ImageFiles;
import stau.metro.ui.results.JumpToSourceAction;

import javax.swing.*;
import java.awt.*;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.HierarchyEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;

/// The Map tab of the results: one rectangle per class or method, as large as its lines, colored by its hot spots or
/// by a metric that the user chooses.
///
/// Nothing is worked out until the tab is shown. The colors and the lines of code are, then, off the EDT; the map shown
/// stays until the next one is ready, with the user in the same package and with the same element selected.
public final class MapPanel {

    private static final Logger LOG = Logger.getInstance(MapPanel.class);
    // How long a map that is being worked out leaves the one shown without a word
    private static final int QUIET_MILLIS = 300;

    /// A map worked out for a choice.
    ///
    /// @param missing the elements that the map does not have because they have no code
    private record Drawn(@NotNull MapColoring coloring, @NotNull MapGroup tree, int missing) {
    }

    private final Project project;
    private final MapHost host;
    private final @NonNls String toolWindowId;
    private final CodeLines codeLines;
    private final JPanel component = new JPanel(new BorderLayout());
    private final JBLabel colorLabel = new JBLabel();
    private final ComboBox<MapColorChoice> colors = new ComboBox<>();
    private final JPanel colorBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    private @Nullable ContextHelpLabel help;
    private final JPanel path = new JPanel();
    private final ActionToolbar tools = toolbar();
    private final JPanel top;
    private final MapStatusLine details = new MapStatusLine();
    private final JPanel legend = new JPanel(new BorderLayout());
    private final JPanel bottom = new JPanel(new BarLayout(null, details, legend));
    private final Timer busy = new Timer(QUIET_MILLIS, event -> sayBusy());

    private @Nullable MapSource source;
    // Whether what is shown is of older results or of another choice
    private boolean stale = false;
    // While the choices of new results replace those of the list, nobody chooses
    private boolean changingChoices = false;
    private @Nullable CancellablePromise<Drawn> pending;
    private @Nullable Drawn drawn;
    private @Nullable TreemapPanel map;
    // The map, or what there is instead of it
    private @Nullable JComponent center;
    // Whether the map has the keyboard
    private boolean mapFocused = false;

    /// @param toolWindowId the tool window of the results, which says where an exported map is
    public MapPanel(@NotNull Project project, @NonNls @NotNull String toolWindowId, @NotNull MapHost host) {
        this.project = project;
        this.host = host;
        this.toolWindowId = toolWindowId;
        codeLines = new CodeLines(project);
        busy.setRepeats(false);
        top = new JPanel(new BarLayout(colorBar, path, tools.getComponent()));
        top.setBorder(JBUI.Borders.empty(4, 8, 4, 4));
        top.add(colorBar);
        top.add(path);
        top.add(tools.getComponent());
        path.setLayout(new BoxLayout(path, BoxLayout.X_AXIS));
        setUpColors();
        colorBar.add(colorLabel);
        colorBar.add(colors);
        bottom.setBorder(JBUI.Borders.empty(4, 8));
        bottom.add(details);
        bottom.add(legend);
        top.setVisible(false);
        bottom.setVisible(false);
        component.add(top, BorderLayout.NORTH);
        component.add(bottom, BorderLayout.SOUTH);
        component.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && component.isShowing() && stale) {
                draw();
            }
        });
    }

    private void setUpColors() {
        // The popup of the platform instead of the one of Swing: it has the titles of the groups and a speed search
        colors.setSwingPopup(false);
        colors.setRenderer(new GroupedComboBoxRenderer<>(colors) {
            @Override
            public @NotNull String getText(MapColorChoice item) {
                return item == null ? "" : item.title();
            }

            // The title of a group is above its first item
            @Override
            public @Nullable ListSeparator separatorFor(MapColorChoice item) {
                final int index = colors.getModel() instanceof CollectionComboBoxModel<MapColorChoice> model
                        ? model.getElementIndex(item) : -1;
                return index > 0 && !Objects.equals(colors.getItemAt(index - 1).group(), item.group())
                        ? new ListSeparator(item.group()) : null;
            }
        });
        colors.addActionListener(event -> {
            fitColors();
            if (!changingChoices) {
                request();
            }
        });
        colorLabel.setLabelFor(colors);
        colorLabel.setBorder(JBUI.Borders.emptyRight(6));
    }

    // As wide as what is chosen: with the width of the longest metric the list took a third of the bar to say Hot spots
    private void fitColors() {
        colors.setPrototypeDisplayValue(choice());
        colorBar.revalidate();
    }

    public @NotNull JComponent getComponent() {
        return component;
    }

    /// What takes the keyboard when the map comes to the sight: the map or, until there is one, the choice of its color.
    public @NotNull JComponent getPreferredFocus() {
        return map != null ? map : colors;
    }

    /// Shows other results, colored by the same as those before while they have it. In the EDT.
    public void show(@NotNull MapSource newSource) {
        final MapColorChoice before = choice();
        source = newSource;
        final List<MapColorChoice> choices = newSource.choices();
        changingChoices = true;
        try {
            final MapColorChoice same = before == null ? null : find(choices, before.id());
            colors.setModel(new CollectionComboBoxModel<>(choices,
                    same != null ? same : choices.isEmpty() ? null : choices.getFirst()));
        } finally {
            changingChoices = false;
        }
        fitColors();
        retext();
        request();
    }

    /// @return what the map is colored by, [MapColorChoice#id]; null when the results have nothing for the map
    public @Nullable @NonNls String colorId() {
        final MapColorChoice choice = choice();
        return choice == null ? null : choice.id();
    }

    /// Colors the map by something else, as choosing it in Color by does.
    public void colorBy(@NonNls @NotNull String id) {
        final MapColorChoice choice = source == null ? null : find(source.choices(), id);
        if (choice != null) {
            colors.setSelectedItem(choice);
        }
    }

    private static @Nullable MapColorChoice find(List<MapColorChoice> choices, String id) {
        return choices.stream().filter(choice -> choice.id().equals(id)).findFirst().orElse(null);
    }

    /// @return what the map is colored by, null without results or when they have nothing for the map
    @Nullable MapColorChoice choice() {
        return colors.getSelectedItem() instanceof MapColorChoice choice ? choice : null;
    }

    // In the language of the plugin, which may change while the results are open. The list stays where it is: one that
    // is taken out and put back loses the keyboard
    private void retext() {
        colorLabel.setText(MetroBundle.message("map.color.label"));
        if (help != null) {
            colorBar.remove(help);
        }
        help = ContextHelpLabel.create(MetroBundle.message("map.help"));
        help.setBorder(JBUI.Borders.emptyLeft(6));
        colorBar.add(help);
    }

    // Draws the map of the results and the choice of now, at once if the tab is shown and otherwise once it is
    private void request() {
        stale = true;
        if (component.isShowing()) {
            draw();
        }
    }

    /// Works out the map off the EDT and shows it. For tests, which show no tab, too.
    void draw() {
        final MapSource results = source;
        if (results == null) {
            return;
        }
        stale = false;
        if (pending != null) {
            pending.cancel();
            pending = null;
        }
        final MapColorChoice choice = choice();
        if (choice == null) {
            busy.stop();
            say(MetroBundle.message("map.no.levels"), false);
            return;
        }
        if (map == null) {
            say(MetroBundle.message("map.counting"), false);
        }
        busy.restart();
        final CancellablePromise<Drawn> work = host.compute(() -> workOut(results, choice), this::show);
        pending = work;
        work.onError(error -> ApplicationManager.getApplication().invokeLater(() -> {
            if (pending == work) {
                pending = null;
                failed(error);
            }
        }, ModalityState.any(), project.getDisposed()));
    }

    // Off the EDT
    private Drawn workOut(MapSource results, MapColorChoice choice) throws MapException {
        final MapColoring coloring = results.coloring(choice);
        final MapGroup tree = MapGroup.of(coloring.fills().keySet(),
                codeLines.spansOf(coloring.fills().keySet(), results), coloring.byFile());
        return new Drawn(coloring, tree, coloring.fills().size() - tree.itemCount());
    }

    private void show(Drawn next) {
        pending = null;
        busy.stop();
        if (next.tree().itemCount() == 0) {
            say(MetroBundle.message("map.no.code"), false);
            return;
        }
        final Drawn before = drawn;
        final TreemapPanel shown = map;
        // The same map in other colors stays as it is, and so does its layout
        final MapGroup tree = before != null && before.tree().equals(next.tree()) ? before.tree() : next.tree();
        drawn = new Drawn(next.coloring(), tree, next.missing());
        if (shown == null) {
            map = createMap(next.coloring(), new MapNavigation(tree));
        } else if (before != null && before.tree() == tree) {
            shown.show(next.coloring(), shown.navigation());
        } else {
            final MapNavigation navigation = new MapNavigation(tree);
            navigation.resume(shown.navigation());
            shown.show(next.coloring(), navigation);
        }
        layOut(next.coloring());
    }

    private TreemapPanel createMap(MapColoring coloring, MapNavigation navigation) {
        final TreemapPanel panel = new TreemapPanel(coloring, navigation, new TreemapPanel.Actions(
                host::showInTable, element -> CodeNavigation.open(pointerOf(element)), this::locate));
        panel.addViewListener(this::viewChanged);
        panel.addSelectionListener(this::showDetails);
        panel.addFocusListener(new FocusListener() {
            @Override
            public void focusGained(FocusEvent e) {
                mapFocused = true;
                showDetails();
            }

            @Override
            public void focusLost(FocusEvent e) {
                mapFocused = false;
                showDetails();
            }
        });
        panel.installMenu(point -> ActionManager.getInstance()
                .createActionPopupMenu(ActionPlaces.POPUP, menu(panel, point)).getComponent()
                .show(panel, point.x, point.y));
        ContextMenuKey.install(panel);
        return panel;
    }

    private @Nullable SmartPsiElementPointer<?> pointerOf(MapElement element) {
        return source == null ? null : source.pointerOf(element);
    }

    // In a read action
    private @Nullable Navigatable locate(MapElement element) {
        final var pointer = pointerOf(element);
        final PsiElement found = pointer == null ? null : pointer.getElement();
        return found instanceof Navigatable navigatable ? navigatable : null;
    }

    private void layOut(MapColoring coloring) {
        legend.removeAll();
        legend.add(new LegendPanel(coloring.legend()), BorderLayout.CENTER);
        bottom.setVisible(true);
        showInCenter(Objects.requireNonNull(map));
        viewChanged();
    }

    // Below the list of colors, which stays: what was drawn is of a color that the user chose there, and with the
    // keyboard the next one is chosen from it. So does the map, when it is the same one
    private void showInCenter(JComponent shown) {
        top.setVisible(choice() != null);
        if (center != shown) {
            if (center != null) {
                component.remove(center);
            }
            center = shown;
            component.add(shown, BorderLayout.CENTER);
            tools.updateActionsAsync();     // there is a map to export, or there is none any more
        }
        component.revalidate();
        component.repaint();
    }

    // What there is instead of the map, with the list of colors above it: another one may have a map
    private void say(@Nls String text, boolean canRetry) {
        final boolean hadKeyboard = mapFocused;
        map = null;
        mapFocused = false;
        drawn = null;
        path.removeAll();
        bottom.setVisible(false);
        final JBPanelWithEmptyText message = new JBPanelWithEmptyText();
        final StatusText status = message.getEmptyText();
        status.setText(text);
        if (canRetry) {
            status.appendLine(MetroBundle.message("map.retry"), SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES,
                    event -> draw());
        }
        message.getAccessibleContext().setAccessibleName(text);
        showInCenter(message);
        if (hadKeyboard) {
            colors.requestFocusInWindow();      // the keyboard was on the map, which is gone
        }
    }

    private void failed(Throwable error) {
        busy.stop();
        if (error instanceof ProcessCanceledException || error instanceof CancellationException) {
            return;
        }
        if (error instanceof MapException reason) {
            say(reason.getMessage(), true);
        } else {
            LOG.warn("Stau Metro could not draw the map", error);
            say(MetroBundle.message("map.failed", error.toString()), true);
        }
    }

    private void sayBusy() {
        if (pending != null && map != null) {
            details.show(MetroBundle.message("map.counting"), false, null);
        }
    }

    private void viewChanged() {
        showPath();
        showDetails();
    }

    // Where the map is zoomed in, each step a link that comes out to it; nothing while it is not
    private void showPath() {
        path.removeAll();
        final TreemapPanel shown = map;
        if (shown != null && shown.canZoomOut()) {
            final List<MapGroup> groups = shown.viewPath();
            final List<String> names = MapTexts.crumbs(groups);
            for (int i = 0; i < groups.size() - 1; i++) {
                final MapGroup group = groups.get(i);
                final ActionLink link = new ActionLink(names.get(i), event -> {
                    shown.zoomOutTo(group);
                    shown.requestFocusInWindow();
                });
                path.add(link);
                path.add(new JBLabel(" › "));
            }
            final JBLabel here = new JBLabel(names.getLast());
            here.setMinimumSize(new Dimension(0, here.getMinimumSize().height));
            path.add(here);
        }
        top.revalidate();
        top.repaint();
    }

    // The line below the map: what is selected, or what the map has, and the keys while the map has the keyboard
    private void showDetails() {
        final TreemapPanel shown = map;
        final Drawn what = drawn;
        if (shown == null || what == null) {
            return;
        }
        final MapNode current = shown.current();
        final String text = current != null ? MapTexts.detail(what.coloring(), current)
                : MapTexts.summary(what.coloring(), shown.view(), what.missing());
        details.show(text, current != null, mapFocused && current != null
                ? MapTexts.keys(current, shown.canZoomOut()) : null);
    }

    /// The menu of the point of the map, whose element or group is selected first
    @NotNull DefaultActionGroup menu(@NotNull TreemapPanel panel, @NotNull Point point) {
        final List<MapGroup> groups = panel.selectForMenu(point.x, point.y);
        final DefaultActionGroup menu = new DefaultActionGroup();
        if (panel.selected() != null) {
            menu.add(new JumpToSourceAction());
            final DumbAwareAction showInTable = DumbAwareAction.create(
                    MetroBundle.message("summary.show.in.table"), event -> panel.selectInResultsTable());
            // without a component, the menu only shows the keys: the map itself listens to them
            showInTable.registerCustomShortcutSet(CustomShortcutSet.fromString("shift ENTER"), null);
            menu.add(showInTable);
            menu.addSeparator();
        }
        for (MapGroup group : groups) {
            final DumbAwareAction zoomIn = DumbAwareAction.create(event -> panel.zoomTo(group));
            // The name of a package has no mnemonic
            zoomIn.getTemplatePresentation().setText(
                    MetroBundle.message("map.zoom.in", MapTexts.groupTitle(group)), false);
            menu.add(zoomIn);
        }
        if (panel.canZoomOut()) {
            final DumbAwareAction zoomOut =
                    DumbAwareAction.create(MetroBundle.message("map.zoom.out"), event -> panel.zoomOut());
            zoomOut.registerCustomShortcutSet(CustomShortcutSet.fromString("ESCAPE"), null);
            menu.add(zoomOut);
        }
        menu.addSeparator();
        menu.add(new ExportAction());
        return menu;
    }

    private ActionToolbar toolbar() {
        final ActionToolbar toolbar = ActionManager.getInstance().createActionToolbar("StauMetro.Map",
                new DefaultActionGroup(new ExportAction()), true);
        toolbar.setTargetComponent(component);
        toolbar.getComponent().setBorder(JBUI.Borders.empty());
        toolbar.getComponent().setOpaque(false);
        return toolbar;
    }

    /// @return the map as it is shown, null while there is none
    @Nullable MapExport export() {
        final TreemapPanel shown = map;
        return shown == null || drawn == null ? null : new MapExport(drawn.coloring(), shown.viewPath());
    }

    /// Export Map...: writes the map as it is shown to a PNG or SVG file that the user chooses. Its icon is that of an
    /// image: the one of an export is, beside it, that of the results.
    private final class ExportAction extends DumbAwareAction {

        ExportAction() {
            super(MetroBundle.message("map.export.action"), MetroBundle.message("map.export.hint"),
                    AllIcons.FileTypes.Image);
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void update(@NotNull AnActionEvent event) {
            event.getPresentation().setEnabled(map != null);
        }

        @Override
        public void actionPerformed(@NotNull AnActionEvent event) {
            final MapExport export = export();
            final MapColorChoice choice = choice();
            if (export != null && choice != null) {
                new ImageFiles(project, toolWindowId, component).export(export,
                        MetroBundle.message("map.export.title"), MetroBundle.message("map.export.hint"),
                        ImageFiles.nameOf(choice.id(), "map"));
            }
        }
    }

    // For tests: the map shown, null while there is none
    @Nullable TreemapPanel map() {
        return map;
    }

    // For tests: whether a map is being worked out
    boolean isDrawing() {
        return pending != null;
    }

    // For tests: the line below the map
    @NotNull String detailsText() {
        return details.text();
    }

    // For tests: what the line below the map says of the keys, null when it does not
    @NotNull MapStatusLine statusLine() {
        return details;
    }
}
