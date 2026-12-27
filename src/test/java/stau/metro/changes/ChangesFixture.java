package stau.metro.changes;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.PlatformTestUtil;
import org.jdom.Element;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/// Files that change, judged with the Quick health check, in a project that accepts nothing.
public abstract class ChangesFixture extends MetricTestCase {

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

    /// Computes in a thread of the pool with a progress indicator, without a read action, and waits for it.
    public static <T> T inBackground(Supplier<T> work) {
        final CompletableFuture<T> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                future.complete(ProgressManager.getInstance().runProcess(work::get, new EmptyProgressIndicator()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 60_000);
    }

    protected ChangesReport check(ChangedText... changes) {
        return inBackground(() -> ChangesCheck.of(getProject(), List.of(changes)));
    }

    /// A file of the project with the text given that had another one before, or none.
    protected ChangedText changed(String path, @Nullable String before, String after) {
        final PsiFile file = myFixture.addFileToProject(path, after);
        return new ChangedText(file.getVirtualFile(), file.getName(), before, null);
    }

    protected static ChangedText deleted(String name, String before) {
        return new ChangedText(null, name, before, null);
    }

    /// What the report says, an element in a line: "WORSE p.Shop.sell(int): method.cc 5 -> 12".
    protected static List<String> linesOf(ChangesReport report) {
        final List<String> lines = new ArrayList<>();
        for (final ElementChange element : report.elements()) {
            final List<String> values = new ArrayList<>();
            for (final ValueChange value : element.values()) {
                values.add(value.after().metric().getId() + ' '
                        + (value.before() == null ? "-" : value.before().shown()) + " -> " + value.after().shown());
            }
            lines.add(element.kind() + " " + element.element().key() + ": " + String.join(", ", values));
        }
        return lines;
    }

    /// A Java method with as many `if` as said, one after another: a complexity of one more. Each has its own text, so
    /// that two methods look alike only if they are given the same words.
    public static String method(String name, int ifs, String words) {
        final StringBuilder method = new StringBuilder("    int ").append(name).append("(int a) {\n");
        for (int i = 0; i < ifs; i++) {
            method.append("        if (a == ").append(words).append(i).append(") { a += ").append(words)
                    .append("Step").append(i).append("; }\n");
        }
        return method.append("        return a;\n    }\n").toString();
    }

    public static String type(String name, String... members) {
        return "public class " + name + " {\n" + String.join("\n", members) + "}\n";
    }

    /// The Kotlin twin of [#method].
    public static String function(String name, int ifs, String words) {
        final StringBuilder method = new StringBuilder("    fun ").append(name).append("(b: Int): Int {\n        var a = b\n");
        for (int i = 0; i < ifs; i++) {
            method.append("        if (a == ").append(words).append(i).append(") { a += ").append(words)
                    .append("Step").append(i).append(" }\n");
        }
        return method.append("        return a\n    }\n").toString();
    }
}
