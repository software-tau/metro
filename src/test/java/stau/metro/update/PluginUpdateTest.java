package stau.metro.update;

import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.xmlb.XmlSerializer;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import org.jetbrains.annotations.NotNull;
import stau.metro.run.PluginVersion;
import stau.metro.settings.StauMetroConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/// Who is told about an update and who is not, from what each IDE has when the plugin starts.
public class PluginUpdateTest extends BasePlatformTestCase {

    // As the platform creates the service, before it reads anything
    private static StauMetroConfig fresh() throws Exception {
        return XmlSerializer.deserialize(JDOMUtil.load("<component/>"), StauMetroConfig.class);
    }

    // The settings as the platform reads them when their file has them
    private static StauMetroConfig saved(String options) throws Exception {
        final StauMetroConfig config = fresh();
        config.loadState(XmlSerializer.deserialize(JDOMUtil.load("<component>" + options + "</component>"),
                StauMetroConfig.class));
        return config;
    }

    private static StauMetroConfig lastVersion(String version) throws Exception {
        return saved("<option name=\"lastVersion\" value=\"" + version + "\"/>");
    }

    // The versions up to 0.1.6 wrote the settings of the user without a version
    public void testTheFirstUpdateIsFromAVersionThatDidNotSayWhichOneItWas() throws Exception {
        final StauMetroConfig config = saved("<option name=\"selectedProfile\" value=\"Mine\"/>");

        assertEquals(new PluginUpdate("0.1.6", "0.2.0"), PluginUpdate.claim(config, "0.2.0"));
        assertEquals("0.2.0", config.getLastVersion());
        assertNull("only once", PluginUpdate.claim(config, "0.2.0"));
        assertEquals(new PluginUpdate("0.2.0", "0.10.0"), PluginUpdate.claim(config, "0.10.0"));
        assertNull(PluginUpdate.claim(config, "0.9.0"));
    }

    // While the version in development has the number of the last one, there is nothing to tell
    public void testTheLastVersionThatDidNotSayItIsNoUpdate() throws Exception {
        final StauMetroConfig config = saved("<option name=\"selectedProfile\" value=\"Mine\"/>");

        assertNull(PluginUpdate.claim(config, "0.1.6"));
        assertEquals("0.1.6", config.getLastVersion());
        assertNotNull(PluginUpdate.claim(config, "0.2.0"));
    }

    public void testANewInstallationIsNoUpdate() throws Exception {
        withHistory(false, () -> {
            final StauMetroConfig config = fresh();
            config.noStateLoaded();

            assertEquals(PluginVersion.get(), config.getLastVersion());
            assertNull(PluginUpdate.claim(config, PluginVersion.get()));
            return null;
        });
    }

    // Who only calculated, and never touched the settings, has a history
    public void testTheHistoryOfAnEarlierVersionTellsAnUpdate() throws Exception {
        withHistory(true, () -> {
            final StauMetroConfig config = fresh();
            config.noStateLoaded();

            assertEquals("", config.getLastVersion());
            assertEquals(new PluginUpdate("0.1.6", "0.2.0"), PluginUpdate.claim(config, "0.2.0"));
            return null;
        });
    }

    // Trying an earlier version and coming back is not another update
    public void testGoingBackAndForthIsNotTold() throws Exception {
        final StauMetroConfig config = lastVersion("0.3.0");

        assertNull(PluginUpdate.claim(config, "0.2.0"));
        assertEquals("0.3.0", config.getLastVersion());
        assertNull(PluginUpdate.claim(config, "0.3.0"));
        assertNotNull(PluginUpdate.claim(config, "0.3.1"));
    }

    public void testAnUnknownVersionChangesNothing() throws Exception {
        final StauMetroConfig config = lastVersion("0.2.0");

        assertNull(PluginUpdate.claim(config, "unknown"));
        assertEquals("0.2.0", config.getLastVersion());
    }

    public void testOnlyOneOfTheProjectsThatOpenAtOnceTellsIt() throws Exception {
        final ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            for (int round = 0; round < 50; round++) {
                final StauMetroConfig config = lastVersion("0.1.7");
                final List<Callable<PluginUpdate>> projects = new ArrayList<>();
                for (int i = 0; i < 8; i++) {
                    projects.add(() -> PluginUpdate.claim(config, "0.2.0"));
                }
                int told = 0;
                for (final Future<PluginUpdate> project : executor.invokeAll(projects)) {
                    told += project.get() == null ? 0 : 1;
                }
                assertEquals(1, told);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    // What is registered is what the platform runs in every project it opens, also in that of the CI command
    public void testTheTestsAndTheCommandAreNeverTold() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        final String before = config.updateLastVersion(last -> "0.0.1");
        try {
            new UpdateActivity().execute(getProject(), new Continuation<>() {
                @Override
                public @NotNull CoroutineContext getContext() {
                    return EmptyCoroutineContext.INSTANCE;
                }

                @Override
                public void resumeWith(@NotNull Object result) {
                }
            });

            assertEquals("0.0.1", config.getLastVersion());
        } finally {
            config.updateLastVersion(last -> before);
        }
    }

    // The history that the other tests left goes aside meanwhile
    private static void withHistory(boolean present, Callable<Void> test) throws Exception {
        final Path history = PathManager.getSystemDir().resolve("stau-metro").resolve("history");
        final Path aside = history.resolveSibling("history-aside");
        final boolean moved = Files.exists(history);
        if (moved) {
            Files.move(history, aside);
        }
        try {
            if (present) {
                Files.createDirectories(history);
            }
            test.call();
        } finally {
            Files.deleteIfExists(history);
            if (moved) {
                Files.move(aside, history);
            }
        }
    }
}
