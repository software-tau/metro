package stau.metro.screenshots;

import com.intellij.analysis.AnalysisScope;
import com.intellij.ide.ui.LafManager;
import com.intellij.ide.ui.laf.UIThemeLookAndFeelInfo;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.projectRoots.JavaSdk;
import com.intellij.openapi.projectRoots.ProjectJdkTable;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.ui.DialogWrapperDialog;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.openapi.wm.ex.ToolWindowEx;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.ui.content.Content;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;
import stau.metro.settings.StauMetroConfigurable;
import stau.metro.ui.results.MetricsView;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.RootPaneContainer;
import javax.swing.Timer;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/// Takes the screenshots of the user help, one after another, on the project the IDE opened (the sources of Commons
/// Collections 4.5.0, laid out by `./gradlew screenshotsProject`), and closes the IDE. Each shot drives the plugin as a
/// user would, through its registered actions, the actions of the results toolbar and the column actions; it waits for
/// the window, gives it the size of the published image, paints it and closes it. Everything runs on the EDT; the waits
/// are Swing timers, which also fire while a modal dialog is open.
final class ScreenshotSession {

    private static final Logger LOG = Logger.getInstance(ScreenshotSession.class);
    private static final String TOOL_WINDOW_ID = MetricsView.TOOL_WINDOW_ID;
    private static final String JDK_NAME = "stau-metro-screenshots";
    private static final String USER_PROFILE = "Team rules";
    private static final String SETTINGS_TITLE = "Settings";
    private static final String PLACE = "StauMetroScreenshots";
    private static final int POLL_MS = 200;
    /// How long to wait for a run or the indexing, and for a window
    private static final int TIMEOUT_MS = 10 * 60 * 1000;
    private static final int WINDOW_TIMEOUT_MS = 60 * 1000;
    /// Time for a window to lay out and paint what it computes in the background before it is painted to the image
    private static final int SETTLE_MS = 1500;

    // Sizes of the published images, in points (the PNG is twice as large). A tool window image is its decorator, which
    // holds the island and the gap around it; a dialog image is the whole window.
    private static final int TOOL_WINDOW_WIDTH = 984;
    private static final int TOOL_WINDOW_HEIGHT = 450;

    private final Project project;
    private final Path out;
    private final Set<String> only;
    private final List<Step> steps = new ArrayList<>();
    private final List<String> report = new ArrayList<>();
    private int next;
    private String current = "";

    private record Step(@NotNull String name, boolean shot, @NotNull Consumer<Runnable> body) {
    }

    ScreenshotSession(@NotNull Project project, @NotNull Path out, @NotNull Set<String> only) {
        this.project = project;
        this.out = out;
        this.only = only;
    }

    void start() {
        steps.add(new Step("setup", false, this::setUp));
        steps.add(new Step("calculate-dialog", true, this::calculateDialog));
        steps.add(new Step("quick-health-check", false, done -> calculate(quickHealthCheck(), done)));
        steps.add(new Step("summary", true, done -> toolWindowTab(0, "summary", done)));
        steps.add(new Step("results-table", true, done -> toolWindowTab(classTab(), "results-table", done)));
        steps.add(new Step("charts-distribution", true, this::chartsDistribution));
        steps.add(new Step("threshold-editor", true, this::thresholdEditor));
        steps.add(new Step("comparison", true, this::comparison));
        // Last: once the settings window had been open, a later calculation never finished
        steps.add(new Step("settings", true, this::settings));
        runNext();
    }

    // ---------------------------------------------------------------------------------------------------- the steps

    private void runNext() {
        if (next >= steps.size()) {
            finish();
            return;
        }
        final Step step = steps.get(next++);
        current = step.name();
        if (step.shot() && !only.isEmpty() && !only.contains(step.name())) {
            runNext();
            return;
        }
        LOG.info("Screenshots: " + step.name());
        try {
            step.body().accept(() -> {
                if (step.shot()) {
                    report.add(step.name() + ": " + out.resolve(step.name() + ".png").getFileName());
                }
                later(0, this::runNext);
            });
        } catch (Throwable t) {
            fail(step.name(), t);
        }
    }

    private void fail(@NotNull String what, @NotNull Throwable t) {
        LOG.warn("Screenshots: " + what + " failed", t);
        report.add(what + ": FAILED, " + t);
        closeDialogs();
        later(0, this::runNext);
    }

    private void finish() {
        try {
            Files.createDirectories(out);
            Files.write(out.resolve("screenshots.txt"), report, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("Screenshots: cannot write the report", e);
        }
        LOG.info("Screenshots: done\n" + String.join("\n", report));
        ApplicationManager.getApplication().exit(true, true, false);
    }

    /// The light theme of the IDE, the JDK the IDE runs on as the JDK of the project, the IDE frame with only the Stau
    /// Metro tool window, and the indexing finished.
    private void setUp(@NotNull Runnable done) {
        final LafManager lafs = LafManager.getInstance();
        if (lafs.getAutodetect()) {
            lafs.setAutodetect(false);
        }
        final UIThemeLookAndFeelInfo light = lafs.getDefaultLightLaf();
        if (light != null && !light.equals(lafs.getCurrentUIThemeLookAndFeel())) {
            lafs.setCurrentLookAndFeel(light, false);
            lafs.updateUI();
        }
        WriteAction.run(() -> {
            final ProjectJdkTable table = ProjectJdkTable.getInstance();
            Sdk jdk = table.findJdk(JDK_NAME);
            if (jdk == null) {
                jdk = JavaSdk.getInstance().createJdk(JDK_NAME, System.getProperty("java.home"), false);
                table.addJdk(jdk);
            }
            ProjectRootManager.getInstance(project).setProjectSdk(jdk);
        });
        // The comparison changes the code and puts it back; if a run stopped in between, ./gradlew
        // screenshotsProject has laid out the original sources again, and the IDE would keep the changed ones it
        // remembers and ask in a dialog which to keep when the comparison changes them, and the run would hang
        final VirtualFile projectDir = ProjectUtil.guessProjectDir(project);
        if (projectDir != null) {
            VfsUtil.markDirtyAndRefresh(false, true, true, projectDir);
        }
        final JFrame frame = frame();
        frame.setExtendedState(Frame.NORMAL);
        frame.setSize(1200, 780);
        final ToolWindowManager windows = ToolWindowManager.getInstance(project);
        for (String id : windows.getToolWindowIds()) {
            final ToolWindow window = windows.getToolWindow(id);
            if (window != null && window.isVisible() && !id.equals(TOOL_WINDOW_ID)) {
                window.hide();
            }
        }
        MetricsProfileRepository.getInstance().setSelectedProfile(quickHealthCheck());
        final com.intellij.openapi.editor.colors.EditorColorsScheme scheme =
                com.intellij.openapi.editor.colors.EditorColorsManager.getInstance().getGlobalScheme();
        LOG.info("Screenshots: editor scheme " + scheme.getName() + ", modified lines "
                + scheme.getColor(com.intellij.openapi.editor.colors.EditorColors.MODIFIED_LINES_COLOR));
        later(3000, () -> poll("the indexing", () -> DumbService.isDumb(project) ? null : Boolean.TRUE,
                indexed -> done.run()));
    }

    /// Code | Calculate Metrics..., with the quick health check selected
    private void calculateDialog(@NotNull Runnable done) {
        MetricsProfileRepository.getInstance().setSelectedProfile(quickHealthCheck());
        dialog("calculate-dialog", wrapper("BaseAnalysisActionDialog"),
                782, 410, null, done);
        later(0, () -> perform(action("StauMetro.CalculateMetrics"), frame().getRootPane(), ActionPlaces.MAIN_MENU));
    }

    /// Charts... of the class WMC column, on its Distribution tab
    private void chartsDistribution(@NotNull Runnable done) {
        final JTable table = selectColumn(classTab(), "WMC");
        dialog("charts-distribution", wrapper("ChartsDialog"),
                784, 607, root -> selectTab(root, 0), done);
        later(0, () -> perform(chartsAction(table), table, PLACE));
    }

    /// Edit Thresholds... on the class tab of a run of a profile of the user, with WMC selected in the editor
    private void thresholdEditor(@NotNull Runnable done) {
        final MetricsProfile profile;
        try {
            final MetricsProfileRepository profiles = MetricsProfileRepository.getInstance();
            profile = profiles.profileExists(USER_PROFILE) ? profiles.getProfileByName(USER_PROFILE)
                    : profiles.duplicateProfile(quickHealthCheck(), USER_PROFILE);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        calculate(profile, () -> {
            selectColumn(classTab(), "WMC");
            dialog("threshold-editor", wrapper("ThresholdDialog"),
                    0, 0, root -> selectRow(root, "WMC"), () -> {
                        MetricsProfileRepository.getInstance().setSelectedProfile(quickHealthCheck());
                        done.run();
                    });
            later(0, () -> {
                final ActionToolbar toolbar = resultsToolbar();
                perform(toolbarAction(toolbar, "EditThresholdsAction"), toolbar.getComponent(), PLACE);
            });
        });
    }

    /// Settings | Tools | Stau Metro
    private void settings(@NotNull Runnable done) {
        dialog("settings", window -> window.isShowing() && window instanceof Dialog dialog
                        && dialog.getTitle() != null && dialog.getTitle().startsWith(SETTINGS_TITLE),
                1200, 620, null, done);
        later(0, () -> ShowSettingsUtil.getInstance().showSettingsDialog(project, StauMetroConfigurable.class));
    }

    /// The class tab after Recalculate and Compare, with code changed since the run: IteratorUtils gains a method that
    /// uses new classes, CollectionUtils loses one
    private void comparison(@NotNull Runnable done) {
        toolWindow().getContentManager().removeAllContents(true);
        calculate(quickHealthCheck(), () -> {
            LOG.info("Screenshots: comparison, changing the code");
            // A write-safe context, which a Swing timer is not, once the indexes are ready
            DumbService.getInstance(project).smartInvokeLater(this::changeCode, ModalityState.nonModal());
            later(4000, () -> poll("the indexing", () -> DumbService.isDumb(project) ? null : Boolean.TRUE, i -> {
                // What Recalculate and Compare does: a new run of the same profile and scope, compared with the
                // one shown
                final MetricsView view = resultsView();
                final AnalysisScope scope = view.getCurrentScope();
                final MetricsProfile profile = view.getCurrentProfile();
                final MetricsRun run = new MetricsRun();
                LOG.info("Screenshots: comparison, recalculating");
                new MetricsRunner(project, scope) {
                    private boolean finished;

                    @Override
                    public void onEnd() {
                        if (!finished) {
                            fail(current, new IllegalStateException("the calculation ended without results"));
                        }
                    }

                    @Override
                    public void onFinish() {
                        finished = true;
                        run.setOrigin(profile, scope);
                        view.updateWithDiff(run);
                        waitForResults(() -> toolWindowTab(classTab(), "comparison",
                                () -> ApplicationManager.getApplication().invokeLater(() -> {
                                    restoreCode();
                                    done.run();
                                }, ModalityState.nonModal())));
                    }
                }.execute(profile, run);
            }));
        });
    }

    // The text of the files the comparison changes, as they were before
    private final Map<Document, String> originals = new LinkedHashMap<>();

    private void changeCode() {
        WriteCommandAction.runWriteCommandAction(project, () -> {
            final JavaPsiFacade psi = JavaPsiFacade.getInstance(project);
            final GlobalSearchScope scope = GlobalSearchScope.projectScope(project);
            final PsiClass iterators = psi.findClass("org.apache.commons.collections4.IteratorUtils", scope);
            final PsiClass collections = psi.findClass("org.apache.commons.collections4.CollectionUtils", scope);
            if (iterators == null || collections == null) {
                throw new IllegalStateException("IteratorUtils or CollectionUtils is not in the project");
            }
            for (PsiClass changed : List.of(iterators, collections)) {
                final Document document =
                        PsiDocumentManager.getInstance(project).getDocument(changed.getContainingFile());
                if (document != null) {
                    originals.put(document, document.getText());
                }
            }
            // Coupled to three more classes of the project, and without Javadoc
            iterators.add(psi.getElementFactory().createMethodFromText("""
                    public static <E> int countDistinct(final java.util.Iterator<E> iterator,
                            final java.util.function.Predicate<? super E> predicate) {
                        final org.apache.commons.collections4.bag.HashBag<E> bag =
                                new org.apache.commons.collections4.bag.HashBag<>();
                        final org.apache.commons.collections4.multiset.HashMultiSet<E> seen =
                                new org.apache.commons.collections4.multiset.HashMultiSet<>();
                        final org.apache.commons.collections4.trie.PatriciaTrie<E> names =
                                new org.apache.commons.collections4.trie.PatriciaTrie<>();
                        while (iterator.hasNext()) {
                            final E element = iterator.next();
                            if (element != null && predicate.test(element)) {
                                bag.add(element);
                            } else if (element instanceof CharSequence) {
                                names.put(element.toString(), element);
                            } else {
                                seen.add(element);
                            }
                        }
                        return bag.uniqueSet().size() + names.size() + seen.uniqueSet().size();
                    }""", iterators));
            // Coupled to one more class of the project, and without Javadoc
            collections.add(psi.getElementFactory().createMethodFromText("""
                    public static <K, V> java.util.Map<V, K> invert(final java.util.Map<K, V> map) {
                        if (map == null || map.isEmpty()) {
                            return java.util.Collections.emptyMap();
                        }
                        return new org.apache.commons.collections4.bidimap.DualHashBidiMap<>(map).inverseBidiMap();
                    }""", collections));
        });
        PsiDocumentManager.getInstance(project).commitAllDocuments();
        FileDocumentManager.getInstance().saveAllDocuments();
    }

    // The files back as they were, on disk too, so that the next run finds what the IDE remembers of them
    private void restoreCode() {
        WriteCommandAction.runWriteCommandAction(project, () -> originals.forEach(Document::setText));
        originals.clear();
        PsiDocumentManager.getInstance(project).commitAllDocuments();
        FileDocumentManager.getInstance().saveAllDocuments();
    }

    // ------------------------------------------------------------------------------------------------ runs and tabs

    private @NotNull MetricsProfile quickHealthCheck() {
        final MetricsProfile profile =
                MetricsProfileRepository.getInstance().getPrebuiltProfile(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        if (profile == null) {
            throw new IllegalStateException("No quick health check profile");
        }
        return profile;
    }

    /// Calculates the profile over the whole project, as Calculate Metrics does, and waits for the results tab
    private void calculate(@NotNull MetricsProfile profile, @NotNull Runnable then) {
        final AnalysisScope scope = new AnalysisScope(project);
        final MetricsRun run = new MetricsRun();
        new MetricsRunner(project, scope) {
            private boolean finished;

            @Override
            public void onFinish() {
                finished = true;
                run.setOrigin(profile, scope);
                new MetricsView(project).show(run, profile, scope, false);
                waitForResults(then);
            }

            @Override
            public void onEnd() {
                if (!finished) {
                    fail(current, new IllegalStateException("the calculation ended without results"));
                }
            }
        }.execute(profile, run);
    }

    /// Waits until the selected results tab has rows in its tables
    private void waitForResults(@NotNull Runnable then) {
        poll("the results", () -> {
            final Content content = resultsContent();
            final JTabbedPane tabs = UIUtil.findComponentOfType(content.getComponent(), JTabbedPane.class);
            if (tabs == null || tabs.getTabCount() < 2) {
                return null;
            }
            return UIUtil.findComponentsOfType(content.getComponent(), JTable.class).stream()
                    .anyMatch(table -> table.getRowCount() > 0) ? Boolean.TRUE : null;
        }, shown -> later(SETTLE_MS, then));
    }

    private @NotNull ToolWindow toolWindow() {
        final ToolWindow window = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID);
        if (window == null) {
            throw new IllegalStateException("No " + TOOL_WINDOW_ID + " tool window");
        }
        return window;
    }

    private @NotNull Content resultsContent() {
        final Content content = toolWindow().getContentManager().getSelectedContent();
        if (content == null) {
            throw new IllegalStateException("No results tab");
        }
        return content;
    }

    /// The view of the selected results tab, which MetricsView keeps in the user data of its tab
    private @NotNull MetricsView resultsView() {
        @SuppressWarnings("unchecked")
        final Key<MetricsView> key = (Key<MetricsView>) Key.findKeyByName("stau.metro.results.view");
        final MetricsView view = key == null ? null : resultsContent().getUserData(key);
        if (view == null) {
            throw new IllegalStateException("No results view in the selected tab");
        }
        return view;
    }

    private @NotNull JTabbedPane levelTabs() {
        final JTabbedPane tabs = UIUtil.findComponentOfType(resultsContent().getComponent(), JTabbedPane.class);
        if (tabs == null) {
            throw new IllegalStateException("No level tabs in the results");
        }
        return tabs;
    }

    private int classTab() {
        final JTabbedPane tabs = levelTabs();
        for (int i = 0; i < tabs.getTabCount(); i++) {
            if (tabs.getTitleAt(i).toLowerCase().startsWith("class")) {
                return i;
            }
        }
        throw new IllegalStateException("No class tab in the results");
    }

    /// Selects a level tab and paints the tool window, sized as the published images
    private void toolWindowTab(int tab, @NotNull String name, @NotNull Runnable done) {
        levelTabs().setSelectedIndex(tab);
        final ToolWindow window = toolWindow();
        window.activate(() -> sizeToolWindow(0, () -> {
            final JComponent island = ((ToolWindowEx) window).getDecorator();
            Painter.region(island, 0, out.resolve(name + ".png"));
            done.run();
        }));
    }

    /// Resizes the IDE frame and stretches the tool window until its island has the size of the published images
    private void sizeToolWindow(int attempt, @NotNull Runnable then) {
        final ToolWindow window = toolWindow();
        final JComponent island = ((ToolWindowEx) window).getDecorator();
        final int dw = TOOL_WINDOW_WIDTH - island.getWidth();
        final int dh = TOOL_WINDOW_HEIGHT - island.getHeight();
        if (dw == 0 && dh == 0 || attempt >= 8) {
            if (dw != 0 || dh != 0) {
                LOG.warn("Screenshots: the tool window is " + island.getWidth() + " x " + island.getHeight());
            }
            later(SETTLE_MS, then);
            return;
        }
        final JFrame frame = frame();
        frame.setSize(frame.getWidth() + dw, frame.getHeight());
        if (dh != 0) {
            ((ToolWindowEx) window).stretchHeight(dh);
        }
        later(500, () -> sizeToolWindow(attempt + 1, then));
    }

    /// Selects the column with that header in the table of a level tab, and its first row
    private @NotNull JTable selectColumn(int tab, @NotNull String header) {
        final JTabbedPane tabs = levelTabs();
        tabs.setSelectedIndex(tab);
        for (JTable table : UIUtil.findComponentsOfType((JComponent) tabs.getSelectedComponent(), JTable.class)) {
            for (int column = 0; column < table.getColumnCount(); column++) {
                if (header.equals(table.getColumnName(column)) && table.getRowCount() > 0) {
                    table.setRowSelectionInterval(0, 0);
                    table.setColumnSelectionInterval(column, column);
                    return table;
                }
            }
        }
        throw new IllegalStateException("No column " + header + " in tab " + tabs.getTitleAt(tab));
    }

    /// The Charts... action of the column menu, which acts on the selected column of the table
    private @NotNull AnAction chartsAction(@NotNull JTable table) {
        try {
            final ClassLoader loader = MetricsView.class.getClassLoader();
            final Class<?> actionClass = Class.forName("stau.metro.ui.results.ShowChartsAction", true, loader);
            final Class<?> providerClass = Class.forName("stau.metro.ui.results.ChartsProvider", true, loader);
            final java.lang.reflect.Method getInstance = providerClass.getDeclaredMethod("getInstance");
            getInstance.setAccessible(true);
            final Object provider = getInstance.invoke(null);
            if (provider == null) {
                throw new IllegalStateException("This IDE has no charts");
            }
            final Constructor<?> constructor =
                    actionClass.getDeclaredConstructor(Project.class, JTable.class, providerClass);
            constructor.setAccessible(true);
            return (AnAction) constructor.newInstance(project, table, provider);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot build the Charts... action", e);
        }
    }

    private @NotNull ActionToolbar resultsToolbar() {
        for (ActionToolbar toolbar : UIUtil.findComponentsOfType(resultsContent().getComponent(), JComponent.class)
                .stream().filter(ActionToolbar.class::isInstance).map(ActionToolbar.class::cast).toList()) {
            if (toolbarActionOrNull(toolbar, "EditThresholdsAction") != null) {
                return toolbar;
            }
        }
        throw new IllegalStateException("No results toolbar");
    }

    private @NotNull AnAction toolbarAction(@NotNull ActionToolbar toolbar, @NotNull String simpleClassName) {
        final AnAction action = toolbarActionOrNull(toolbar, simpleClassName);
        if (action == null) {
            throw new IllegalStateException("No " + simpleClassName + " in the results toolbar");
        }
        return action;
    }

    private static @Nullable AnAction toolbarActionOrNull(@NotNull ActionToolbar toolbar, @NotNull String name) {
        final List<AnAction> pending = new ArrayList<>(toolbar.getActions());
        while (!pending.isEmpty()) {
            final AnAction action = pending.removeFirst();
            if (action.getClass().getSimpleName().equals(name)) {
                return action;
            }
            if (action instanceof DefaultActionGroup group) {
                pending.addAll(List.of(group.getChildActionsOrStubs()));
            } else if (action instanceof ActionGroup group) {
                pending.addAll(List.of(group.getChildren(null)));
            }
        }
        return null;
    }

    private static @NotNull AnAction action(@NotNull String id) {
        final AnAction action = ActionManager.getInstance().getAction(id);
        if (action == null) {
            throw new IllegalStateException("No action " + id);
        }
        return action;
    }

    // ------------------------------------------------------------------------------------------------------ dialogs

    /// Waits for a window, gives it that size (0 x 0 keeps its own), prepares its content, paints it and closes it.
    /// The focus is cleared before preparing, so that only what `prepare` focuses shows a focus ring.
    private void dialog(@NotNull String name, @NotNull Predicate<Window> which, int width, int height,
                        @Nullable Consumer<JComponent> prepare, @NotNull Runnable done) {
        poll(name, WINDOW_TIMEOUT_MS, () -> findWindow(which), window -> {
            if (width > 0 && height > 0) {
                window.setSize(width, height);
                window.validate();
            }
            later(SETTLE_MS, () -> {
                KeyboardFocusManager.getCurrentKeyboardFocusManager().clearFocusOwner();
                try {
                    if (prepare != null && window instanceof RootPaneContainer container) {
                        prepare.accept(container.getRootPane());
                    }
                } catch (Throwable t) {
                    LOG.warn("Screenshots: cannot prepare " + name, t);
                }
                later(SETTLE_MS, () -> {
                    LOG.info("Screenshots: " + name + " is " + window.getWidth() + " x " + window.getHeight());
                    Painter.window(window, title(window), out.resolve(name + ".png"));
                    close(window);
                    done.run();
                });
            });
        });
    }

    /// A dialog of the platform whose DialogWrapper is of that class
    private static @NotNull Predicate<Window> wrapper(@NotNull String simpleClassName) {
        return window -> window instanceof DialogWrapperDialog dialog && dialog.getDialogWrapper() != null
                && isA(dialog.getDialogWrapper(), simpleClassName);
    }

    private static @NotNull String title(@NotNull Window window) {
        if (window instanceof Dialog dialog) {
            return dialog.getTitle();
        }
        return window instanceof Frame frame ? frame.getTitle() : "";
    }

    /// Closes a window as the user would: DialogWrapper.close, else its Cancel button, else the close box of the window
    private static void close(@NotNull Window window) {
        if (window instanceof DialogWrapperDialog dialog && dialog.getDialogWrapper() != null) {
            dialog.getDialogWrapper().close(DialogWrapper.CANCEL_EXIT_CODE);
            return;
        }
        if (window instanceof RootPaneContainer container) {
            for (javax.swing.JButton button : UIUtil.findComponentsOfType(container.getRootPane(), javax.swing.JButton.class)) {
                if ("Cancel".equals(button.getText()) && button.isShowing()) {
                    button.doClick();
                    return;
                }
            }
        }
        window.dispatchEvent(new java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_CLOSING));
    }

    /// Whether the dialog is of that class or of a subclass of it (some dialogs are anonymous subclasses)
    private static boolean isA(@NotNull DialogWrapper wrapper, @NotNull String simpleClassName) {
        for (Class<?> type = wrapper.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getSimpleName().equals(simpleClassName)) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable Window findWindow(@NotNull Predicate<Window> which) {
        for (Window window : Window.getWindows()) {
            if (window.isShowing() && which.test(window)) {
                return window;
            }
        }
        return null;
    }

    /// Closes every window but the IDE frame, so that a shot that failed leaves nothing open for the next one
    private static void closeDialogs() {
        for (Window window : Window.getWindows()) {
            if (window.isShowing() && window instanceof Dialog) {
                close(window);
            }
        }
    }

    private static void selectTab(@NotNull JComponent root, int index) {
        final JTabbedPane tabs = UIUtil.findComponentOfType(root, JTabbedPane.class);
        if (tabs != null && tabs.getTabCount() > index) {
            tabs.setSelectedIndex(index);
        }
    }

    /// Selects the first row of a table of the dialog that has that text in a cell
    private static void selectRow(@NotNull JComponent root, @NotNull String text) {
        for (JTable table : UIUtil.findComponentsOfType(root, JTable.class)) {
            for (int row = 0; row < table.getRowCount(); row++) {
                for (int column = 0; column < table.getColumnCount(); column++) {
                    if (String.valueOf(table.getValueAt(row, column)).contains(text)) {
                        table.setRowSelectionInterval(row, row);
                        table.scrollRectToVisible(table.getCellRect(row, 0, true));
                        table.requestFocusInWindow();
                        return;
                    }
                }
            }
        }
        LOG.warn("Screenshots: no row with " + text);
    }

    // --------------------------------------------------------------------------------------------------------- time

    /// Performs an action as a click on that component would, after updating it; says so when it is disabled
    private static void perform(@NotNull AnAction action, @NotNull java.awt.Component component, @NotNull String place) {
        final com.intellij.openapi.util.ActionCallback done =
                ActionManager.getInstance().tryToExecute(action, null, component, place, true);
        done.doWhenRejected((java.util.function.Consumer<String>) reason ->
                LOG.warn("Screenshots: " + action.getClass().getSimpleName() + " was not performed: " + reason));
    }

    /// The windows that are showing, to tell why a window that was expected never came
    private static void logWindows() {
        for (Window window : Window.getWindows()) {
            if (window.isShowing()) {
                final String wrapper = window instanceof DialogWrapperDialog dialog && dialog.getDialogWrapper() != null
                        ? " wrapper " + dialog.getDialogWrapper().getClass().getName() : "";
                LOG.warn("Screenshots: showing " + window.getClass().getName() + wrapper + " titled \""
                        + title(window) + "\"");
            }
        }
    }

    private @NotNull JFrame frame() {
        final JFrame frame = WindowManager.getInstance().getFrame(project);
        if (frame == null) {
            throw new IllegalStateException("No IDE frame");
        }
        return frame;
    }

    /// Runs `then` on the EDT after `ms` milliseconds, also while a modal dialog is open. A Swing timer counts the time,
    /// and the IDE runs `then`, with the lock that a change of the documents or a commit needs. What it throws fails the
    /// current step.
    private void later(int ms, @NotNull Runnable then) {
        final Timer timer = new Timer(ms, event -> ApplicationManager.getApplication().invokeLater(() -> {
            try {
                then.run();
            } catch (Throwable t) {
                fail(current, t);
            }
        }, ModalityState.any()));
        timer.setRepeats(false);
        timer.start();
    }

    /// Asks `find` every POLL_MS until it gives something, and passes it to `then`
    private <T> void poll(@NotNull String what, @NotNull Supplier<@Nullable T> find, @NotNull Consumer<T> then) {
        poll(what, TIMEOUT_MS, find, then);
    }

    private <T> void poll(@NotNull String what, int timeout, @NotNull Supplier<@Nullable T> find,
                          @NotNull Consumer<T> then) {
        final long deadline = System.currentTimeMillis() + timeout;
        final Timer timer = new Timer(POLL_MS, null);
        timer.addActionListener(event -> {
            try {
                final T found = find.get();
                if (found != null) {
                    timer.stop();
                    later(0, () -> then.accept(found));
                } else if (System.currentTimeMillis() > deadline) {
                    timer.stop();
                    logWindows();
                    fail(what, new IllegalStateException("timed out waiting for " + what));
                }
            } catch (Throwable t) {
                timer.stop();
                fail(what, t);
            }
        });
        timer.start();
    }
}
