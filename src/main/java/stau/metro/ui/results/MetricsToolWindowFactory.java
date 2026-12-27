package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootEvent;
import com.intellij.openapi.roots.ModuleRootListener;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.content.ContentManagerEvent;
import com.intellij.ui.content.ContentManagerListener;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.jps.model.java.JavaModuleSourceRootTypes;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.MeasureProject;
import stau.metro.ui.file.CurrentFileTab;
import stau.metro.update.WhatsNewAction;

import java.util.List;

/**
 * The tool window of the plugin, declared in plugin.xml. It is available from the start in a project with Java or Kotlin
 * sources, with Calculate Metrics... in its header. Its first tab, which is always there, is that of the current file
 * ({@link CurrentFileTab}); after it goes an {@link EmptyResultsPanel} until there are results, and then those of each
 * calculation, added by {@link MetricsView}. In any other project it is available only while it has results.
 */
public final class MetricsToolWindowFactory implements ToolWindowFactory, DumbAware {

    @Override
    public void init(@NotNull ToolWindow toolWindow) {
        toolWindow.setStripeTitle(MetroBundle.message("toolwindow.title"));
        toolWindow.setTitle(MetroBundle.message("toolwindow.title"));
        // Unlike the old ContentManagerWatcher there is no split/unsplit guard: the plugin never splits contents
        toolWindow.getContentManager().addContentManagerListener(new ContentManagerListener() {
            @Override
            public void contentAdded(@NotNull ContentManagerEvent event) {
                if (EmptyState.isResults(event.getContent())) {
                    toolWindow.setAvailable(true);
                }
            }

            @Override
            public void contentRemoved(@NotNull ContentManagerEvent event) {
                if (EmptyState.isResults(event.getContent())) {
                    refreshAvailability(toolWindow);
                }
            }
        });
        // A project that gets its Java or Kotlin sources after it is opened, for instance when Gradle imports it
        toolWindow.getProject().getMessageBus().connect(toolWindow.getDisposable())
                .subscribe(ModuleRootListener.TOPIC, new ModuleRootListener() {
                    @Override
                    public void rootsChanged(@NotNull ModuleRootEvent event) {
                        rootsChangedIn(toolWindow);
                    }
                });
    }

    /// The workspace model may announce changed roots from a background thread, and the tool window is touched on
    /// the EDT only.
    static void rootsChangedIn(@NotNull ToolWindow toolWindow) {
        if (ApplicationManager.getApplication().isDispatchThread()) {
            refreshAvailability(toolWindow);
        } else {
            // dropped if the project closes before it runs
            ApplicationManager.getApplication().invokeLater(() -> refreshAvailability(toolWindow),
                    toolWindow.getProject().getDisposed());
        }
    }

    @Override
    public boolean shouldBeAvailable(@NotNull Project project) {
        return hasJavaOrKotlinSources(project);
    }

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        toolWindow.setTitleActions(List.of(new NewCalculationAction()));
        CurrentFileTab.addTo(toolWindow);
        toolWindow.setAdditionalGearActions(menu());
        // Each calculation adds its own content
        EmptyState.keepIn(toolWindow);
    }

    /// What is always at hand in the menu of the tool window, whatever its tabs show: to measure the project, as the
    /// button of the empty tab goes with the first results, the job of continuous integration and what is new.
    static @NotNull DefaultActionGroup menu() {
        final ActionManager actions = ActionManager.getInstance();
        return new DefaultActionGroup(actions.getAction(MeasureProject.ACTION_ID),
                actions.getAction(BaselineFromRun.SET_UP_CI_ACTION), actions.getAction(WhatsNewAction.ID));
    }

    // Available with results, or in a project with something to measure
    private static void refreshAvailability(@NotNull ToolWindow toolWindow) {
        if (toolWindow.isDisposed()) {
            return;
        }
        final Project project = toolWindow.getProject();
        toolWindow.setAvailable(
                EmptyState.hasResults(toolWindow.getContentManager()) || hasJavaOrKotlinSources(project));
    }

    /// Whether a module of the project has a source root of Java or Kotlin, which share the root types.
    static boolean hasJavaOrKotlinSources(@NotNull Project project) {
        return !project.isDisposed() && ReadAction.computeBlocking(() -> {
            for (final Module module : ModuleManager.getInstance(project).getModules()) {
                if (!ModuleRootManager.getInstance(module).getSourceRoots(JavaModuleSourceRootTypes.SOURCES).isEmpty()) {
                    return true;
                }
            }
            return false;
        });
    }
}
