package stau.metro.metrics.kotlin;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.testutil.LoggedErrors;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

/// A Kotlin file on which the compiler fails does not leave `class.extensions-received` and
/// `interface.extensions-received` ([KotlinExtensionReceivers]) without values for the whole run: that file counts
/// nothing and the others keep their counts. Every run is off the EDT, with the input built outside any read action
/// as the runner builds it ([KotlinFixtures#calculateInBackground]).
public class KotlinExtensionsReceivedFailureTest extends MetricTestCase {

    private int dirs;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
    }

    private PsiFile kotlin(String name, String code) {
        return myFixture.addFileToProject("d" + (++dirs) + "/p/" + name + ".kt", "package p\n" + code + "\n");
    }

    private Map<String, Double> values(Metric metric, List<PsiFile> files) {
        return KotlinFixtures.calculateInBackground(getProject(), new AnalysisScope(getProject()), List.of(metric),
                files).get(metric);
    }

    // A failure of the compiler on one file, made certain: that file counts nothing, the failure is logged once with
    // its file, and the other files keep their counts, for the class and the interface metrics
    public void testAFileOnWhichTheCompilerFailsCountsNothing() {
        final PsiFile types = kotlin("Types", "class C\ninterface I");
        final PsiFile broken = myFixture.addFileToProject("d" + dirs + "/p/Broken.kt",
                "package p\nfun C.a() = 1\nfun I.b() = 2\n");
        final PsiFile other = myFixture.addFileToProject("d" + dirs + "/p/Other.kt",
                "package p\nfun C.c() = 1\nfun C.d() = 2\nfun I.e() = 3\n");
        final List<PsiFile> files = List.of(types, broken, other);
        final Runnable restore = KotlinExtensionReceivers.replaceReceiverRule(receiver -> {
            if (receiver.getContainingKtFile().getName().equals("Broken.kt")) {
                throw new IllegalStateException("the compiler failed");
            }
            return KotlinExtensionReceivers.resolveReceiver(receiver);
        });
        try {
            final LoggedErrors.Logged logged = LoggedErrors.capture(() -> {
                assertEquals(Map.of("p.C", 2.0), values(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED, files));
                assertEquals(Map.of("p.I", 1.0), values(KotlinMetrics.INTERFACE_EXTENSIONS_RECEIVED, files));
            });
            // one error for each of the two runs, each naming the file
            assertEquals(logged.errors().toString(), 2, logged.errors().size());
            for (final String error : logged.errors()) {
                assertTrue(error, error.endsWith("Broken.kt"));
            }
            assertTrue(logged.errorCauses().getFirst() instanceof IllegalStateException);
        } finally {
            restore.run();
        }
    }

    // both metrics of one run share the input: one failure is logged for the run
    public void testTheFailureIsLoggedOnceForBothMetricsOfARun() {
        final PsiFile types = kotlin("Types", "class C\ninterface I");
        final PsiFile broken = myFixture.addFileToProject("d" + dirs + "/p/Broken.kt", "package p\nfun C.a() = 1\n");
        final Runnable restore = KotlinExtensionReceivers.replaceReceiverRule(receiver -> {
            throw new IllegalStateException("the compiler failed");
        });
        try {
            final LoggedErrors.Logged logged = LoggedErrors.capture(() -> {
                final Map<Metric, Map<String, Double>> values = KotlinFixtures.calculateInBackground(getProject(),
                        new AnalysisScope(getProject()), List.of(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED,
                                KotlinMetrics.INTERFACE_EXTENSIONS_RECEIVED), List.of(types, broken));
                assertEquals(Map.of("p.C", 0.0), values.get(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED));
                assertEquals(Map.of("p.I", 0.0), values.get(KotlinMetrics.INTERFACE_EXTENSIONS_RECEIVED));
            });
            assertEquals(logged.errors().toString(), 1, logged.errors().size());
        } finally {
            restore.run();
        }
    }

    // a ProcessCanceledException is rethrown and stops the run, not logged as the failure of the file
    public void testACancellationStillStopsTheRun() {
        final PsiFile types = kotlin("Types", "class C");
        final PsiFile extension = myFixture.addFileToProject("d" + dirs + "/p/E.kt", "package p\nfun C.a() = 1\n");
        final Runnable restore = KotlinExtensionReceivers.replaceReceiverRule(receiver -> {
            throw new ProcessCanceledException();
        });
        try {
            final Throwable[] thrown = new Throwable[1];
            final LoggedErrors.Logged logged = LoggedErrors.capture(() -> {
                try {
                    values(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED, List.of(types, extension));
                } catch (Throwable e) {
                    thrown[0] = e;
                }
            });
            assertNotNull("The run must stop", thrown[0]);
            // the fixture waits for the run on the EDT and reports its cancellation as a CancellationException
            assertTrue(String.valueOf(thrown[0]), thrown[0] instanceof CancellationException
                    || thrown[0].getCause() instanceof CancellationException);
            assertEquals(logged.errors().toString(), 0, logged.errors().size());
        } finally {
            restore.run();
        }
    }

    // A stack overflow while resolving the receivers of a file is a failure of that file like any other: it counts
    // nothing, the failure is logged once with its file, and the other file keeps its count
    public void testAStackOverflowOnAFileCountsNothing() {
        final PsiFile types = kotlin("Types", "class C");
        final PsiFile deep = myFixture.addFileToProject("d" + dirs + "/p/Deep.kt", "package p\nfun C.a() = 1\n");
        final PsiFile other = myFixture.addFileToProject("d" + dirs + "/p/Other.kt", "package p\nfun C.b() = 2\n");
        final Runnable restore = KotlinExtensionReceivers.replaceReceiverRule(receiver -> {
            if (receiver.getContainingKtFile().getName().equals("Deep.kt")) {
                throw new StackOverflowError();
            }
            return KotlinExtensionReceivers.resolveReceiver(receiver);
        });
        try {
            final LoggedErrors.Logged logged = LoggedErrors.capture(() -> assertEquals(Map.of("p.C", 1.0),
                    values(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED, List.of(types, deep, other))));
            assertEquals(logged.errors().toString(), 1, logged.errors().size());
            assertTrue(logged.errors().getFirst(), logged.errors().getFirst().endsWith("Deep.kt"));
            assertTrue(logged.errorCauses().getFirst() instanceof StackOverflowError);
        } finally {
            restore.run();
        }
    }

    // A file with an expression 2000 levels deep and an extension: resolving the receivers never walks the bodies of
    // the functions, so nothing fails and the extension counts, with the other file
    public void testAHugeExpressionInAFileWithAnExtensionCountsItsExtension() {
        final PsiFile types = kotlin("Types", "class C");
        final PsiFile generated = myFixture.addFileToProject("d" + dirs + "/p/Generated.kt",
                "package p\nfun huge(a: Boolean) = a" + " || a".repeat(1_999) + "\nfun C.ext() = 1\n");
        final PsiFile other = myFixture.addFileToProject("d" + dirs + "/p/Other.kt", "package p\nfun C.more() = 2\n");
        final LoggedErrors.Logged logged = LoggedErrors.capture(() -> assertEquals(Map.of("p.C", 2.0),
                values(KotlinMetrics.CLASS_EXTENSIONS_RECEIVED, List.of(types, generated, other))));
        assertEquals(logged.errors().toString(), 0, logged.errors().size());
    }
}
