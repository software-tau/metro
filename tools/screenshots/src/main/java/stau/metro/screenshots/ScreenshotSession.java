package stau.metro.screenshots;

import com.intellij.analysis.AnalysisScope;
import com.intellij.codeInsight.codeVision.settings.CodeVisionSettings;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.hint.HintManager;
import com.intellij.codeInsight.hints.VcsCodeVisionProvider;
import com.intellij.codeInsight.hints.settings.InlaySettingsConfigurableKt;
import com.intellij.codeInspection.ex.EditInspectionToolsSettingsAction;
import com.intellij.diagnostic.MessagePool;
import com.intellij.ide.ApplicationActivationStateManager;
import com.intellij.ide.ui.LafManager;
import com.intellij.ide.ui.laf.UIThemeLookAndFeelInfo;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationsManager;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.impl.ActionButton;
import com.intellij.openapi.application.AccessToken;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.impl.DocumentMarkupModel;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.projectRoots.JavaSdk;
import com.intellij.openapi.projectRoots.ProjectJdkTable;
import com.intellij.openapi.projectRoots.Sdk;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.DialogWrapperDialog;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vcs.ui.CommitMessage;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowAnchor;
import com.intellij.openapi.wm.ToolWindowManager;
import com.intellij.openapi.wm.WindowManager;
import com.intellij.openapi.wm.ex.ToolWindowEx;
import com.intellij.profile.codeInspection.InspectionProjectProfileManager;
import com.intellij.psi.CommonClassNames;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.ui.CheckboxTree;
import com.intellij.ui.CommonActionsPanel;
import com.intellij.ui.ScreenUtil;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.DropDownLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentManager;
import com.intellij.util.SlowOperations;
import com.intellij.util.messages.MessageBusConnection;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.xmlb.XmlSerializer;
import com.intellij.workspaceModel.ide.JpsProjectLoadingManager;
import javax.swing.JButton;
import org.jdom.Element;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.action.LastCalculation;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.MetricLevel;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.editor.EditorRefresh;
import stau.metro.editor.ThresholdInspection;
import stau.metro.frequency.ChangeFrequencyCounter;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.PluginLanguage;
import stau.metro.newcode.NewCode;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;
import stau.metro.run.RunHistory;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.ProjectRunSettingsConfigurable;
import stau.metro.settings.StauMetroConfig;
import stau.metro.settings.StauMetroConfigurable;
import stau.metro.ui.profile.MetricsConfigurationDialog;
import stau.metro.ui.results.BaselineFromRun;
import stau.metro.ui.results.ExcludedCodeChange;
import stau.metro.ui.results.MetricsView;

import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.MenuSelectionManager;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.ElementIterator;
import javax.swing.text.html.HTML;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseListener;
import java.awt.event.WindowEvent;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

/// Takes the screenshots of the user help, one after another, on the project the IDE opened (the sources of Commons
/// Collections 4.5.0, laid out by `./gradlew screenshotsProject`), and closes the IDE. Each shot drives the plugin as a
/// user would, through its registered actions, the actions of the results toolbar and the column actions; it waits for
/// the window, gives it the size of the published image, paints it and closes it. Everything runs on the EDT; the waits
/// are Swing timers, which also fire while a modal dialog is open.
final class ScreenshotSession {

    private static final Logger LOG = Logger.getInstance(ScreenshotSession.class);
    private static final String TOOL_WINDOW_ID = MetricsView.TOOL_WINDOW_ID;
    private static final String JDK_NAME = "stau-metro-screenshots";
    private static final String PLACE = "StauMetroScreenshots";
    /// The property of the project that says that the banner of its first runs was closed
    private static final String FIRST_STEPS_DONE = "stau.metro.first.steps.done";
    private static final int POLL_MS = 200;
    /// How long to wait for a run or the indexing, and for a window
    private static final int TIMEOUT_MS = 10 * 60 * 1000;
    private static final int WINDOW_TIMEOUT_MS = 60 * 1000;
    /// Time for a window to lay out and paint what it computes in the background before it is painted to the image
    private static final int SETTLE_MS = 1500;

    // Sizes of the published images, in points (the PNG is twice as large). A tool window image is its decorator, which
    // holds the island and the gap around it; a dialog image is the whole window. In a tool window that is not high
    // enough for the toolbar of the results, the IDE hides the last actions behind its chevron.
    private static final int TOOL_WINDOW_WIDTH = 984;
    private static final int TOOL_WINDOW_HEIGHT = 500;
    // Without results there are only a few lines in the middle
    private static final int EMPTY_TOOL_WINDOW_HEIGHT = 300;
    private static final int CURRENT_FILE_TOOL_WINDOW_HEIGHT = 320;
    private static final int SIDE_TOOL_WINDOW_WIDTH = 380;
    private static final int SIDE_SUMMARY_WIDTH = 480;
    // Room for the menu of a hot spot below its row
    private static final int MENU_TOOL_WINDOW_HEIGHT = 676;
    // Between a popup at the edge of the screen and that of the image, with room for its shadow
    private static final int POPUP_MARGIN = 24;

    private final Project project;
    private final Path out;
    private final Set<String> only;
    private final PluginLanguage language;
    private final boolean dark;
    private final List<Step> steps = new ArrayList<>();
    private final List<String> report = new ArrayList<>();
    private int next;
    private String current = "";

    private record Step(@NotNull String name, boolean shot, @NotNull Consumer<Runnable> body) {
    }

    /// @param language that of the plugin in the shots; the IDE around it stays in English
    /// @param dark     whether the IDE has its dark theme, not the light one
    ScreenshotSession(@NotNull Project project, @NotNull Path out, @NotNull Set<String> only,
                      @NotNull PluginLanguage language, boolean dark) {
        this.project = project;
        this.out = out;
        this.only = only;
        this.language = language;
        this.dark = dark;
    }

    void start() {
        steps.add(new Step("setup", false, this::setUp));
        steps.add(new Step("calculate-dialog", true, this::calculateDialog));
        steps.add(new Step("quick-health-check", false, done -> calculate(quickHealthCheck(), false, done)));
        steps.add(new Step("summary", true, done -> summary("summary", done)));
        steps.add(new Step("summary-filters", true, this::summaryFilters));
        steps.add(new Step("summary-groups", true, this::summaryGroups));
        steps.add(new Step("summary-side", true, this::summaryAtTheSide));
        steps.add(new Step("hot-spot-menu", true, this::hotSpotMenu));
        steps.add(new Step("accept-dialog", true, this::acceptDialog));
        steps.add(new Step("results-table", true, done -> toolWindowTab(classTab(), "results-table", done)));
        steps.add(new Step("filtered-table", true, this::filteredTable));
        steps.add(new Step("dependency-cycle", true, this::dependencyCycle));
        // the second group of methods
        steps.add(new Step("cohesion-groups", true, done -> classDetail("cohesion-groups", "LCOM", List.of(1), done)));
        // the class with the most methods that it calls
        steps.add(new Step("class-response", true, done -> classDetail("class-response", "RFC", List.of(1), done)));
        // the first class that it uses
        steps.add(new Step("class-coupling", true, done -> classDetail("class-coupling", "CBO", List.of(1), done)));
        steps.add(new Step("view-options-menu", true, done -> toolbarMenu("view-options-menu", "ViewOptionsGroup", done)));
        steps.add(new Step("compare-menu", true, done -> toolbarMenu("compare-menu", "CompareGroup", done)));
        steps.add(new Step("baseline-menu", true, this::baselineMenu));
        steps.add(new Step("baseline-created", true, this::baselineCreated));
        steps.add(new Step("ci-dialog", true, this::ciDialog));
        steps.add(new Step("toolbar-tooltip", true,
                done -> toolbarTooltip("toolbar-tooltip", classTab(), "ChartsAction", done)));
        steps.add(new Step("toolbar-tooltip-disabled", true,
                done -> toolbarTooltip("toolbar-tooltip-disabled", 0, "ChartsAction", done)));
        steps.add(new Step("export-dialog", true, done -> exportDialog("export-dialog", false, done)));
        steps.add(new Step("export-formats", true, done -> exportDialog("export-formats", true, done)));
        steps.add(new Step("charts-distribution", true, done -> charts("charts-distribution", 0, done)));
        steps.add(new Step("charts-cumulative", true, done -> charts("charts-cumulative", 1, done)));
        steps.add(new Step("charts-concentration", true, done -> charts("charts-concentration", 2, done)));
        steps.add(new Step("map", true, done -> map("map", null, done)));
        steps.add(new Step("map-metric", true, done -> map("map-metric", "WMC", done)));
        steps.add(new Step("metric-help", true, this::metricHelp));
        steps.add(new Step("profiles-dialog", true, this::profilesDialog));
        steps.add(new Step("threshold-copy-name", true, this::thresholdCopyName));
        steps.add(new Step("threshold-editor-copy", true, this::thresholdEditorOfCopy));
        steps.add(new Step("threshold-editor", true, this::thresholdEditor));
        steps.add(new Step("empty-tool-window", true, this::emptyToolWindow));
        steps.add(new Step("current-file", true, done -> currentFile("current-file", done)));
        steps.add(new Step("current-file-side", true, this::currentFileAtTheSide));
        steps.add(new Step("new-code", true, this::newCode));
        steps.add(new Step("my-changes", true, this::myChanges));
        steps.add(new Step("commit-check", true, this::commitCheck));
        steps.add(new Step("comparison", true, this::comparison));
        steps.add(new Step("baseline", true, this::baseline));
        steps.add(new Step("summary-smells", true, this::summarySmells));
        steps.add(new Step("excluded-code", true, this::excludedCode));
        steps.add(new Step("excluded-notification", true, this::excludedNotification));
        steps.add(new Step("first-steps", true, this::firstSteps));
        steps.add(new Step("history-evolution", true, this::historyEvolution));
        steps.add(new Step("ide-overview", true, this::ideOverview));
        steps.add(new Step("editor-hints", true, this::editorHints));
        steps.add(new Step("hint-tooltip", true, this::hintTooltip));
        steps.add(new Step("value-breakdown", true, this::valueBreakdown));
        steps.add(new Step("value-in-code", true, this::valueInCode));
        steps.add(new Step("linked-metric-help", true, this::linkedMetricHelp));
        // Last: once the settings window had been open, a later calculation never finished
        steps.add(new Step("settings", true, this::settings));
        steps.add(new Step("project-settings", true, this::projectSettings));
        steps.add(new Step("excluded-path", true, this::excludedPath));
        steps.add(new Step("hints-settings", true, this::hintsSettings));
        steps.add(new Step("inspection-settings", true, this::inspectionSettings));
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
        expireNotifications();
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
        // A shot that failed halfway leaves neither changed code nor acceptances behind
        try {
            if (!originals.isEmpty()) {
                restoreCode();
            }
            clearBaseline();
            excludeCode();
        } catch (Throwable t) {
            LOG.warn("Screenshots: cannot put the project back", t);
        }
        // The next run starts in the language of the IDE, whatever that of its shots is
        StauMetroConfig.getInstance().setLanguage(PluginLanguage.AUTO);
        try {
            Files.createDirectories(out);
            Files.write(out.resolve("screenshots.txt"), report, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("Screenshots: cannot write the report", e);
        }
        LOG.info("Screenshots: done\n" + String.join("\n", report));
        // From here, a Swing timer, the IDE cannot save what is open
        ApplicationManager.getApplication().invokeLater(
                () -> ApplicationManager.getApplication().exit(true, true, false), ModalityState.nonModal());
    }

    /// The plugin as it is once installed, whatever the run before left in the sandbox (the layout of the tables, the
    /// profile of the user), but in the language of the shots.
    private void resetPlugin() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        config.loadState(XmlSerializer.deserialize(new Element("component"), StauMetroConfig.class));
        // A new installation, which is not told about an update
        config.noStateLoaded();
        config.setLanguage(language);
        EditorRefresh.restartHighlighting();   // as the settings do: the tab of the current file has its name in it
        clearHistory();
        final MetricsProfileRepository profiles = MetricsProfileRepository.getInstance();
        for (MetricsProfile profile : profiles.getProfiles()) {
            if (!profile.isPrebuilt()) {
                try {
                    profiles.deleteProfile(profile);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        }
    }

    /// What a user of the plugin in that language types
    private @NotNull String typed(@NotNull String english, @NotNull String spanish) {
        return language == PluginLanguage.ES ? spanish : english;
    }

    /// Waits until the IDE has read the files of the project and its own list of JDKs. In a project that it opened
    /// before, it starts with what it remembers and reads them some seconds later: a JDK given to it in between was
    /// lost, and the first editor of the run said that the JDK was missing, with every class of Java as an error.
    private void setUp(@NotNull Runnable done) {
        JpsProjectLoadingManager.getInstance(project).jpsProjectLoaded(
                () -> ApplicationManager.getApplication().invokeLater(() -> {
                    try {
                        setUpLoaded(done);
                    } catch (Throwable t) {
                        fail(current, t);
                    }
                }, ModalityState.nonModal()));   // with any(), as later() has, the IDE lets no one write
    }

    /// The light or the dark theme of the IDE, the JDK the IDE runs on as the JDK of the project, the IDE frame with
    /// only the Stau Metro tool window, the indexing finished and the Git repository of the project registered.
    private void setUpLoaded(@NotNull Runnable done) {
        resetPlugin();
        // Only its own shot has the banner of the first runs
        PropertiesComponent.getInstance(project).setValue(FIRST_STEPS_DONE, true);
        final LafManager lafs = LafManager.getInstance();
        if (lafs.getAutodetect()) {
            lafs.setAutodetect(false);
        }
        final UIThemeLookAndFeelInfo theme = dark ? lafs.getDefaultDarkLaf() : lafs.getDefaultLightLaf();
        if (theme != null && !theme.equals(lafs.getCurrentUIThemeLookAndFeel())) {
            lafs.setCurrentLookAndFeel(theme, false);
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
        // ./gradlew screenshotsProject lays out the sources again before every run, and a run that stopped halfway may
        // have left changed ones behind. The IDE would keep the ones it remembers and ask in a dialog which to keep
        // when the comparison changes them, and the run would hang. Refreshing the directory is not enough: that leaves
        // out the files that the IDE has not loaded in this session
        final VirtualFile projectDir = ProjectUtil.guessProjectDir(project);
        final VirtualFile sources = projectDir == null ? null : projectDir.findChild("src");
        if (sources != null) {
            VfsUtil.markDirtyAndRefresh(false, false, false,
                    VfsUtil.toVirtualFileArray(VfsUtil.collectChildrenRecursively(sources)));
        }
        // No author of the made-up commits over every method of the editor, beside the hints of the plugin
        CodeVisionSettings.getInstance().setProviderEnabled(VcsCodeVisionProvider.id, false);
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
        // The IDE registers the Git repository of the project in the background, and a run shown before has no commits
        later(3000, () -> poll("the indexing and the JDK",
                () -> DumbService.isDumb(project) || !hasJdk() ? null : Boolean.TRUE,
                indexed -> poll("the Git repository", WINDOW_TIMEOUT_MS,
                        () -> ChangeFrequencyCounter.isAvailable(project) ? Boolean.TRUE : null,
                        registered -> done.run())));
    }

    private boolean hasJdk() {
        try (AccessToken ignored = SlowOperations.knownIssue("stau-metro-screenshots")) {
            return ReadAction.compute(() -> JavaPsiFacade.getInstance(project)
                    .findClass(CommonClassNames.JAVA_LANG_OBJECT, GlobalSearchScope.allScope(project))) != null;
        }
    }

    /// Code | Calculate Metrics..., with the quick health check selected
    private void calculateDialog(@NotNull Runnable done) {
        MetricsProfileRepository.getInstance().setSelectedProfile(quickHealthCheck());
        // At the size it opens with, which fits its content: a higher one leaves a gap above the list of profiles
        dialog("calculate-dialog", wrapper("BaseAnalysisActionDialog"), 0, 0, null, done);
        later(0, () -> perform(action("StauMetro.CalculateMetrics"), frame().getRootPane(), ActionPlaces.MAIN_MENU));
    }

    /// Charts... of the class WMC column, on one of its tabs: Distribution, Cumulative or Concentration
    private void charts(@NotNull String name, int tab, @NotNull Runnable done) {
        final JTable table = selectColumn(classTab(), "WMC");
        dialog(name, wrapper("ChartsDialog"), 784, 607, root -> selectTab(root, tab), done);
        later(0, () -> perform(columnMenuItem(table, "ShowChartsAction"), table, PLACE));
    }

    /// The Map tab, colored by the hot spots or by a metric
    ///
    /// @param metric the short name of the metric; null for the hot spots
    private void map(@NotNull String name, @Nullable String metric, @NotNull Runnable done) {
        colorMap(metric, () -> toolWindowTab(mapTab(), name, done));
    }

    /// Selects the Map tab and what colors it, and waits until the map is drawn
    private void colorMap(@Nullable String metric, @NotNull Runnable then) {
        final JTabbedPane tabs = levelTabs();
        tabs.setSelectedIndex(mapTab());
        final JComponent tab = (JComponent) tabs.getSelectedComponent();
        poll("the map", WINDOW_TIMEOUT_MS, () -> UIUtil.findComponentOfType(tab, ComboBox.class), colors -> {
            for (int i = 0; i < colors.getItemCount(); i++) {
                final String color = colors.getItemAt(i).toString();
                if (metric == null ? i == 0 : color.contains("(" + metric + ")")) {
                    colors.setSelectedIndex(i);
                    break;
                }
            }
            poll("the map", WINDOW_TIMEOUT_MS, () -> UIUtil.findComponentsOfType(tab, JPanel.class).stream()
                    .filter(panel -> panel.isShowing() && "TreemapPanel".equals(panel.getClass().getSimpleName()))
                    .findFirst().orElse(null), drawn -> later(SETTLE_MS, then));
        });
    }

    /// Explain This Metric of the first cell of the class WMC column: the help of the metric, with the value of that
    /// row, at the size it opens with
    private void metricHelp(@NotNull Runnable done) {
        final JTable table = selectColumn(classTab(), "WMC");
        dialog("metric-help", wrapper("ExplanationDialog"), 0, 0, null, done);
        later(0, () -> perform(cellMenuItem(table, "ShowExplanationAction"), table, PLACE));
    }

    /// Metrics Profiles..., on the quick health check, with the tree filtered to WMC and WMC selected
    private void profilesDialog(@NotNull Runnable done) {
        MetricsProfileRepository.getInstance().setSelectedProfile(quickHealthCheck());
        final String wmc = Objects.requireNonNull(MetricsProfileRepository.getInstance().getMetric("class.wmc"),
                "No WMC").getDisplayName();
        dialog("profiles-dialog", wrapper("MetricsConfigurationDialog"), 0, 0, root -> {
            final SearchTextField filter = UIUtil.findComponentOfType(root, SearchTextField.class);
            if (filter != null) {
                filter.setText(typed("weighted method", "complejidad ponderada"));
            }
            final JTree tree = UIUtil.findComponentOfType(root, JTree.class);
            if (tree != null) {
                for (int row = 0; row < tree.getRowCount(); row++) {
                    if (String.valueOf(tree.getPathForRow(row).getLastPathComponent())
                            .contains(wmc)) {
                        tree.setSelectionRow(row);
                        tree.requestFocusInWindow();
                        break;
                    }
                }
            }
        }, done);
        later(0, () -> new MetricsConfigurationDialog(project, MetricsProfileRepository.getInstance()).show());
    }

    /// Edit Thresholds... on the class tab of a run of a profile of the user, with WMC selected in the editor
    private void thresholdEditor(@NotNull Runnable done) {
        final MetricsProfile profile;
        try {
            profile = MetricsProfileRepository.getInstance().duplicateProfile(quickHealthCheck(),
                    typed("Team rules", "Reglas del equipo"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        calculate(profile, false, () -> {
            selectColumn(classTab(), "WMC");
            dialog("threshold-editor", wrapper("ThresholdDialog"),
                    0, 0, root -> selectRow(root, "WMC"), () -> {
                        MetricsProfileRepository.getInstance().setSelectedProfile(quickHealthCheck());
                        done.run();
                    });
            later(0, () -> performInToolbar("EditThresholdsAction"));
        });
    }

    /// Edit Thresholds... on the results of a built-in profile, which is read-only: the dialog that asks for the name of
    /// the copy to edit
    private void thresholdCopyName(@NotNull Runnable done) {
        levelTabs().setSelectedIndex(classTab());
        dialog("threshold-copy-name", wrapper("InputDialog"), 0, 0, null, done);
        later(0, () -> performInToolbar("EditThresholdsAction"));
    }

    /// The editor that comes after that dialog, on the copy, with WMC selected. It is cancelled, so no copy is saved
    private void thresholdEditorOfCopy(@NotNull Runnable done) {
        levelTabs().setSelectedIndex(classTab());
        poll("the name of the copy", WINDOW_TIMEOUT_MS, () -> findWindow(wrapper("InputDialog")),
                window -> later(SETTLE_MS, () -> {
                    dialog("threshold-editor-copy", wrapper("ThresholdDialog"), 0, 0, root -> selectRow(root, "WMC"),
                            done);
                    ((RootPaneContainer) window).getRootPane().getDefaultButton().doClick();
                }));
        later(0, () -> performInToolbar("EditThresholdsAction"));
    }

    /// Export Results..., with the format it starts with and its options or, with `formats`, with the list of formats
    /// open
    private void exportDialog(@NotNull String name, boolean formats, @NotNull Runnable done) {
        dialog(name, wrapper("ExportDialog"), 0, 0, formats ? root ->
                Objects.requireNonNull(UIUtil.findComponentOfType(root, ComboBox.class), "No list of formats")
                        .showPopup() : null, done);
        later(0, () -> performInToolbar("ExportAction"));
    }

    /// The Summary with a name in its filter and the choices of Metric open. The filters go when the shot is taken
    private void summaryFilters(@NotNull Runnable done) {
        showTab(0, TOOL_WINDOW_HEIGHT, () -> {
            final JComponent tab = (JComponent) levelTabs().getComponentAt(0);
            final SearchTextField name = Objects.requireNonNull(UIUtil.findComponentOfType(tab, SearchTextField.class),
                    "No filter by name");
            name.setText("Utils");
            final String metric = MetroBundle.message("summary.filter.metric",
                    MetroBundle.message("summary.filter.metric.all"));
            final DropDownLink<?> link = UIUtil.findComponentsOfType(tab, DropDownLink.class).stream()
                    .filter(each -> each.isShowing() && metric.equals(each.getText())).findFirst()
                    .orElseThrow(() -> new IllegalStateException("No link " + metric));
            later(SETTLE_MS, () -> popupOverToolWindow("summary-filters", link::doClick, () -> {
                name.setText("");
                done.run();
            }));
        });
    }

    /// The Summary grouped by package
    private void summaryGroups(@NotNull Runnable done) {
        performInToolbar("ToggleGroupByPackageAction");
        if (!StauMetroConfig.getInstance().isGroupByPackage()) {
            throw new IllegalStateException("Group by Package is still off");
        }
        summary("summary-groups", () -> {
            performInToolbar("ToggleGroupByPackageAction");
            done.run();
        });
    }

    /// The Summary in a tool window at the right side, which has no room for all its columns
    private void summaryAtTheSide(@NotNull Runnable done) {
        final ToolWindowEx window = (ToolWindowEx) toolWindow();
        window.setAnchor(ToolWindowAnchor.RIGHT, null);
        levelTabs().setSelectedIndex(0);
        later(500, () -> window.activate(() -> {
            sizeFrame(1200, 780);
            later(500, () -> {
                window.stretchWidth(SIDE_SUMMARY_WIDTH - window.getDecorator().getWidth());
                later(SETTLE_MS, () -> {
                    paintToolWindow("summary-side", List.of());
                    window.setAnchor(ToolWindowAnchor.BOTTOM, null);
                    later(500, done);
                });
            });
        }));
    }

    /// The banner above the hot spots of the first runs of a project, over a run as large as those are
    private void firstSteps(@NotNull Runnable done) {
        PropertiesComponent.getInstance(project).unsetValue(FIRST_STEPS_DONE);
        closeResults();
        calculate(quickHealthCheck(), false, () -> summary("first-steps", () -> {
            PropertiesComponent.getInstance(project).setValue(FIRST_STEPS_DONE, true);
            done.run();
        }));
    }

    /// The dependency cycle of the first package of its tab, opened with a click on its number
    private void dependencyCycle(@NotNull Runnable done) {
        showTab(tabOf(MetricLevel.PACKAGE), MENU_TOOL_WINDOW_HEIGHT, () -> {
            final JTable packages = selectColumn(tabOf(MetricLevel.PACKAGE), "CycDeps");
            final Rectangle cell = packages.getCellRect(0, packages.getSelectedColumn(), false);
            packages.scrollRectToVisible(cell);
            popupOverToolWindow("dependency-cycle", () -> Popups.click(packages,
                    new Point(cell.x + cell.width - 10, cell.y + cell.height / 2)), done);
        });
    }

    /// What a value of a class counts, opened with a click on its number in the class tab
    ///
    /// @param header of the column of the value
    /// @param opened the rows of the window to open, one after another
    private void classDetail(@NotNull String name, @NotNull String header, @NotNull List<Integer> opened,
                             @NotNull Runnable done) {
        final JFrame frame = frame();
        final Point before = frame.getLocation();
        showTab(classTab(), MENU_TOOL_WINDOW_HEIGHT, () -> {
            // The IDE moves to the left a popup that does not fit in the screen. With the tool window at the edge of
            // the screen, the whole popup is over it, and so in the image
            final Component island = ((ToolWindowEx) toolWindow()).getDecorator();
            final Rectangle screen = ScreenUtil.getScreenRectangle(island);
            final int right = island.getLocationOnScreen().x + island.getWidth() - POPUP_MARGIN;
            frame.setLocation(before.x + screen.x + screen.width - right, before.y);
            later(SETTLE_MS, () -> {
                final JTable classes = selectColumn(classTab(), header);
                final int column = classes.getSelectedColumn();
                selectRowNamed(classes, LINKED_LIST);
                final Rectangle cell = classes.getCellRect(classes.getSelectedRow(), column, false);
                // The row goes near the top, so that the window fits below it
                classes.scrollRectToVisible(new Rectangle(cell.x, cell.y - cell.height, cell.width,
                        classes.getVisibleRect().height));
                Popups.click(classes, new Point(cell.x + cell.width - 10, cell.y + cell.height / 2));
                poll(name, WINDOW_TIMEOUT_MS, () -> Popups.over(frame).stream()
                                .map(popup -> ((RootPaneContainer) popup).getRootPane())
                                .map(root -> UIUtil.findComponentOfType(root, JTree.class))
                                .filter(Objects::nonNull).findFirst().orElse(null),
                        rows -> {
                            opened.forEach(rows::expandRow);
                            popupOverToolWindow(name, () -> { }, () -> {
                                frame.setLocation(before);
                                later(500, done);
                            });
                        });
            });
        });
    }

    /// The menu of a hot spot of the Summary, a class with methods beyond a threshold
    private void hotSpotMenu(@NotNull Runnable done) {
        showTab(0, MENU_TOOL_WINDOW_HEIGHT, () -> {
            final JTable hotSpots = hotSpotTable();
            selectRowNamed(hotSpots, COLLECTION_UTILS);
            final Rectangle cell = hotSpots.getCellRect(hotSpots.getSelectedRow(), 1, true);
            // The row goes near the top, so that the menu fits below it
            hotSpots.scrollRectToVisible(new Rectangle(0, cell.y - cell.height, 1, hotSpots.getVisibleRect().height));
            popupOverToolWindow("hot-spot-menu", () -> Popups.menuClick(hotSpots,
                    new Point(cell.x + cell.width / 2, cell.y + cell.height / 2)), done);
        });
    }

    /// Accept with Its Methods... of a class of the Summary, with a reason typed. It is cancelled, so nothing is accepted
    private void acceptDialog(@NotNull Runnable done) {
        levelTabs().setSelectedIndex(0);
        final JTable hotSpots = hotSpotTable();
        selectRowNamed(hotSpots, COLLECTION_UTILS);
        dialog("accept-dialog", wrapper("InputDialog"), 0, 0, root ->
                Objects.requireNonNull(UIUtil.findComponentOfType(root, JTextField.class), "No field for the reason")
                        .setText(typed("It will be split in version 5", "Se dividirá en la versión 5")), done);
        later(0, () -> perform(hotSpotMenuItem(hotSpots, "baseline.accept.with-methods.action"), hotSpots, PLACE));
    }

    /// The class tab with the name filter in use: how many rows it leaves, and the link that shows them all, which the
    /// shot follows once it is taken
    private void filteredTable(@NotNull Runnable done) {
        final int tab = classTab();
        levelTabs().setSelectedIndex(tab);
        final SearchTextField filter = Objects.requireNonNull(UIUtil.findComponentOfType(
                (JComponent) levelTabs().getComponentAt(tab), SearchTextField.class), "No filter by name");
        filter.setText("Utils");
        final String showAll = MetroBundle.message("ui.rows.show-all");
        poll("the link " + showAll, WINDOW_TIMEOUT_MS, () ->
                UIUtil.findComponentsOfType((JComponent) levelTabs().getComponentAt(tab), ActionLink.class).stream()
                        .filter(link -> link.isShowing() && showAll.equals(link.getText())).findFirst().orElse(null),
                link -> toolWindowTab(tab, "filtered-table", () -> {
                    link.doClick();
                    if (!filter.getText().isEmpty()) {
                        throw new IllegalStateException(showAll + " leaves the filter by name");
                    }
                    done.run();
                }));
    }

    /// A button of the toolbar of the results that opens a menu, with it open over the Summary
    private void toolbarMenu(@NotNull String name, @NotNull String group, @NotNull Runnable done) {
        showTab(0, TOOL_WINDOW_HEIGHT,
                () -> popupOverToolWindow(name, () -> toolbarButton(group).click(), () -> later(SETTLE_MS, done)));
    }

    /// The Baseline button of the toolbar of the results, with its popup open. The project has accepted hot spots, so
    /// that all its items have something to do
    private void baselineMenu(@NotNull Runnable done) {
        final MetricsView view = resultsView();
        ProjectBaseline.getInstance(project).createFrom(view.getCurrentRun(), view.getCurrentProfile());
        showTab(classTab(), TOOL_WINDOW_HEIGHT, () -> popupOverToolWindow("baseline-menu",
                () -> toolbarButton("BaselineGroup").click(), () -> {
                    clearBaseline();
                    later(SETTLE_MS, done);
                }));
    }

    /// The tooltip of a button of the toolbar of the results, with a level tab selected: what the button does and its
    /// shortcut or, when it is disabled, why
    private void toolbarTooltip(@NotNull String name, int tab, @NotNull String action, @NotNull Runnable done) {
        showTab(tab, TOOL_WINDOW_HEIGHT, () -> {
            final ActionButton button = toolbarButton(action);
            popupOverToolWindow(name, () -> Popups.hover(button, new Point(button.getWidth() / 2,
                    button.getHeight() / 2)), () -> {
                        Popups.leave(button);
                        done.run();
                    });
        });
    }

    /// The tool window without results, as in a project where nothing was calculated yet
    private void emptyToolWindow(@NotNull Runnable done) {
        closeResults();
        poll("the tool window without results", WINDOW_TIMEOUT_MS,
                () -> closeableContents().isEmpty() ? Boolean.TRUE : null,
                empty -> toolWindow().activate(() -> sizeToolWindow(EMPTY_TOOL_WINDOW_HEIGHT, 0, () -> {
                    paintToolWindow("empty-tool-window", List.of());
                    done.run();
                })));
    }

    // The tabs with results; the one of the current file is always there, and the one without results comes back by
    // itself
    private @NotNull List<Content> closeableContents() {
        return Stream.of(toolWindow().getContentManager().getContents()).filter(Content::isCloseable).toList();
    }

    private void closeResults() {
        closeableContents().forEach(content -> toolWindow().getContentManager().removeContent(content, true));
    }

    /// The tab of the current file with the values of Flat3Map, open in the editor
    private void currentFile(@NotNull String name, @NotNull Runnable done) {
        withCurrentFile(() -> sizeToolWindow(CURRENT_FILE_TOOL_WINDOW_HEIGHT, 0, () -> {
            paintToolWindow(name, List.of());
            closeFile(currentFileEditor());
            done.run();
        }));
    }

    /// The same tab in a tool window at the right side, narrow and tall, with the whole IDE around it
    private void currentFileAtTheSide(@NotNull Runnable done) {
        toolWindow().setAnchor(ToolWindowAnchor.RIGHT, null);
        later(500, () -> withCurrentFile(() -> {
            sizeFrame(1200, 780);
            later(500, () -> {
                final ToolWindowEx window = (ToolWindowEx) toolWindow();
                window.stretchWidth(SIDE_TOOL_WINDOW_WIDTH - window.getDecorator().getWidth());
                later(SETTLE_MS, () -> {
                    clearErrors();
                    Painter.region(frame().getRootPane(), 0, List.of(), out.resolve("current-file-side.png"));
                    closeFile(currentFileEditor());
                    window.setAnchor(ToolWindowAnchor.BOTTOM, null);
                    later(500, done);
                });
            });
        }));
    }

    /// The tab of the current file with only the code that changed since the last commit
    private void newCode(@NotNull Runnable done) {
        change(this::improveFlat3Map, () -> {
            NewCode.setOn(true);
            withCurrentFile(() -> sizeToolWindow(CURRENT_FILE_TOOL_WINDOW_HEIGHT, 0, () -> {
                paintToolWindow("new-code", List.of());
                NewCode.setOn(false);
                closeFile(currentFileEditor());
                restoreCodeAnd(done);
            }));
        });
    }

    /// The tab My Changes, with a method that got worse, a new one beyond a threshold and one that got better
    private void myChanges(@NotNull Runnable done) {
        closeResults();
        change(this::changeSomeMethods, () -> {
            perform(action("StauMetro.CheckMyChanges"), frame().getRootPane(), PLACE);
            poll("the comparison", WINDOW_TIMEOUT_MS, () -> closeableContents().stream()
                    .flatMap(tab -> UIUtil.findComponentsOfType(tab.getComponent(), JList.class).stream())
                    .filter(list -> list.getModel().getSize() > 0).count() == 2 ? Boolean.TRUE : null,
                    shown -> sizeToolWindow(CURRENT_FILE_TOOL_WINDOW_HEIGHT, 0, () -> {
                        paintToolWindow("my-changes", List.of());
                        closeResults();
                        restoreCodeAnd(done);
                    }));
        });
    }

    /// The Commit tool window, once the check of the metrics has stopped a commit of the same changes
    private void commitCheck(@NotNull Runnable done) {
        StauMetroConfig.getInstance().setCheckBeforeCommit(true);
        change(this::changeSomeMethods, () -> {
            perform(action("CheckinProject"), frame().getRootPane(), PLACE);
            poll("the commit", WINDOW_TIMEOUT_MS, () -> {
                final CommitMessage message = commitPart(CommitMessage.class, each -> true);
                return message == null || commitButton("Commit") == null ? null : message;
            }, message -> {
                message.setText("Iterate over optional values");
                later(SETTLE_MS, () -> {
                    Objects.requireNonNull(commitButton("Commit"), "No button to commit").doClick();
                    poll("the problem", WINDOW_TIMEOUT_MS, () -> commitButton("Commit Anyway"),
                            stopped -> later(SETTLE_MS, () -> {
                                final ToolWindowEx window = (ToolWindowEx) commitWindow();
                                clearErrors();
                                Painter.region(window.getDecorator(), 0, List.of(), out.resolve("commit-check.png"));
                                StauMetroConfig.getInstance().setCheckBeforeCommit(false);
                                message.setText("");
                                window.hide();
                                restoreCodeAnd(done);
                            }));
                });
            });
        });
    }

    private @NotNull ToolWindow commitWindow() {
        return Objects.requireNonNull(ToolWindowManager.getInstance(project).getToolWindow("Commit"), "No Commit window");
    }

    private @Nullable JButton commitButton(@NotNull String text) {
        return commitPart(JButton.class, button -> button.isEnabled() && button.getText() != null
                && UIUtil.removeMnemonic(button.getText()).startsWith(text));
    }

    private <T extends JComponent> @Nullable T commitPart(@NotNull Class<T> type, @NotNull Predicate<T> which) {
        return UIUtil.findComponentsOfType(((ToolWindowEx) commitWindow()).getDecorator(), type).stream()
                .filter(part -> part.isShowing() && which.test(part)).findFirst().orElse(null);
    }

    // The code changes in a write-safe context, which a Swing timer is not
    private void restoreCodeAnd(@NotNull Runnable then) {
        ApplicationManager.getApplication().invokeLater(() -> {
            restoreCode();
            then.run();
        }, ModalityState.nonModal());
    }

    // The caret is in the method with the worst values, so that its row is the selected one
    private void withCurrentFile(@NotNull Runnable then) {
        closeResults();
        final PsiClass map = findClass(FLAT_3_MAP);
        final int worst = method(map, "remove").getTextOffset();
        final Editor editor = openEditor(map, 0);
        editor.getCaretModel().moveToOffset(worst);
        editor.getScrollingModel().scrollToCaret(ScrollType.CENTER);
        toolWindow().activate(null);
        later(500, () -> {
            final ContentManager contents = toolWindow().getContentManager();
            contents.setSelectedContent(Objects.requireNonNull(contents.getContent(0)));
            poll("the values of the file", WINDOW_TIMEOUT_MS,
                    () -> UIUtil.findComponentsOfType(contents.getContent(0).getComponent(), JList.class).stream()
                            .filter(list -> list.getModel().getSize() > 0).count() == 2 ? Boolean.TRUE : null,
                    shown -> later(SETTLE_MS, then));
        });
    }

    private @NotNull Editor currentFileEditor() {
        return Objects.requireNonNull(FileEditorManager.getInstance(project).getSelectedTextEditor());
    }

    /// The Settings window or the dialog with a single page of it, at the least height they can take
    private void settingsDialog(@NotNull String name, @Nullable Consumer<JComponent> prepare, @NotNull Runnable done) {
        dialog(name, wrapper("SettingsDialog").or(window -> window.isShowing() && window instanceof Dialog dialog
                && dialog.getTitle() != null && dialog.getTitle().startsWith("Settings")), 1200, 700, prepare, done);
    }

    /// Settings | Tools | Stau Metro
    private void settings(@NotNull Runnable done) {
        settingsDialog("settings", null, done);
        later(0, () -> ShowSettingsUtil.getInstance().showSettingsDialog(project, StauMetroConfigurable.class));
    }

    /// Settings | Tools | Stau Metro | Project, with some code excluded from the metrics and Share the measurement
    /// options with the project checked, so that the four options can be edited. The dialog is cancelled, and the run
    /// settings file of the project is put back as it was in case it was written
    private void projectSettings(@NotNull Runnable done) {
        excludeCode(FUNCTORS, "**/generated", "src/legacy");
        final Path file = Path.of(Objects.requireNonNull(project.getBasePath(), "No project directory"),
                Project.DIRECTORY_STORE_FOLDER, ProjectRunSettings.FILE_NAME);
        final byte[] before = read(file);
        settingsDialog("project-settings", root -> {
            for (JBCheckBox box : UIUtil.findComponentsOfType(root, JBCheckBox.class)) {
                if (MetroBundle.message("settings.share.run.settings").equals(box.getText()) && box.isShowing()
                        && box.isEnabled() && !box.isSelected()) {
                    box.doClick();
                }
            }
        }, () -> {
            excludeCode();
            restore(file, before);
            done.run();
        });
        later(0, () -> ShowSettingsUtil.getInstance().showSettingsDialog(project,
                ProjectRunSettingsConfigurable.class));
    }

    /// The dialog of Add... in the list of excluded code of those settings, with a path that is not of the project
    private void excludedPath(@NotNull Runnable done) {
        final Predicate<Window> settings = wrapper("SettingsDialog").or(window -> window.isShowing()
                && window instanceof Dialog dialog && dialog.getTitle() != null
                && dialog.getTitle().startsWith("Settings"));
        dialog("excluded-path", wrapper("ExcludedCodeDialog"), 0, 0, root ->
                Objects.requireNonNull(UIUtil.findComponentOfType(root, JTextField.class), "No field for the path")
                        .setText("/opt/legacy"), () -> later(SETTLE_MS, () -> {
                            close(Objects.requireNonNull(findWindow(settings), "No settings"));
                            done.run();
                        }));
        poll("the settings", WINDOW_TIMEOUT_MS, () -> findWindow(settings), window -> later(SETTLE_MS, () -> {
            final CommonActionsPanel buttons = Objects.requireNonNull(UIUtil.findComponentOfType(
                    ((RootPaneContainer) window).getRootPane(), CommonActionsPanel.class), "No buttons of the list");
            perform(Objects.requireNonNull(buttons.getAnActionButton(CommonActionsPanel.Buttons.ADD), "No Add"),
                    buttons, PLACE);
        }));
        later(0, () -> ShowSettingsUtil.getInstance().showSettingsDialog(project,
                ProjectRunSettingsConfigurable.class));
    }

    /// Settings | Editor | Inlay Hints, on the Stau Metro hints of Java, with their options below
    private void hintsSettings(@NotNull Runnable done) {
        settingsDialog("hints-settings", root -> {
            final JTree tree = UIUtil.findComponentsOfType(root, JTree.class).stream()
                    .filter(each -> each instanceof CheckboxTree && each.getSelectionPath() != null).findFirst()
                    .orElseThrow(() -> new IllegalStateException("No hints selected"));
            tree.expandPath(tree.getSelectionPath());
        }, done);
        later(0, () -> InlaySettingsConfigurableKt.showInlaySettings(project, JavaLanguage.INSTANCE,
                model -> "stau.metro.java".equals(model.getId())));
    }

    /// Settings | Editor | Inspections, on the inspection of the plugin, with its options
    private void inspectionSettings(@NotNull Runnable done) {
        settingsDialog("inspection-settings", null, done);
        later(0, () -> EditInspectionToolsSettingsAction.editToolSettings(project,
                InspectionProjectProfileManager.getInstance(project).getCurrentProfile(),
                ThresholdInspection.SHORT_NAME));
    }

    private static byte @Nullable [] read(@NotNull Path file) {
        try {
            return Files.exists(file) ? Files.readAllBytes(file) : null;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // The file as it was, or no file if there was none
    private static void restore(@NotNull Path file, byte @Nullable [] before) {
        try {
            if (before == null) {
                Files.deleteIfExists(file);
            } else if (!java.util.Arrays.equals(before, read(file))) {
                Files.write(file, before);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /// The class tab after Recalculate and Compare, with code changed since the run: IteratorUtils gains a method that
    /// uses new classes, CollectionUtils loses one
    private void comparison(@NotNull Runnable done) {
        closeResults();
        calculate(quickHealthCheck(), false, () -> {
            LOG.info("Screenshots: comparison, changing the code");
            change(this::changeCode, () -> {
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
            });
        });
    }

    /// The Summary of a run after Create Baseline from This Run and a change of the code: IteratorUtils and
    /// CollectionUtils, which were accepted, are hot spots again because they got worse, and the rest is hidden
    private void baseline(@NotNull Runnable done) {
        closeResults();
        calculate(quickHealthCheck(), false, () -> {
            final MetricsView view = resultsView();
            final int accepted = ProjectBaseline.getInstance(project).createFrom(view.getCurrentRun(),
                    view.getCurrentProfile());
            LOG.info("Screenshots: baseline, " + accepted + " values accepted");
            closeResults();
            change(this::worsenCode, () -> calculate(quickHealthCheck(), false,
                    () -> summary("baseline", () -> ApplicationManager.getApplication().invokeLater(() -> {
                        restoreCode();
                        clearBaseline();
                        done.run();
                    }, ModalityState.nonModal()))));
        });
    }

    /// The notification of Create Baseline from This Run, over the IDE frame, in a repository that ignores .idea
    private void baselineCreated(@NotNull Runnable done) {
        final Path gitignore = ignoreIdea();
        BaselineFromRun.create(project, Objects.requireNonNull(resultsView().getCurrentRun()),
                Objects.requireNonNull(resultsView().getCurrentProfile()), true);
        poll("the notification", WINDOW_TIMEOUT_MS, this::notification, notification -> later(1500, () -> {
            clearErrors();
            Painter.region(frame().getRootPane(), 0, List.of(), out.resolve("baseline-created.png"));
            notification.expire();
            restore(gitignore, null);
            clearBaseline();
            later(500, done);
        }));
    }

    /// Set Up Continuous Integration... in a repository that ignores .idea, at the size it opens with
    private void ciDialog(@NotNull Runnable done) {
        final Path gitignore = ignoreIdea();
        dialog("ci-dialog", wrapper("SetUpCiDialog"), 0, 0, null, () -> {
            restore(gitignore, null);
            done.run();
        });
        later(0, () -> perform(action("StauMetro.SetUpCi"), frame().getRootPane(), ActionPlaces.MAIN_MENU));
    }

    // The .gitignore of many projects; the one of the shots has none
    private @NotNull Path ignoreIdea() {
        final Path file = Path.of(Objects.requireNonNull(project.getBasePath())).resolve(".gitignore");
        try {
            return Files.writeString(file, "/build/\n.idea/\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /// The notifications of the plugin that another shot left, over the next one
    private void expireNotifications() {
        Stream.of(NotificationsManager.getNotificationsManager().getNotificationsOfType(Notification.class, project))
                .filter(notification -> notification.getGroupId().equals("Stau Metro")).forEach(Notification::expire);
    }

    private @Nullable Notification notification() {
        final Notification[] shown = NotificationsManager.getNotificationsManager()
                .getNotificationsOfType(Notification.class, project);
        for (final Notification notification : shown) {
            if (notification.getGroupId().equals("Stau Metro") && notification.getBalloon() != null) {
                return notification;
            }
        }
        return null;
    }

    /// The Summary of a run of the design smells profile, which measures the metrics of the Smells column
    private void summarySmells(@NotNull Runnable done) {
        closeResults();
        calculate(prebuiltProfile("design-smells"), false, () -> summary("summary-smells", done));
    }

    /// What Exclude from Metrics says in a repository that ignores .idea, over the Summary of before, which says that
    /// it is
    private void excludedNotification(@NotNull Runnable done) {
        showTab(0, TOOL_WINDOW_HEIGHT, () -> {
            final Path gitignore = ignoreIdea();
            ExcludedCodeChange.exclude(project, List.of(COLLECTIONS + "/trie"));
            poll("the notification", WINDOW_TIMEOUT_MS, this::notification, notification -> later(1500, () -> {
                clearErrors();
                Painter.region(frame().getRootPane(), 0, List.of(), out.resolve("excluded-notification.png"));
                notification.expire();
                restore(gitignore, null);
                excludeCode();
                later(500, done);
            }));
        });
    }

    /// The Summary of a run that leaves out the code that the project excludes from the metrics
    private void excludedCode(@NotNull Runnable done) {
        excludeCode(FUNCTORS);
        calculate(quickHealthCheck(), false, () -> summary("excluded-code", () -> {
            excludeCode();
            done.run();
        }));
    }

    private static final String COLLECTIONS = "src/main/java/org/apache/commons/collections4";
    private static final String FUNCTORS = COLLECTIONS + "/functors";

    /// Makes the project exclude these patterns from the metrics, and no others
    private void excludeCode(@NotNull String... patterns) {
        ProjectRunSettings.getInstance(project).setExcluded(ExcludedCode.of(List.of(patterns)));
    }

    private void clearBaseline() {
        final ProjectBaseline baseline = ProjectBaseline.getInstance(project);
        if (baseline.getAcceptances().isEmpty()) {
            return;
        }
        baseline.remove(baseline.getAcceptances().all().stream().map(Acceptance::key).toList());
    }

    // Two methods beyond their thresholds that CollectionUtils gains, and one it loses, so that the hot spots of the
    // project have a history to draw too
    private static final String TANGLED = """
            public static int %s(final java.util.Collection<?> items, final int from, final int to) {
                int found = 0;
                for (final Object item : items) {
                    if (item instanceof java.util.Collection) {
                        for (final Object inner : (java.util.Collection<?>) item) {
                            if (inner instanceof Number && ((Number) inner).intValue() >= from) {
                                if (((Number) inner).intValue() < to || to < 0) {
                                    found++;
                                } else if (from == to) {
                                    return found;
                                }
                            } else if (inner == null || inner.equals(item)) {
                                found += from > to ? 1 : 2;
                            }
                        }
                    } else if (item != null && item.hashCode() == from || item == items) {
                        found++;
                    }
                }
                return found;
            }""";

    // Methods that IteratorUtils gains and loses run after run, so that its WMC has a history to draw
    private static final String LAST_MATCHING = """
            public static <E> E lastMatching(final java.util.Iterator<E> iterator,
                    final java.util.function.Predicate<? super E> predicate) {
                E last = null;
                while (iterator.hasNext()) {
                    final E element = iterator.next();
                    if (predicate.test(element)) {
                        last = element;
                    }
                }
                return last;
            }""";
    private static final String TAKE_WHILE = """
            public static <E> java.util.List<E> takeWhile(final java.util.Iterator<E> iterator,
                    final java.util.function.Predicate<? super E> predicate, final int limit) {
                final java.util.List<E> taken = new java.util.ArrayList<>();
                while (iterator.hasNext() && taken.size() < limit) {
                    final E element = iterator.next();
                    if (!predicate.test(element)) {
                        break;
                    }
                    taken.add(element);
                }
                return taken;
            }""";

    /// After five runs saved in the history (an empty one at first) while IteratorUtils gains three methods and loses
    /// one, and CollectionUtils two and one: the Summary with the line of the hot spots of the five runs, the list
    /// of the runs to compare with, the chart that a click on the line opens, and Evolution... of the class WMC column
    /// with IteratorUtils selected
    private void historyEvolution(@NotNull Runnable done) {
        clearHistory();
        final List<Runnable> edits = List.of(
                () -> {
                    addMethod(ITERATOR_UTILS, COUNT_DISTINCT);
                    addMethod(COLLECTION_UTILS, TANGLED.formatted("countBetween"));
                },
                () -> {
                    addMethod(ITERATOR_UTILS, LAST_MATCHING);
                    addMethod(COLLECTION_UTILS, TANGLED.formatted("countInside"));
                },
                () -> addMethod(ITERATOR_UTILS, TAKE_WHILE),
                () -> {
                    removeMethod(ITERATOR_UTILS, "countDistinct");
                    removeMethod(COLLECTION_UTILS, "countBetween");
                });
        historyRuns(edits, 0, () -> poll("the hot spots of the last runs", WINDOW_TIMEOUT_MS, this::trendLink,
                link -> summary("summary-trend", () -> popupOverToolWindow("compare-run",
                        () -> performInToolbar("CompareWithRunAction"), () -> hotSpotsEvolution(link, done)))));
    }

    private void hotSpotsEvolution(@NotNull ActionLink link, @NotNull Runnable done) {
        dialog("hot-spots-evolution", wrapper("EvolutionDialog"), 0, 0, null, () -> ApplicationManager.getApplication()
                .invokeLater(() -> columnEvolution(done), ModalityState.nonModal()));
        later(0, link::doClick);
    }

    /// The link of the line of the hot spots of the last runs in the Summary, null while they are being counted
    private @Nullable ActionLink trendLink() {
        final String name = MetroBundle.message("summary.trend.accessible.name", "");
        return UIUtil.findComponentsOfType((JComponent) levelTabs().getComponentAt(0), ActionLink.class).stream()
                .filter(link -> link.isShowing() && link.getAccessibleContext().getAccessibleName().startsWith(name))
                .findFirst().orElse(null);
    }

    private void columnEvolution(@NotNull Runnable done) {
        final JTable table = selectColumn(classTab(), "WMC");
        selectRowNamed(table, ITERATOR_UTILS);
        dialog("history-evolution", wrapper("EvolutionDialog"), 0, 0, null,
                () -> ApplicationManager.getApplication().invokeLater(() -> {
                    restoreCode();
                    done.run();
                }, ModalityState.nonModal()));
        later(0, () -> perform(columnMenuItem(table, "ShowEvolutionAction"), table, PLACE));
    }

    /// A run saved in the history, then each edit followed by another run, the last one left in the tool window
    private void historyRuns(@NotNull List<Runnable> edits, int index, @NotNull Runnable then) {
        closeResults();
        calculate(quickHealthCheck(), true, () -> {
            if (index >= edits.size()) {
                then.run();
            } else {
                change(edits.get(index), () -> historyRuns(edits, index + 1, then));
            }
        });
    }

    private void clearHistory() {
        final Path directory = RunHistory.getInstance(project).getDirectory();
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var files = Files.list(directory)) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".met")).toList()) {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /// The IDE frame, 1200 x 780 without its native title bar, with ListUtils in the editor and the class tab of a
    /// quick health check below
    private void ideOverview(@NotNull Runnable done) {
        closeResults();
        calculate(quickHealthCheck(), false, () -> {
            levelTabs().setSelectedIndex(classTab());
            final PsiClass lists = findClass("org.apache.commons.collections4.ListUtils");
            final Editor editor = openEditor(lists, 59);
            editor.getCaretModel().moveToLogicalPosition(new LogicalPosition(59, 0));
            final ToolWindow window = toolWindow();
            window.show(() -> {
                sizeFrame(1200, 780);
                later(500, () -> stretchToolWindow(300, 0, () -> {
                    editor.getScrollingModel().scrollTo(new LogicalPosition(59, 0), ScrollType.CENTER);
                    later(SETTLE_MS, () -> {
                        clearErrors();
                        Painter.region(frame().getRootPane(), 0, List.of(), out.resolve("ide-overview.png"));
                        done.run();
                    });
                }));
            });
        });
    }

    /// The editor on Flat3Map, with the hint above toString() and its value beyond a threshold. size() has no hint: its
    /// values are far from their thresholds
    private void editorHints(@NotNull Runnable done) {
        flat3Map(editor -> {
            paintEditor(editor, "editor-hints", List.of());
            closeFile(editor);
            done.run();
        });
    }

    /// The same editor with the mouse on the hint: the tooltip says what each value is
    private void hintTooltip(@NotNull Runnable done) {
        flat3Map(editor -> {
            // The editor shows no tooltip while another application is in front, or with the screen locked
            if (!ApplicationManager.getApplication().isActive()) {
                ApplicationActivationStateManager.INSTANCE.updateState(
                        new WindowEvent(frame(), WindowEvent.WINDOW_ACTIVATED));
            }
            Popups.hover(editor.getContentComponent(), firstValueOfHint(editor));
            poll("the tooltip of the hint", WINDOW_TIMEOUT_MS,
                    () -> Popups.over(frame()).isEmpty() && Popups.within(frame()).isEmpty() ? null : Boolean.TRUE,
                    shown -> later(1000, () -> {
                        paintEditor(editor, "hint-tooltip", Popups.over(frame()));
                        Popups.closeAll();
                        closeFile(editor);
                        done.run();
                    }));
        });
    }

    /// What adds up to the cognitive complexity of the hint, which counts the nesting, opened with a click on it
    private void valueBreakdown(@NotNull Runnable done) {
        flat3Map(editor -> openBreakdown(editor, true, links -> {
            paintEditor(editor, "value-breakdown", Popups.over(frame()));
            Popups.closeAll();
            closeFile(editor);
            done.run();
        }));
    }

    /// The same parts written in the code with Show in the Code
    private void valueInCode(@NotNull Runnable done) {
        flat3Map(editor -> openBreakdown(editor, true, links -> {
            links.getFirst().doClick();
            later(SETTLE_MS, () -> {
                HintManager.getInstance().hideAllHints();
                paintEditor(editor, "value-in-code", List.of());
                closeFile(editor);
                done.run();
            });
        }));
    }

    /// Scrolls to toString(), clicks the first or the last value of its hint, and gives the links of the popup that it
    /// opens: Show in the Code and Explain This Metric
    private void openBreakdown(@NotNull Editor editor, boolean cognitive, @NotNull Consumer<List<ActionLink>> then) {
        final int doc = method(findClass(FLAT_3_MAP), "toString").getTextRange().getStartOffset();
        editor.getScrollingModel().scrollVertically(
                editor.offsetToXY(doc).y - 2 * editor.getLineHeight());   // below the sticky line of the class
        later(SETTLE_MS, () -> clickHint(editor, cognitive, then));
    }

    private void clickHint(@NotNull Editor editor, boolean cognitive, @NotNull Consumer<List<ActionLink>> then) {
        final Point at = firstValueOfHint(editor);
        if (cognitive) {
            final Rectangle hint = Objects.requireNonNull(Objects.requireNonNull(
                    editor.getInlayModel().getElementAt(at)).getBounds());
            at.x = hint.x + hint.width / 2;   // the second of the three values
        }
        Popups.click(editor.getContentComponent(), at);
        poll("what adds up to the value", WINDOW_TIMEOUT_MS, () -> {
            for (Window popup : Popups.over(frame())) {
                final List<ActionLink> links = UIUtil.findComponentsOfType(
                        ((RootPaneContainer) popup).getRootPane(), ActionLink.class);
                if (links.size() == 2) {
                    return links;
                }
            }
            return null;
        }, links -> later(SETTLE_MS, () -> then.accept(links)));
    }

    /// The help of a metric opened from the editor, with Explain This Metric in what adds up to the first value of the
    /// hint, after following a link to another metric: Back is enabled
    private void linkedMetricHelp(@NotNull Runnable done) {
        flat3Map(editor -> {
            dialog("linked-metric-help", wrapper("ExplanationDialog"), 0, 0, ScreenshotSession::followMetricLink,
                    () -> {
                        closeFile(editor);
                        done.run();
                    });
            openBreakdown(editor, false, links -> links.getLast().doClick());
        });
    }

    /// Clicks the first link of a help to another metric, which is shown in its place
    private static void followMetricLink(@NotNull JComponent root) {
        final JEditorPane help = Objects.requireNonNull(UIUtil.findComponentOfType(root, JEditorPane.class), "No help");
        final String before = title(SwingUtilities.getWindowAncestor(root));
        final ElementIterator elements = new ElementIterator(help.getDocument());
        for (var element = elements.next(); element != null; element = elements.next()) {
            if (element.isLeaf() && element.getAttributes().getAttribute(HTML.Tag.A) instanceof AttributeSet link
                    && String.valueOf(link.getAttribute(HTML.Attribute.HREF)).startsWith("metric:")) {
                try {
                    final Rectangle2D at = help.modelToView2D(element.getStartOffset() + 1);
                    Popups.click(help, new Point((int) at.getCenterX(), (int) at.getCenterY()));
                } catch (BadLocationException e) {
                    throw new IllegalStateException(e);
                }
                if (before.equals(title(SwingUtilities.getWindowAncestor(root)))) {
                    throw new IllegalStateException("The link does not open another metric");
                }
                return;
            }
        }
        throw new IllegalStateException("No link to another metric in the help of " + before);
    }

    /// Opens Flat3Map in the editor, alone in the IDE frame, and scrolls to size() and toString() once the IDE has
    /// highlighted the file: the hints it shows before may be those it remembers of another run, in another language
    private void flat3Map(@NotNull Consumer<Editor> then) {
        toolWindow().hide();
        final PsiClass map = findClass(FLAT_3_MAP);
        final PsiMethod size = method(map, "size");
        final VirtualFile file = map.getContainingFile().getVirtualFile();
        final AtomicBoolean highlighted = new AtomicBoolean();
        final MessageBusConnection connection = project.getMessageBus().connect();
        connection.subscribe(DaemonCodeAnalyzer.DAEMON_EVENT_TOPIC, new DaemonCodeAnalyzer.DaemonListener() {
            @Override
            public void daemonFinished(@NotNull Collection<? extends FileEditor> editors) {
                if (editors.stream().anyMatch(editor -> file.equals(editor.getFile()))) {
                    highlighted.set(true);
                }
            }
        });
        final Editor editor = openEditor(map, 0);
        final Document document = editor.getDocument();
        final int top = document.getLineNumber(size.getTextRange().getStartOffset());
        poll("the hints and the inspection", () -> highlighted.get() && hasProblem(document)
                && !editor.getInlayModel().getBlockElementsInRange(0, document.getTextLength()).isEmpty()
                ? Boolean.TRUE : null, found -> {
                    connection.disconnect();
                    sizeComponent(editor.getComponent(), 984, 600, 0, () -> {
                        editor.getCaretModel().moveToLogicalPosition(new LogicalPosition(top, 0));
                        // A line above the doc comment of size(), under the sticky line of the class
                        editor.getScrollingModel().scrollVertically(editor.logicalPositionToXY(
                                new LogicalPosition(Math.max(0, top - 3), 0)).y);
                        later(SETTLE_MS, () -> then.accept(editor));
                    });
                });
    }

    /// Whether the inspection of the plugin has marked something in the document
    private boolean hasProblem(@NotNull Document document) {
        for (RangeHighlighter highlighter :
                DocumentMarkupModel.forDocument(document, project, true).getAllHighlighters()) {
            final HighlightInfo info = HighlightInfo.fromRangeHighlighter(highlighter);
            if (info != null && ThresholdInspection.SHORT_NAME.equals(info.getInspectionToolId())) {
                return true;
            }
        }
        return false;
    }

    /// Where the first value of the hint above Flat3Map.toString() is, in the component of the editor
    private @NotNull Point firstValueOfHint(@NotNull Editor editor) {
        final int offset = method(findClass(FLAT_3_MAP), "toString").getModifierList().getTextRange().getStartOffset();
        for (Inlay<?> inlay : editor.getInlayModel().getBlockElementsInRange(offset, offset)) {
            final Rectangle bounds = inlay.getBounds();
            if (bounds != null && inlay.getRenderer().getClass().getSimpleName().startsWith("Declarative")) {
                return new Point(editor.offsetToXY(offset).x + JBUI.scale(16), (int) bounds.getCenterY());
            }
        }
        throw new IllegalStateException("No hint above Flat3Map.toString()");
    }

    private static @NotNull PsiMethod method(@NotNull PsiClass type, @NotNull String name) {
        final PsiMethod[] methods = type.findMethodsByName(name, false);
        if (methods.length == 0) {
            throw new IllegalStateException("No " + type.getName() + '.' + name + "()");
        }
        return methods[0];
    }

    private void paintEditor(@NotNull Editor editor, @NotNull String name, @NotNull List<Window> popups) {
        clearErrors();
        Painter.region(editor.getComponent(), 0, popups, out.resolve(name + ".png"));
    }

    private void closeFile(@NotNull Editor editor) {
        FileEditorManager.getInstance(project).closeFile(editor.getVirtualFile());
    }

    // The text of the files the shots change, as they were before
    private final Map<Document, String> originals = new LinkedHashMap<>();
    private static final String ITERATOR_UTILS = "org.apache.commons.collections4.IteratorUtils";
    private static final String COLLECTION_UTILS = "org.apache.commons.collections4.CollectionUtils";
    /// A class with few groups of methods and few coupled classes, which use it, are used by it and both
    private static final String LINKED_LIST = "org.apache.commons.collections4.list.AbstractLinkedList";
    private static final String LIST_UTILS = "org.apache.commons.collections4.ListUtils";
    private static final String FLAT_3_MAP = "org.apache.commons.collections4.map.Flat3Map";

    // Coupled to three more classes of the project, and without Javadoc
    private static final String COUNT_DISTINCT = """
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
            }""";

    // Coupled to one more class of the project, and without Javadoc
    private static final String INVERT = """
            public static <K, V> java.util.Map<V, K> invert(final java.util.Map<K, V> map) {
                if (map == null || map.isEmpty()) {
                    return java.util.Collections.emptyMap();
                }
                return new org.apache.commons.collections4.bidimap.DualHashBidiMap<>(map).inverseBidiMap();
            }""";

    /// IteratorUtils and CollectionUtils get more complex, without depending on more classes
    private void worsenCode() {
        addMethod(ITERATOR_UTILS, LAST_MATCHING);
        addMethod(ITERATOR_UTILS, TAKE_WHILE);
        addMethod(COLLECTION_UTILS, COUNT_NON_EMPTY);
    }

    private static final String COUNT_NON_EMPTY = """
            public static int countNonEmpty(final java.util.Collection<? extends java.util.Collection<?>> collections) {
                if (collections == null) {
                    return 0;
                }
                int count = 0;
                for (final java.util.Collection<?> collection : collections) {
                    if (collection != null && !collection.isEmpty()) {
                        count++;
                    }
                }
                return count;
            }""";

    /// IteratorUtils gains a method that uses new classes, CollectionUtils one more
    private void changeCode() {
        addMethod(ITERATOR_UTILS, COUNT_DISTINCT);
        addMethod(COLLECTION_UTILS, INVERT);
    }

    /// Changes the code in a write-safe context, which a Swing timer is not, once the indexes are ready, and goes on
    /// when they are ready again
    private void change(@NotNull Runnable edit, @NotNull Runnable then) {
        DumbService.getInstance(project).smartInvokeLater(edit, ModalityState.nonModal());
        later(4000, () -> poll("the indexing", () -> DumbService.isDumb(project) ? null : Boolean.TRUE,
                indexed -> then.run()));
    }

    // With many cases, so that it is beyond a threshold from the start
    private static final String KIND_OF = """
            public static String kindOf(final Object object) {
                if (object == null) return "null";
                if (object instanceof java.util.List) return "list";
                if (object instanceof java.util.Set) return "set";
                if (object instanceof java.util.Queue) return "queue";
                if (object instanceof java.util.Collection) return "collection";
                if (object instanceof java.util.Map) return "map";
                if (object instanceof java.util.Iterator) return "iterator";
                if (object instanceof java.util.Enumeration) return "enumeration";
                if (object instanceof Iterable) return "iterable";
                if (object instanceof Object[]) return "array";
                return object.getClass().isArray() ? "primitives" : "other";
            }""";

    /// IteratorUtils.getIterator() gets one more case, ListUtils a method with many and Flat3Map.containsKey() loses one
    private void changeSomeMethods() {
        replace(ITERATOR_UTILS, "        if (obj instanceof Dictionary) {\n", """
                        if (obj instanceof java.util.Optional) {
                            return singletonIterator(((java.util.Optional<?>) obj).orElse(null));
                        }
                        if (obj instanceof Dictionary) {
                """);
        addMethod(LIST_UTILS, KIND_OF);
        improveFlat3Map();
    }

    private void improveFlat3Map() {
        replace(FLAT_3_MAP, """
                        if (delegateMap != null) {
                            return delegateMap.containsKey(key);
                        }
                """, "");
    }

    private void replace(@NotNull String className, @NotNull String text, @NotNull String with) {
        final PsiClass changed = findClass(className);
        final Document document = Objects.requireNonNull(
                PsiDocumentManager.getInstance(project).getDocument(changed.getContainingFile()));
        final int start = document.getText().indexOf(text);
        if (start < 0) {
            throw new IllegalStateException(className + " does not have: " + text);
        }
        edit(changed, () -> document.replaceString(start, start + text.length(), with));
    }

    private void addMethod(@NotNull String className, @NotNull String text) {
        final PsiClass changed = findClass(className);
        edit(changed, () -> changed.add(JavaPsiFacade.getElementFactory(project).createMethodFromText(text, changed)));
    }

    private void removeMethod(@NotNull String className, @NotNull String name) {
        final PsiClass changed = findClass(className);
        edit(changed, () -> {
            for (PsiMethod method : changed.findMethodsByName(name, false)) {
                method.delete();
            }
        });
    }

    // Remembers the text of the file the first time it changes, changes it, and saves it
    private void edit(@NotNull PsiClass changed, @NotNull Runnable change) {
        final Document document = PsiDocumentManager.getInstance(project).getDocument(changed.getContainingFile());
        if (document != null) {
            originals.putIfAbsent(document, document.getText());
        }
        WriteCommandAction.runWriteCommandAction(project, change);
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

    private @NotNull PsiClass findClass(@NotNull String name) {
        final PsiClass found;
        // On the EDT, as a user's action would; the IDE would report the index lookup as a slow operation
        try (AccessToken ignored = SlowOperations.knownIssue("stau-metro-screenshots")) {
            found = JavaPsiFacade.getInstance(project).findClass(name, GlobalSearchScope.projectScope(project));
        }
        if (found == null) {
            throw new IllegalStateException(name + " is not in the project");
        }
        return found;
    }

    /// Opens the file of the class in the editor, with the caret on that line
    private @NotNull Editor openEditor(@NotNull PsiClass type, int line) {
        final Editor editor = FileEditorManager.getInstance(project).openTextEditor(
                new OpenFileDescriptor(project, type.getContainingFile().getVirtualFile(), line, 0), true);
        if (editor == null) {
            throw new IllegalStateException("Cannot open " + type.getQualifiedName());
        }
        return editor;
    }

    // ------------------------------------------------------------------------------------------------ runs and tabs

    private static @NotNull MetricsProfile quickHealthCheck() {
        return prebuiltProfile(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
    }

    private static @NotNull MetricsProfile prebuiltProfile(@NotNull String id) {
        final MetricsProfile profile = MetricsProfileRepository.getInstance().getPrebuiltProfile(id);
        if (profile == null) {
            throw new IllegalStateException("No prebuilt profile " + id);
        }
        return profile;
    }

    /// Calculates the profile over the whole project, as Calculate Metrics does, and waits for the results tab; with
    /// `history`, saves the run in the history of the project, as Calculate Metrics does too. Repeat Last Calculation
    /// can repeat it
    private void calculate(@NotNull MetricsProfile profile, boolean history, @NotNull Runnable then) {
        final AnalysisScope scope = new AnalysisScope(project);
        LastCalculation.getInstance(project).remember(scope, profile);
        final MetricsRun run = new MetricsRun();
        new MetricsRunner(project, scope) {
            private boolean finished;

            @Override
            public void onFinish() {
                finished = true;
                run.setOrigin(profile, scope);
                if (history) {
                    try {
                        RunHistory.getInstance(project).save(run);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }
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
        return tabOf(MetricLevel.CLASS);
    }

    private int tabOf(@NotNull MetricLevel level) {
        final JTabbedPane tabs = levelTabs();
        for (int i = 0; i < tabs.getTabCount(); i++) {
            if (tabs.getTitleAt(i).equals(LevelNames.tabName(level))) {
                return i;
            }
        }
        throw new IllegalStateException("No tab " + level + " in the results");
    }

    private int mapTab() {
        final int tab = levelTabs().indexOfTab(MetroBundle.message("map.tab"));
        if (tab < 0) {
            throw new IllegalStateException("No map tab in the results");
        }
        return tab;
    }

    /// Paints the Summary once it shows the commits of the hot spots, which are counted after the results are shown
    private void summary(@NotNull String name, @NotNull Runnable done) {
        final String commits = MetroBundle.message("summary.column.commits");
        poll("the commits of the hot spots", WINDOW_TIMEOUT_MS, () -> {
            final JComponent tab = (JComponent) levelTabs().getComponentAt(0);
            for (JTable table : UIUtil.findComponentsOfType(tab, JTable.class)) {
                for (int column = 0; column < table.getColumnCount(); column++) {
                    if (commits.equals(table.getColumnName(column))) {
                        return Boolean.TRUE;
                    }
                }
            }
            return null;
        }, counted -> toolWindowTab(0, name, done));
    }

    /// Selects a level tab and paints the tool window, sized as the published images
    private void toolWindowTab(int tab, @NotNull String name, @NotNull Runnable done) {
        toolWindowTab(tab, TOOL_WINDOW_HEIGHT, name, done);
    }

    private void toolWindowTab(int tab, int height, @NotNull String name, @NotNull Runnable done) {
        showTab(tab, height, () -> {
            paintToolWindow(name, List.of());
            done.run();
        });
    }

    /// Selects a level tab and gives the tool window that height and the width of the published images
    private void showTab(int tab, int height, @NotNull Runnable then) {
        levelTabs().setSelectedIndex(tab);
        toolWindow().activate(() -> {
            // The toolbar has the actions of the tab, such as Columns, and those of a comparison, such as Show Only
            // Changed Rows, once it updates, which it does not do by itself while nobody touches the IDE
            resultsToolbar().updateActionsAsync();
            sizeToolWindow(height, 0, then);
        });
    }

    private void paintToolWindow(@NotNull String name, @NotNull List<Window> popups) {
        clearErrors();
        Painter.region(((ToolWindowEx) toolWindow()).getDecorator(), 0, popups, out.resolve(name + ".png"));
    }

    /// Opens a popup, a menu or a tooltip over the tool window, paints both and closes it
    private void popupOverToolWindow(@NotNull String name, @NotNull Runnable open, @NotNull Runnable done) {
        open.run();
        poll(name, WINDOW_TIMEOUT_MS, () -> Popups.over(frame()).isEmpty()
                && MenuSelectionManager.defaultManager().getSelectedPath().length == 0 ? null : Boolean.TRUE,
                shown -> later(SETTLE_MS, () -> {
                    paintToolWindow(name, Popups.over(frame()));
                    Popups.closeAll();
                    later(500, done);
                }));
    }

    /// Resizes the IDE frame and stretches the tool window until its island has that height and the width of the
    /// published images
    private void sizeToolWindow(int height, int attempt, @NotNull Runnable then) {
        final ToolWindow window = toolWindow();
        final JComponent island = ((ToolWindowEx) window).getDecorator();
        final int dw = TOOL_WINDOW_WIDTH - island.getWidth();
        final int dh = height - island.getHeight();
        if (dw == 0 && dh == 0 || attempt >= 8) {
            if (dw != 0 || dh != 0) {
                LOG.warn("Screenshots: the tool window is " + island.getWidth() + " x " + island.getHeight());
            }
            // The header can still leave out a tab that had no room when the tool window was at the side
            UIUtil.uiTraverser(island).forEach(Component::invalidate);
            island.validate();
            later(SETTLE_MS, then);
            return;
        }
        final JFrame frame = frame();
        frame.setSize(frame.getWidth() + dw, frame.getHeight());
        if (dh != 0) {
            ((ToolWindowEx) window).stretchHeight(dh);
        }
        later(500, () -> sizeToolWindow(height, attempt + 1, then));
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

    /// The item of that class in the menu of the selected column, which is the menu the plugin itself builds
    private @NotNull AnAction columnMenuItem(@NotNull JTable table, @NotNull String simpleClassName) {
        try {
            final Class<?> menuClass = Class.forName("stau.metro.ui.results.ColumnMenu", true,
                    MetricsView.class.getClassLoader());
            final Method create = menuClass.getDeclaredMethod("create", Project.class, JTable.class, int.class);
            create.setAccessible(true);
            final AnAction item = itemOf(
                    (DefaultActionGroup) create.invoke(null, project, table, table.getSelectedColumn()),
                    simpleClassName);
            if (item != null) {
                return item;
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot build the menu of the column", e);
        }
        throw new IllegalStateException("No " + simpleClassName + " in the menu of the column");
    }

    /// The item of that class in the menu of the selected cell, the one the plugin itself builds for a right click on
    /// it: its items know the row, which those of the menu of the header do not
    private static @NotNull AnAction cellMenuItem(@NotNull JTable table, @NotNull String simpleClassName) {
        try {
            for (MouseListener listener : table.getMouseListeners()) {
                if (!"MetricTableMouseListener".equals(listener.getClass().getSimpleName())) {
                    continue;
                }
                final Method menu = listener.getClass().getDeclaredMethod("menu", int.class, int.class);
                menu.setAccessible(true);
                final AnAction item = itemOf((DefaultActionGroup) menu.invoke(listener, table.getSelectedRow(),
                        table.getSelectedColumn()), simpleClassName);
                if (item != null) {
                    return item;
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot build the menu of the cell", e);
        }
        throw new IllegalStateException("No " + simpleClassName + " in the menu of the cell");
    }

    private @NotNull JTable hotSpotTable() {
        return UIUtil.findComponentsOfType((JComponent) levelTabs().getComponentAt(0), JTable.class).stream()
                .filter(table -> "HotSpotTable".equals(table.getClass().getSimpleName())).findFirst()
                .orElseThrow(() -> new IllegalStateException("No hot spots in the Summary"));
    }

    /// The item with that text in the menu of the selected hot spot, the one the plugin itself builds for a right click
    /// on it
    private static @NotNull AnAction hotSpotMenuItem(@NotNull JTable hotSpots,
                                                     @PropertyKey(resourceBundle = MetroBundle.BUNDLE)
                                                     @NonNls @NotNull String key) {
        final String text = MetroBundle.message(key);
        try {
            final Method menu = hotSpots.getClass().getDeclaredMethod("menu", int.class, Point.class);
            menu.setAccessible(true);
            for (AnAction item : ((DefaultActionGroup) menu.invoke(hotSpots, hotSpots.getSelectedRow(), new Point()))
                    .getChildActionsOrStubs()) {
                if (text.equals(item.getTemplatePresentation().getText())) {
                    return item;
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot build the menu of the hot spot", e);
        }
        throw new IllegalStateException("No " + text + " in the menu of the hot spot");
    }

    private static @Nullable AnAction itemOf(@NotNull DefaultActionGroup menu, @NotNull String simpleClassName) {
        for (AnAction item : menu.getChildActionsOrStubs()) {
            if (simpleClassName.equals(item.getClass().getSimpleName())) {
                return item;
            }
        }
        return null;
    }

    /// Selects the first row of the table whose element ends with that name, keeping the selected column
    private static void selectRowNamed(@NotNull JTable table, @NotNull String name) {
        for (int row = 0; row < table.getRowCount(); row++) {
            for (int column = 0; column < table.getColumnCount(); column++) {
                if (String.valueOf(table.getValueAt(row, column)).endsWith(name)) {
                    table.setRowSelectionInterval(row, row);
                    table.scrollRectToVisible(table.getCellRect(row, 0, true));
                    return;
                }
            }
        }
        throw new IllegalStateException("No row " + name);
    }

    /// Gives the root pane of the IDE frame that size, whatever its native title bar takes
    private void sizeFrame(int width, int height) {
        final JFrame frame = frame();
        frame.setExtendedState(Frame.NORMAL);
        final JComponent root = frame.getRootPane();
        frame.setSize(width + frame.getWidth() - root.getWidth(), height + frame.getHeight() - root.getHeight());
        frame.validate();
    }

    /// Stretches the tool window until its island has that height, keeping the size of the IDE frame
    private void stretchToolWindow(int height, int attempt, @NotNull Runnable then) {
        final ToolWindow window = toolWindow();
        final int dh = height - ((ToolWindowEx) window).getDecorator().getHeight();
        if (dh == 0 || attempt >= 8) {
            later(SETTLE_MS, then);
            return;
        }
        ((ToolWindowEx) window).stretchHeight(dh);
        later(500, () -> stretchToolWindow(height, attempt + 1, then));
    }

    /// Resizes the IDE frame until the component has that size
    private void sizeComponent(@NotNull JComponent component, int width, int height, int attempt,
                               @NotNull Runnable then) {
        final int dw = width - component.getWidth();
        final int dh = height - component.getHeight();
        if (dw == 0 && dh == 0 || attempt >= 8) {
            if (dw != 0 || dh != 0) {
                LOG.warn("Screenshots: the component is " + component.getWidth() + " x " + component.getHeight());
            }
            later(SETTLE_MS, then);
            return;
        }
        final JFrame frame = frame();
        frame.setSize(frame.getWidth() + dw, frame.getHeight() + dh);
        frame.validate();
        later(500, () -> sizeComponent(component, width, height, attempt + 1, then));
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

    /// Performs an action of the toolbar of the results, as a click on its button would
    private void performInToolbar(@NotNull String simpleClassName) {
        final ActionToolbar toolbar = resultsToolbar();
        perform(toolbarAction(toolbar, simpleClassName), toolbar.getComponent(), PLACE);
    }

    /// The button of an action in the toolbar of the results
    private @NotNull ActionButton toolbarButton(@NotNull String simpleClassName) {
        return UIUtil.findComponentsOfType(resultsToolbar().getComponent(), ActionButton.class).stream()
                .filter(button -> button.isShowing()
                        && simpleClassName.equals(button.getAction().getClass().getSimpleName())).findFirst()
                .orElseThrow(() -> new IllegalStateException("No button " + simpleClassName + " in the results toolbar"));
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

    /// Waits for a window, gives it that size (0 x 0 keeps its own), prepares its content, paints it, with the popups
    /// open over it, and closes it. The focus is cleared before preparing, so that only what `prepare` focuses shows a
    /// focus ring. A window that cannot be prepared is not painted: its image would be of something else.
    private void dialog(@NotNull String name, @NotNull Predicate<Window> which, int width, int height,
                        @Nullable Consumer<JComponent> prepare, @NotNull Runnable done) {
        poll(name, WINDOW_TIMEOUT_MS, () -> findWindow(which), window -> {
            LOG.info("Screenshots: " + name + " opens at " + window.getWidth() + " x " + window.getHeight());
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
                    close(window);
                    fail(name, t);
                    return;
                }
                later(SETTLE_MS, () -> {
                    LOG.info("Screenshots: " + name + " is " + window.getWidth() + " x " + window.getHeight());
                    // A window does not get smaller than its minimum size, which its content sets
                    if (width > 0 && height > 0 && (window.getWidth() != width || window.getHeight() != height)) {
                        LOG.warn("Screenshots: " + name + " is not " + width + " x " + height + ": its minimum size is "
                                + window.getMinimumSize().width + " x " + window.getMinimumSize().height);
                    }
                    clearErrors();
                    final List<Window> popups = Popups.over(window);
                    Painter.window(window, title(window), popups, out.resolve(name + ".png"));
                    if (!popups.isEmpty()) {
                        Popups.closeAll();
                    }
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

    /// Forgets the errors the IDE has logged, so that no "IDE error occurred" balloon covers a shot; they stay in
    /// idea.log
    private static void clearErrors() {
        MessagePool.getInstance().clearErrors();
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
        throw new IllegalStateException("No row with " + text);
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
