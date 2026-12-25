package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.testFramework.TestActionEvent;
import stau.metro.action.ProjectMetricsAction;
import stau.metro.core.MetricLevel;
import stau.metro.settings.MetricDisplaySpecification;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static stau.metro.testutil.Languages.english;
import static stau.metro.testutil.Languages.spanish;

/// U-03: every action of the plugin declares its update thread, and the two toggles of the results toolbar take their
/// texts from the bundle at each update, so that they follow the plugin language.
public class ActionUpdateThreadTest extends MetricsViewTestCase {

    public void testEveryActionOfThePluginDeclaresItsUpdateThread() throws Exception {
        final List<String> withoutDeclaration = new ArrayList<>();
        int checked = 0;
        for (final Class<?> type : pluginClasses()) {
            if (!AnAction.class.isAssignableFrom(type) || type.isInterface()
                    || Modifier.isAbstract(type.getModifiers())) {
                continue;
            }
            checked++;
            final Class<?> declaring = type.getMethod("getActionUpdateThread").getDeclaringClass();
            if (!declaring.getName().startsWith("stau.metro.")) {
                withoutDeclaration.add(type.getName());
            }
        }
        assertTrue("The scan found too few actions: " + checked, checked >= 10);
        assertEmpty(withoutDeclaration);
    }

    public void testTheTogglesFixTheirTextsAtEachUpdate() {
        final MetricsView view = new MetricsView(getProject());
        final AnAction autoscroll = new ToggleAutoscrollAction();
        final AnAction onlyWarnings = new ToggleOnlyWarningsAction(view);
        final AnAction onlyChanged = new ToggleOnlyChangedAction(view);

        spanish(() -> {
            assertEquals("Navegar con un solo clic", updated(autoscroll).getText());
            assertEquals("Mostrar solo las filas fuera de umbral", updated(onlyWarnings).getText());
            assertTrue(updated(autoscroll).getDescription().startsWith("Abrir en el editor"));
            assertTrue(updated(onlyWarnings).getDescription().startsWith("Ocultar, en las tablas, las filas"));
            assertEquals("Mostrar solo las filas cambiadas", updated(onlyChanged).getText());
            assertTrue(updated(onlyChanged).getDescription().startsWith("Ocultar las filas cuyos valores"));
        });
        english(() -> {
            assertEquals("Navigate with Single Click", updated(autoscroll).getText());
            assertEquals("Show Only Rows Beyond a Threshold", updated(onlyWarnings).getText());
            assertTrue(updated(autoscroll).getDescription().startsWith("Open the source"));
            assertTrue(updated(onlyWarnings).getDescription().startsWith("Hide, in the tables, the rows"));
            assertEquals("Show Only Changed Rows", updated(onlyChanged).getText());
            assertTrue(updated(onlyChanged).getDescription().startsWith("Hide the rows whose values"));
        });
    }

    // MTR-168: Show Only Changed Rows is in the toolbar only while the view compares its results
    public void testShowOnlyChangedRowsIsThereOnlyInAComparison() {
        final MetricsView view = new MetricsView(getProject());
        final AnAction onlyChanged = new ToggleOnlyChangedAction(view);
        assertFalse(updated(onlyChanged).isVisible());

        final MetricsDisplay display = view.getMetricsDisplay();
        display.setMetricsResults(new MetricDisplaySpecification(), MetricsDisplayTestCase.cyclomaticRun(23, 12, 4),
                MetricsDisplayTestCase.selectedProfile());
        ResultsUpdates.waitForShown();
        assertFalse(updated(onlyChanged).isVisible());
        display.overlayWithDiff(MetricsDisplayTestCase.cyclomaticRun(23, 11, 4));
        ResultsUpdates.waitForShown();

        assertTrue(updated(onlyChanged).isVisible());
        assertTrue(updated(onlyChanged).isEnabled());
        assertFalse(view.isShowOnlyChanged());
        ((ToggleOnlyChangedAction) onlyChanged).setSelected(TestActionEvent.createTestEvent(onlyChanged), true);
        assertTrue(view.isShowOnlyChanged());
        assertEquals(List.of("A.warning()"), ((MetricTableModel) display.getTable(MetricLevel.METHOD).getModel())
                .rowsNow());

        display.removeDiffOverlay();
        ResultsUpdates.waitForShown();
        assertFalse(updated(onlyChanged).isVisible());
        assertFalse(view.isShowOnlyChanged());
    }

    private static Presentation updated(final AnAction action) {
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event.getPresentation();
    }

    /// The classes of the plugin, whether the tests see them as a folder of classes or as the jar of the sandbox.
    private static List<Class<?>> pluginClasses() throws IOException, URISyntaxException, ClassNotFoundException {
        final ClassLoader loader = ProjectMetricsAction.class.getClassLoader();
        final URL location = ProjectMetricsAction.class.getResource("ProjectMetricsAction.class");
        final List<String> names = new ArrayList<>();
        if (location.getProtocol().equals("jar")) {
            final String path = location.getPath();
            final URI jar = URI.create(path.substring(0, path.indexOf("!/")));
            try (JarFile file = new JarFile(Path.of(jar).toFile())) {
                file.stream().map(JarEntry::getName).forEach(names::add);
            }
        } else {
            // The folder of the compiled classes: four levels above stau/metro/action/ProjectMetricsAction.class
            final Path root = Path.of(location.toURI()).getParent().getParent().getParent().getParent();
            try (Stream<Path> files = Files.walk(root)) {
                files.forEach(file -> names.add(root.relativize(file).toString().replace('\\', '/')));
            }
        }
        final List<Class<?>> classes = new ArrayList<>();
        for (final String name : names) {
            if (name.startsWith("stau/metro/") && name.endsWith(".class")) {
                classes.add(Class.forName(name.substring(0, name.length() - ".class".length()).replace('/', '.'),
                        false, loader));
            }
        }
        return classes;
    }
}
