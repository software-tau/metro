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
import com.intellij.codeInsight.codeVision.settings.CodeVisionSettings;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.hints.VcsCodeVisionProvider;
import com.intellij.diagnostic.MessagePool;
import com.intellij.openapi.application.AccessToken;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.impl.DocumentMarkupModel;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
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
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.content.Content;
import com.intellij.util.SlowOperations;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.frequency.ChangeFrequencyCounter;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;
import stau.metro.run.RunHistory;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.ProjectRunSettingsConfigurable;
import stau.metro.settings.StauMetroConfigurable;
import stau.metro.ui.profile.MetricsConfigurationDialog;
import stau.metro.ui.results.MetricsView;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTree;
import javax.swing.RootPaneContainer;
import javax.swing.Timer;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    // holds the island and the gap around it; a dialog image is the whole window. The height is the one at which the
    // toolbar of the results shows every action, those of a comparison included: in a lower tool window the IDE hides
    // the last ones behind the chevron of the toolbar.
    private static final int TOOL_WINDOW_WIDTH = 984;
    private static final int TOOL_WINDOW_HEIGHT = 500;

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
        steps.add(new Step("quick-health-check", false, done -> calculate(quickHealthCheck(), false, done)));
        steps.add(new Step("summary", true, done -> summary("summary", done)));
        steps.add(new Step("results-table", true, done -> toolWindowTab(classTab(), "results-table", done)));
        steps.add(new Step("charts-distribution", true, done -> charts("charts-distribution", 0, done)));
        steps.add(new Step("charts-cumulative", true, done -> charts("charts-cumulative", 1, done)));
        steps.add(new Step("charts-concentration", true, done -> charts("charts-concentration", 2, done)));
        steps.add(new Step("charts-map", true, done -> charts("charts-map", 3, done)));
        steps.add(new Step("metric-help", true, this::metricHelp));
        steps.add(new Step("profiles-dialog", true, this::profilesDialog));
        steps.add(new Step("threshold-editor", true, this::thresholdEditor));
        steps.add(new Step("comparison", true, this::comparison));
        steps.add(new Step("baseline", true, this::baseline));
        steps.add(new Step("summary-smells", true, this::summarySmells));
        steps.add(new Step("history-evolution", true, this::historyEvolution));
        steps.add(new Step("ide-overview", true, this::ideOverview));
        steps.add(new Step("editor-hints", true, this::editorHints));
        // Last: once the settings window had been open, a later calculation never finished
        steps.add(new Step("settings", true, this::settings));
        steps.add(new Step("project-settings", true, this::projectSettings));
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
        // A shot that failed halfway leaves neither changed code nor acceptances behind
        try {
            if (!originals.isEmpty()) {
                restoreCode();
            }
            clearBaseline();
        } catch (Throwable t) {
            LOG.warn("Screenshots: cannot put the project back", t);
        }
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
    /// Metro tool window, the indexing finished and the Git repository of the project registered.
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
        later(3000, () -> poll("the indexing", () -> DumbService.isDumb(project) ? null : Boolean.TRUE,
                indexed -> poll("the Git repository", WINDOW_TIMEOUT_MS,
                        () -> ChangeFrequencyCounter.isAvailable(project) ? Boolean.TRUE : null,
                        registered -> done.run())));
    }

    /// Code | Calculate Metrics..., with the quick health check selected
    private void calculateDialog(@NotNull Runnable done) {
        MetricsProfileRepository.getInstance().setSelectedProfile(quickHealthCheck());
        // At the size it opens with, which fits its content: a higher one leaves a gap above the list of profiles
        dialog("calculate-dialog", wrapper("BaseAnalysisActionDialog"), 0, 0, null, done);
        later(0, () -> perform(action("StauMetro.CalculateMetrics"), frame().getRootPane(), ActionPlaces.MAIN_MENU));
    }

    /// Charts... of the class WMC column, on one of its tabs: Distribution, Cumulative, Concentration or Map
    private void charts(@NotNull String name, int tab, @NotNull Runnable done) {
        final JTable table = selectColumn(classTab(), "WMC");
        dialog(name, wrapper("ChartsDialog"), 784, 607, root -> selectTab(root, tab), done);
        later(0, () -> perform(columnMenuItem(table, "ShowChartsAction"), table, PLACE));
    }

    /// Learn More... of the class WMC column: the help of the metric
    private void metricHelp(@NotNull Runnable done) {
        final JTable table = selectColumn(classTab(), "WMC");
        dialog("metric-help", wrapper("ExplanationDialog"), 544, 487, null, done);
        later(0, () -> perform(columnMenuItem(table, "ShowExplanationAction"), table, PLACE));
    }

    /// Metrics Profiles..., on the quick health check, with the tree filtered to WMC and WMC selected
    private void profilesDialog(@NotNull Runnable done) {
        MetricsProfileRepository.getInstance().setSelectedProfile(quickHealthCheck());
        dialog("profiles-dialog", wrapper("MetricsConfigurationDialog"), 924, 647, root -> {
            final SearchTextField filter = UIUtil.findComponentOfType(root, SearchTextField.class);
            if (filter != null) {
                filter.setText("weighted method");
            }
            final JTree tree = UIUtil.findComponentOfType(root, JTree.class);
            if (tree != null) {
                for (int row = 0; row < tree.getRowCount(); row++) {
                    if (String.valueOf(tree.getPathForRow(row).getLastPathComponent())
                            .contains("Weighted Method Complexity")) {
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
            final MetricsProfileRepository profiles = MetricsProfileRepository.getInstance();
            profile = profiles.profileExists(USER_PROFILE) ? profiles.getProfileByName(USER_PROFILE)
                    : profiles.duplicateProfile(quickHealthCheck(), USER_PROFILE);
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

    /// Settings | Tools | Stau Metro | Project, with Share the measurement options with the project checked, so that
    /// the four options can be edited. Nothing is applied: the dialog is cancelled, and the run settings file of the
    /// project is put back as it was in case the page wrote it
    private void projectSettings(@NotNull Runnable done) {
        final Path file = Path.of(Objects.requireNonNull(project.getBasePath(), "No project directory"),
                Project.DIRECTORY_STORE_FOLDER, ProjectRunSettings.FILE_NAME);
        final byte[] before = read(file);
        dialog("project-settings", window -> window.isShowing() && window instanceof Dialog dialog
                        && dialog.getTitle() != null && dialog.getTitle().startsWith(SETTINGS_TITLE),
                1200, 620, root -> {
                    for (JBCheckBox box : UIUtil.findComponentsOfType(root, JBCheckBox.class)) {
                        if (MetroBundle.message("settings.share.run.settings").equals(box.getText()) && box.isShowing() && box.isEnabled()
                                && !box.isSelected()) {
                            box.doClick();
                        }
                    }
                }, () -> {
                    restore(file, before);
                    done.run();
                });
        later(0, () -> ShowSettingsUtil.getInstance().showSettingsDialog(project,
                ProjectRunSettingsConfigurable.class));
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
        toolWindow().getContentManager().removeAllContents(true);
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
                        // The toolbar shows the actions of a comparison, such as Show Only Changed Rows, once it
                        // updates, which it does not do by itself while nobody touches the IDE
                        waitForResults(() -> {
                            resultsToolbar().updateActionsAsync();
                            later(SETTLE_MS, () -> toolWindowTab(classTab(), "comparison",
                                    () -> ApplicationManager.getApplication().invokeLater(() -> {
                                        restoreCode();
                                        done.run();
                                    }, ModalityState.nonModal())));
                        });
                    }
                }.execute(profile, run);
            });
        });
    }

    /// The Summary of a run after Create Baseline from This Run and a change of the code: IteratorUtils and
    /// CollectionUtils, which were accepted, are hot spots again because they got worse, and the rest is hidden
    private void baseline(@NotNull Runnable done) {
        toolWindow().getContentManager().removeAllContents(true);
        calculate(quickHealthCheck(), false, () -> {
            final MetricsView view = resultsView();
            final int accepted = ProjectBaseline.getInstance(project).createFrom(view.getCurrentRun(),
                    view.getCurrentProfile());
            LOG.info("Screenshots: baseline, " + accepted + " values accepted");
            toolWindow().getContentManager().removeAllContents(true);
            change(this::worsenCode, () -> calculate(quickHealthCheck(), false,
                    () -> summary("baseline", () -> ApplicationManager.getApplication().invokeLater(() -> {
                        restoreCode();
                        clearBaseline();
                        done.run();
                    }, ModalityState.nonModal()))));
        });
    }

    /// The Summary of a run of the design smells profile, which measures the metrics of the Smells column
    private void summarySmells(@NotNull Runnable done) {
        toolWindow().getContentManager().removeAllContents(true);
        calculate(prebuiltProfile("design-smells"), false, () -> summary("summary-smells", done));
    }

    private void clearBaseline() {
        final ProjectBaseline baseline = ProjectBaseline.getInstance(project);
        if (baseline.getAcceptances().isEmpty()) {
            return;
        }
        baseline.remove(baseline.getAcceptances().all().stream().map(Acceptance::key).toList());
    }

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

    /// Evolution... of the class WMC column with IteratorUtils selected, after five runs saved in the history (an empty
    /// one at first) while the class gains three methods and loses one
    private void historyEvolution(@NotNull Runnable done) {
        clearHistory();
        final List<Runnable> edits = List.of(
                () -> addMethod(ITERATOR_UTILS, COUNT_DISTINCT),
                () -> addMethod(ITERATOR_UTILS, LAST_MATCHING),
                () -> addMethod(ITERATOR_UTILS, TAKE_WHILE),
                () -> removeMethod(ITERATOR_UTILS, "countDistinct"));
        historyRuns(edits, 0, () -> {
            final JTable table = selectColumn(classTab(), "WMC");
            selectRowNamed(table, ITERATOR_UTILS);
            dialog("history-evolution", wrapper("EvolutionDialog"), 784, 600, null,
                    () -> ApplicationManager.getApplication().invokeLater(() -> {
                        restoreCode();
                        done.run();
                    }, ModalityState.nonModal()));
            later(0, () -> perform(columnMenuItem(table, "ShowEvolutionAction"), table, PLACE));
        });
    }

    /// A run saved in the history, then each edit followed by another run, the last one left in the tool window
    private void historyRuns(@NotNull List<Runnable> edits, int index, @NotNull Runnable then) {
        toolWindow().getContentManager().removeAllContents(true);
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
        toolWindow().getContentManager().removeAllContents(true);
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
                        Painter.region(frame().getRootPane(), 0, out.resolve("ide-overview.png"));
                        done.run();
                    });
                }));
            });
        });
    }

    /// The editor on Flat3Map.size() and toString(), with the hints above them and the threshold exceeded by toString()
    private void editorHints(@NotNull Runnable done) {
        toolWindow().hide();
        final PsiClass map = findClass("org.apache.commons.collections4.map.Flat3Map");
        final PsiMethod[] sizes = map.findMethodsByName("size", false);
        if (sizes.length == 0) {
            throw new IllegalStateException("No Flat3Map.size()");
        }
        final Editor editor = openEditor(map, 0);
        final Document document = editor.getDocument();
        final int top = document.getLineNumber(sizes[0].getTextRange().getStartOffset());
        poll("the hints and the inspection", () -> {
            final boolean hints = !editor.getInlayModel().getBlockElementsInRange(0, document.getTextLength()).isEmpty();
            boolean problem = false;
            for (RangeHighlighter highlighter :
                    DocumentMarkupModel.forDocument(document, project, true).getAllHighlighters()) {
                final HighlightInfo info = HighlightInfo.fromRangeHighlighter(highlighter);
                if (info != null && info.getDescription() != null && info.getDescription().contains("beyond the")) {
                    problem = true;
                }
            }
            return hints && problem ? Boolean.TRUE : null;
        }, found -> sizeComponent(editor.getComponent(), 984, 600, 0, () -> {
            editor.getCaretModel().moveToLogicalPosition(new LogicalPosition(top, 0));
            // A line above the doc comment of size(), under the sticky line of the class
            editor.getScrollingModel().scrollVertically(editor.logicalPositionToXY(
                    new LogicalPosition(Math.max(0, top - 3), 0)).y);
            later(SETTLE_MS, () -> {
                clearErrors();
                Painter.region(editor.getComponent(), 0, out.resolve("editor-hints.png"));
                FileEditorManager.getInstance(project).closeFile(map.getContainingFile().getVirtualFile());
                done.run();
            });
        }));
    }

    // The text of the files the shots change, as they were before
    private final Map<Document, String> originals = new LinkedHashMap<>();
    private static final String ITERATOR_UTILS = "org.apache.commons.collections4.IteratorUtils";
    private static final String COLLECTION_UTILS = "org.apache.commons.collections4.CollectionUtils";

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
    /// `history`, saves the run in the history of the project, as Calculate Metrics does too
    private void calculate(@NotNull MetricsProfile profile, boolean history, @NotNull Runnable then) {
        final AnalysisScope scope = new AnalysisScope(project);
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
        final JTabbedPane tabs = levelTabs();
        for (int i = 0; i < tabs.getTabCount(); i++) {
            if (tabs.getTitleAt(i).toLowerCase().startsWith("class")) {
                return i;
            }
        }
        throw new IllegalStateException("No class tab in the results");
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
        levelTabs().setSelectedIndex(tab);
        final ToolWindow window = toolWindow();
        window.activate(() -> sizeToolWindow(0, () -> {
            final JComponent island = ((ToolWindowEx) window).getDecorator();
            clearErrors();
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

    /// The item of that class in the menu of the selected column, which is the menu the plugin itself builds
    private @NotNull AnAction columnMenuItem(@NotNull JTable table, @NotNull String simpleClassName) {
        try {
            final Class<?> menuClass = Class.forName("stau.metro.ui.results.ColumnMenu", true,
                    MetricsView.class.getClassLoader());
            final Method create = menuClass.getDeclaredMethod("create", Project.class, JTable.class, int.class);
            create.setAccessible(true);
            final DefaultActionGroup menu =
                    (DefaultActionGroup) create.invoke(null, project, table, table.getSelectedColumn());
            for (AnAction item : menu.getChildActionsOrStubs()) {
                if (simpleClassName.equals(item.getClass().getSimpleName())) {
                    return item;
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot build the menu of the column", e);
        }
        throw new IllegalStateException("No " + simpleClassName + " in the menu of the column");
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
                    // A window does not get smaller than its minimum size, which its content sets
                    if (width > 0 && height > 0 && (window.getWidth() != width || window.getHeight() != height)) {
                        LOG.warn("Screenshots: " + name + " is not " + width + " x " + height + ": its minimum size is "
                                + window.getMinimumSize().width + " x " + window.getMinimumSize().height);
                    }
                    clearErrors();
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
