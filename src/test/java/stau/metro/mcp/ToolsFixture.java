package stau.metro.mcp;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

/// Calls the tools as the server does, in a background thread and outside a read action. The selected profile is the
/// Quick health check, and the project accepts nothing.
abstract class ToolsFixture extends MetricTestCase {

    /// A class with a method within its thresholds, one beyond that of a warning and one beyond that of an error.
    static final String SHOP = "package p;\n\npublic class Shop {\n" + branches("fine", 1) + branches("branchy", 11)
            + branches("tangled", 21) + "}\n";

    private MetricsProfile previous;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        previous = repository.getSelectedProfile();
        repository.setSelectedProfile(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK));
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MetricsProfileRepository.getInstance().setSelectedProfile(previous);
            // the light project is shared by the tests
            ProjectBaseline.getInstance(getProject()).loadState(new Element("state"));
        } catch (Throwable t) {
            addSuppressedException(t);
        } finally {
            super.tearDown();
        }
    }

    static String branches(String name, int ifs) {
        return "    int " + name + "(int a) {\n" + "        if (a == 1) a++;\n".repeat(ifs)
                + "        return a;\n    }\n";
    }

    static @NotNull JsonObject answer(Supplier<String> tool) {
        try {
            return JsonParser.parseString(call(tool)).getAsJsonObject();
        } catch (ExecutionException e) {
            throw new AssertionError(e.getCause());
        }
    }

    static @NotNull String error(Supplier<String> tool) {
        try {
            throw new AssertionError("An answer: " + call(tool));
        } catch (ExecutionException e) {
            assertInstanceOf(e.getCause(), ToolError.class);
            return e.getCause().getMessage();
        }
    }

    private static String call(Supplier<String> tool) throws ExecutionException {
        // what it throws goes to the caller, and not to the log as from a thread of the pool
        final CompletableFuture<String> answer = CompletableFuture.supplyAsync(() -> Languages.english(tool),
                AppExecutorUtil.getAppExecutorService());
        PlatformTestUtil.waitWithEventsDispatching("the answer of the tool", answer::isDone, 30);
        try {
            return answer.get();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
