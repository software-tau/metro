package stau.metro.cli;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.externalSystem.model.DataNode;
import com.intellij.openapi.externalSystem.model.ExternalProjectInfo;
import com.intellij.openapi.externalSystem.model.ProjectKeys;
import com.intellij.openapi.externalSystem.model.ProjectSystemId;
import com.intellij.openapi.externalSystem.model.project.ProjectData;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.util.registry.Registry;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.newvfs.ManagingFS;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.TimeoutUtil;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/// The parts of [HeadlessProject] that can be checked without opening a project: the limit of the time it waits for
/// the project, which builds it imports, the reason of a failed import and the directories it does not load.
public class HeadlessProjectTest extends BasePlatformTestCase {

    // Much longer than any limit of these tests
    private static final long TIMEOUT_MS = 30_000;
    private static final String AWAITED = "the startup activities of a test";

    public void testAWaitThatDoesNotEndStopsAtTheLimit() {
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final ByteArrayOutputStream log = new ByteArrayOutputStream();
        final Throwable failure = inBackground(indicator, () -> {
            final StartupTimeout timeout = timeout(Duration.ofMillis(200), indicator, log);
            return timeout.run(() -> {
                timeout.awaiting(AWAITED);
                HeadlessProject.await(() -> false);
                return null;
            });
        });

        final CommandException timedOut = assertInstanceOf(failure, CommandException.class);
        assertTrue(timedOut.getMessage(), timedOut.getMessage().contains(AWAITED));
        assertTrue(timedOut.getMessage(), timedOut.getMessage().contains("--timeout"));
        // printed once, when the limit passed, and not again by the command
        assertTrue(timedOut.isReported());
        assertEquals(timedOut.getMessage() + System.lineSeparator(), log.toString(StandardCharsets.UTF_8));
    }

    public void testAWaitThatEndsInTimeIsNotCutAfterwards() {
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final ByteArrayOutputStream log = new ByteArrayOutputStream();
        final AtomicInteger polls = new AtomicInteger();
        final Throwable failure = inBackground(indicator, () -> {
            final StartupTimeout timeout = timeout(Duration.ofSeconds(2), indicator, log);
            return timeout.run(() -> {
                timeout.awaiting(AWAITED);
                HeadlessProject.await(() -> polls.incrementAndGet() > 2);
                timeout.disarm();
                return null;
            });
        });

        assertNull(failure);
        TimeoutUtil.sleep(3_000);
        assertFalse(indicator.isCanceled());
        assertEquals("", log.toString(StandardCharsets.UTF_8));
    }

    // The waits end, but the limit passes before they disarm it: the indicator is cancelled, and the command fails
    // with the limit there, where it can still close the project, not later in the calculation
    public void testALimitThatPassesAsTheWaitsEndFailsWhereItIsDisarmed() {
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final ByteArrayOutputStream log = new ByteArrayOutputStream();
        final AtomicBoolean undone = new AtomicBoolean();
        final Throwable failure = inBackground(indicator, () -> {
            final StartupTimeout timeout = timeout(Duration.ofMillis(100), indicator, log);
            return timeout.run(() -> {
                timeout.awaiting(AWAITED);
                // a last wait that ends just after the limit, without seeing the cancellation
                while (!indicator.isCanceled()) {
                    TimeoutUtil.sleep(10);
                }
                try {
                    timeout.disarm();
                } catch (CommandException e) {
                    undone.set(true);
                    throw e;
                }
                return null;
            });
        });

        final CommandException timedOut = assertInstanceOf(failure, CommandException.class);
        assertTrue(timedOut.isReported());
        assertTrue(undone.get());
        assertTrue(indicator.isCanceled());
    }

    // What the cancellation made of a wait (here, a project that did not open) is told as the limit
    public void testAFailureAfterTheLimitIsTheLimit() {
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final ByteArrayOutputStream log = new ByteArrayOutputStream();
        final Throwable failure = inBackground(indicator, () -> {
            final StartupTimeout timeout = timeout(Duration.ofMillis(200), indicator, log);
            return timeout.run(() -> {
                timeout.awaiting(AWAITED);
                try {
                    HeadlessProject.await(() -> false);
                } catch (ProcessCanceledException e) {
                    throw new IllegalStateException("not opened");
                }
                return null;
            });
        });

        final CommandException timedOut = assertInstanceOf(failure, CommandException.class);
        assertTrue(timedOut.getMessage(), timedOut.getMessage().contains(AWAITED));
        assertTrue(timedOut.isReported());
        assertInstanceOf(timedOut.getCause(), IllegalStateException.class);
    }

    // A failure of the command itself, while it undoes what it did and the limit passes, is the one reported
    public void testAFailureBeforeTheLimitIsNotReplacedByIt() {
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final ByteArrayOutputStream log = new ByteArrayOutputStream();
        final Throwable failure = inBackground(indicator, () -> {
            final StartupTimeout timeout = timeout(Duration.ofMillis(100), indicator, log);
            return timeout.run(() -> {
                timeout.awaiting(AWAITED);
                try {
                    throw new IllegalStateException("import failed");
                } catch (IllegalStateException e) {
                    timeout.stop();
                    // closing the project, past the limit
                    TimeoutUtil.sleep(500);
                    throw e;
                }
            });
        });

        assertInstanceOf(failure, IllegalStateException.class);
        assertFalse(indicator.isCanceled());
        assertEquals("", log.toString(StandardCharsets.UTF_8));
    }

    // A cancellation of the command that is not the limit is left as it is
    public void testAnotherCancellationGoesThrough() {
        final ProgressIndicator indicator = new EmptyProgressIndicator();
        final ByteArrayOutputStream log = new ByteArrayOutputStream();
        final Throwable failure = inBackground(indicator, () -> {
            final StartupTimeout timeout = timeout(Duration.ofMinutes(10), indicator, log);
            return timeout.run(() -> {
                timeout.awaiting(AWAITED);
                indicator.cancel();
                HeadlessProject.await(() -> false);
                return null;
            });
        });

        assertInstanceOf(failure, ProcessCanceledException.class);
        assertEquals("", log.toString(StandardCharsets.UTF_8));
    }

    // This thread is the EDT, which does not respond while it waits: the command goes on at the limit
    public void testAProjectThatDoesNotCloseInTimeIsGivenUp() throws Exception {
        final Project project = project(() -> true);
        final Future<?> closing = ApplicationManager.getApplication().executeOnPooledThread(
                () -> HeadlessProject.close(project, Duration.ofMillis(200)));

        closing.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
    }

    // The exit code of the command is the one of the run, whatever a listener of the platform or of a plugin throws
    public void testAFailureToCloseTheProjectIsOnlyLogged() {
        final AtomicBoolean asked = new AtomicBoolean();
        final Project project = project(() -> {
            asked.set(true);
            throw new IllegalStateException("a listener failed");
        });

        assertNull(inBackground(new EmptyProgressIndicator(), () -> {
            HeadlessProject.close(project);
            return null;
        }));
        assertTrue(asked.get());
    }

    // A project that is only asked its name and whether it is closed already
    private static Project project(BooleanSupplier disposed) {
        return (Project) Proxy.newProxyInstance(HeadlessProjectTest.class.getClassLoader(),
                new Class<?>[]{Project.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "isDisposed" -> disposed.getAsBoolean();
                    case "getName", "toString" -> "a test project";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    public void testTheReasonOfAFailedImport() {
        assertEquals("no Gradle", HeadlessProject.reason(
                new ExecutionException("wrapper", new IllegalStateException("no Gradle"))));
        // a cause without a message: the message of the exception, which names the cause
        final String withoutMessage = HeadlessProject.reason(new ExecutionException(new IllegalStateException()));
        assertFalse(withoutMessage, withoutMessage.contains("null"));
        assertTrue(withoutMessage, withoutMessage.contains("IllegalStateException"));
        // neither has a message: the class of the cause
        assertEquals("IllegalStateException", HeadlessProject.reason(
                new ExecutionException(null, new IllegalStateException())));
        // no cause
        assertEquals("ExecutionException", HeadlessProject.reason(new ExecutionException(null, null)));
        assertEquals("failed", HeadlessProject.reason(new ExecutionException("failed", null)));
    }

    // The IDE keeps in its system directory the data of a build it imported before, also when a clean checkout took
    // away the modules that the import made: without another import, the project would have no source root to measure
    public void testABuildIsImportedAgainWhenItsModulesAreGone() {
        final ProjectSystemId system = new ProjectSystemId("BOX", "Box");
        final ExternalProjectInfo imported = projectInfo(new DataNode<>(ProjectKeys.PROJECT,
                new ProjectData(system, "sample", "/sample", "/sample"), null));

        assertFalse(HeadlessProject.isToImport(imported, true));
        assertTrue(HeadlessProject.isToImport(imported, false));
        // never imported, or not to the end
        assertTrue(HeadlessProject.isToImport(null, true));
        assertTrue(HeadlessProject.isToImport(projectInfo(null), true));
    }

    private static ExternalProjectInfo projectInfo(@Nullable DataNode<ProjectData> structure) {
        return (ExternalProjectInfo) Proxy.newProxyInstance(HeadlessProjectTest.class.getClassLoader(),
                new Class<?>[]{ExternalProjectInfo.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getExternalProjectStructure")) {
                        return structure;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    // As a cached system directory leaves them for the next start of the IDE: the file caches know the generated
    // sources under build and a package named build, not the classes under build
    public void testTheTreeLoadedIsWhatTheFileCachesKnow() throws IOException {
        final Path root = FileUtil.createTempDirectory("stau-metro-tree", null, true).toPath();
        Files.writeString(root.resolve("build.gradle.kts"), "");
        for (String file : new String[]{"build/generated/sources/demo/Generated.java", "build/classes/demo/A.class",
                "src/main/java/demo/build/B.java", ".gradle/caches/c.bin", "web/node_modules/lib/d.js",
                ".git/objects/e"}) {
            Files.createDirectories(root.resolve(file).getParent());
            Files.writeString(root.resolve(file), "");
        }
        final VirtualFile dir = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(root);
        assertNotNull(dir);
        for (String known : new String[]{"build/generated/sources/demo", "src/main/java/demo/build",
                ".gradle/caches", "web/node_modules/lib", ".git/objects"}) {
            find(dir, known).getChildren();
        }
        final ManagingFS fs = ManagingFS.getInstance();
        assertFalse(fs.wereChildrenAccessed(find(dir, "build/classes")));

        HeadlessProject.loadTree(dir);

        for (String walked : new String[]{"build", "build/generated", "build/generated/sources",
                "build/generated/sources/demo", "src/main/java/demo/build", "web"}) {
            assertTrue(walked, fs.areChildrenLoaded(find(dir, walked)));
        }
        for (String skipped : new String[]{".gradle", "web/node_modules", ".git"}) {
            assertTrue(skipped, HeadlessProject.isSkipped(find(dir, skipped)));
        }
        // never read: what is first read from disk cannot be out of date
        assertFalse(fs.wereChildrenAccessed(find(dir, "build/classes")));
        assertTrue(HeadlessProject.isSkipped(find(dir, "build/classes")));
    }

    // Fails if a version of the platform no longer has the key: the files of a directory created since the last start
    // of the IDE would be measured without being indexed
    public void testAllTheFilesAreScannedOnlyWhileTheProjectOpens() {
        assertTrue(Registry.is(HeadlessProject.SKIPS_FULL_SCAN));
        final Disposable opening = Disposer.newDisposable(getTestRootDisposable());
        HeadlessProject.scanAllFiles(opening);
        assertFalse(Registry.is(HeadlessProject.SKIPS_FULL_SCAN));
        Disposer.dispose(opening);
        assertTrue(Registry.is(HeadlessProject.SKIPS_FULL_SCAN));
    }

    private static VirtualFile find(VirtualFile root, String path) {
        final VirtualFile file = root.findFileByRelativePath(path);
        assertNotNull(path, file);
        return file;
    }

    private static StartupTimeout timeout(Duration limit, ProgressIndicator indicator, ByteArrayOutputStream log) {
        return new StartupTimeout(limit, indicator, new PrintStream(log, true, StandardCharsets.UTF_8));
    }

    // Runs the action on a pooled thread under the indicator, as the command runs, and returns what it threw
    private static Throwable inBackground(ProgressIndicator indicator, Supplier<?> action) {
        final Future<Throwable> future = ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                ProgressManager.getInstance().runProcess(action::get, indicator);
                return null;
            } catch (Throwable t) {
                return t;
            }
        });
        return PlatformTestUtil.waitForFuture(future, TIMEOUT_MS);
    }
}
