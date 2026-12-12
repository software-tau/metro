package stau.metro.export;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.MetricTestCase;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;

/// Where the locator places the rows of a real run: the elements the run keeps for navigation, Java and Kotlin.
public class PsiSourceLocatorTest extends MetricTestCase {

    private static final String JAVA = """
            package p;

            /**
             * A class with a documented method.
             */
            public class Big {

                /**
                 * Does it.
                 */
                @Deprecated
                public int broken(int a) {
                    if (a > 0) {
                        return 1;
                    }
                    return 0;
                }

                int plain() { return 1; }
            }
            """;

    private static final String KOTLIN = """
            package p

            /** A documented function. */
            fun top(a: Int): Int {
                return a + 1
            }

            class C {
                fun m() = 2
            }
            """;

    // The values of the metrics over the files, recorded in a run as Calculate Metrics records them
    private MetricsRun run(List<PsiFile> files, Metric... metrics) {
        final MetricsRun run = new MetricsRun();
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        for (Metric metric : metrics) {
            final MetricPass pass = MetricPass.of(metric);
            pass.prepare(context);
            pass.begin(run, context);
            for (PsiFile file : files) {
                pass.processFile(file, FileElements.of(file));
            }
            pass.end();
        }
        return run;
    }

    // The directory above the source root, as a project directory is above its sources
    private VirtualFile projectRoot() {
        return ModuleRootManager.getInstance(getModule()).getSourceRoots()[0].getParent();
    }

    public void testAJavaMethodIsLocatedFromItsAnnotationsToItsEnd() {
        final PsiFile file = myFixture.addFileToProject("p/Big.java", JAVA);
        final MetricsRun run = run(List.of(file), MethodMetrics.LINES_OF_CODE, ClassMetrics.LINES_OF_CODE);
        final SourceLocator locator = new PsiSourceLocator(run, projectRoot());

        // the Javadoc of the method (lines 8 to 10) is not part of it
        assertEquals(new SourceLocation("src/p/Big.java", 11, 17),
                locator.locate(MetricLevel.METHOD, "p.Big.broken(int)"));
        assertEquals(new SourceLocation("src/p/Big.java", 19, 19),
                locator.locate(MetricLevel.METHOD, "p.Big.plain()"));
        assertEquals(new SourceLocation("src/p/Big.java", 6, 20), locator.locate(MetricLevel.CLASS, "p.Big"));
    }

    public void testAKotlinFunctionIsLocatedAtItsDeclaration() {
        final PsiFile file = myFixture.addFileToProject("p/K.kt", KOTLIN);
        final MetricsRun run = run(List.of(file), MethodMetrics.LINES_OF_CODE, ClassMetrics.LINES_OF_CODE);
        final SourceLocator locator = new PsiSourceLocator(run, projectRoot());

        assertEquals(new SourceLocation("src/p/K.kt", 4, 6), locator.locate(MetricLevel.METHOD, "p.KKt.top(Int)"));
        assertEquals(new SourceLocation("src/p/K.kt", 9, 9), locator.locate(MetricLevel.METHOD, "p.C.m()"));
        assertEquals(new SourceLocation("src/p/K.kt", 8, 10), locator.locate(MetricLevel.CLASS, "p.C"));
        // the class of the top-level declarations of the file spans the file
        assertEquals(new SourceLocation("src/p/K.kt", 1, 10), locator.locate(MetricLevel.CLASS, "p.KKt"));
    }

    public void testThePathIsRelativeToTheRootGiven() {
        final PsiFile file = myFixture.addFileToProject("p/Big.java", JAVA);
        final MetricsRun run = run(List.of(file), MethodMetrics.LINES_OF_CODE);
        final VirtualFile sourceRoot = ModuleRootManager.getInstance(getModule()).getSourceRoots()[0];

        final SourceLocation place = new PsiSourceLocator(run, sourceRoot)
                .locate(MetricLevel.METHOD, "p.Big.broken(int)");

        assertNotNull(place);
        assertEquals("p/Big.java", place.path());
    }

    public void testAFileOutsideTheRootIsNotLocated() throws Exception {
        final PsiFile file = myFixture.addFileToProject("p/Big.java", JAVA);
        final MetricsRun run = run(List.of(file), MethodMetrics.LINES_OF_CODE);
        final VirtualFile elsewhere = myFixture.getTempDirFixture().findOrCreateDir("elsewhere");

        assertNull(new PsiSourceLocator(run, elsewhere).locate(MetricLevel.METHOD, "p.Big.broken(int)"));
        assertNull(new PsiSourceLocator(run, null).locate(MetricLevel.METHOD, "p.Big.broken(int)"));
    }

    // A package has an element for navigation, but no file of its own
    public void testAPackageAndAnUnknownRowAreNotLocated() {
        final PsiFile file = myFixture.addFileToProject("p/Big.java", JAVA);
        final MetricsRun run = run(List.of(file), MethodMetrics.LINES_OF_CODE, PackageMetrics.LINES_OF_CODE);
        assertTrue(run.getResults(MetricLevel.PACKAGE).getMeasuredObjects().length > 0);
        final SourceLocator locator = new PsiSourceLocator(run, projectRoot());

        assertNull(locator.locate(MetricLevel.PACKAGE, "p"));
        assertNull(locator.locate(MetricLevel.METHOD, "p.Big.gone()"));
    }

    // A run read from a snapshot keeps no elements
    public void testARunWithoutElementsLocatesNothing() {
        final MetricsRun run = new MetricsRun();
        run.getResults(MetricLevel.METHOD).postValue(MethodMetrics.LINES_OF_CODE, "p.Big.broken(int)", 7.0);

        assertNull(new PsiSourceLocator(run, projectRoot()).locate(MetricLevel.METHOD, "p.Big.broken(int)"));
    }

    // The issue exports of a real run: the SARIF result of a method points at its lines
    public void testTheSarifExportOfARealRunPointsAtTheMethod() throws Exception {
        final PsiFile file = myFixture.addFileToProject("p/Big.java", JAVA);
        final MetricsRun run = run(List.of(file), MethodMetrics.CYCLOMATIC_COMPLEXITY);
        run.setProfileName("Gate");
        final MetricInstance cyclomatic = new MetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        cyclomatic.setEnabled(true);
        cyclomatic.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(1));
        final MetricsProfile profile = new MetricsProfile("Gate", List.of(cyclomatic));

        final StringWriter out = new StringWriter();
        try (PrintWriter writer = new PrintWriter(out)) {
            new SarifExporter(run, profile, new PsiSourceLocator(run, projectRoot())).export(writer);
        }
        final JsonObject log = JsonParser.parseString(out.toString()).getAsJsonObject();

        SarifChecks.assertValid(log);
        final String text = log.toString();
        assertTrue(text, text.contains("\"uri\":\"src/p/Big.java\""));
        assertTrue(text, text.contains("\"startLine\":11,\"endLine\":17"));
    }

    // MTR-153: the lines come from a table of line starts, the same as the platform counts them
    public void testTheLineStartsGiveTheLineThatTheTextGives() {
        for (String text : new String[]{"", "\n", "a", "a\nb", "a\n\n\nb\n", "a\r\nb\rc\n", "\n\nx"}) {
            final PsiSourceLocator.LineStarts starts = PsiSourceLocator.LineStarts.of(text);
            for (int offset = 0; offset <= text.length() + 2; offset++) {
                assertEquals(text.replace("\n", "\\n") + " at " + offset,
                        StringUtil.offsetToLineNumber(text, Math.min(offset, text.length())) + 1,
                        starts.lineOf(offset));
            }
        }
    }

    // A file without a document loaded is located again, and the same, for each of its elements
    public void testAFileWithoutADocumentIsLocatedTheSameForEachElement() {
        final PsiFile file = myFixture.addFileToProject("p/Big.java", JAVA);
        assertNull(PsiDocumentManager.getInstance(getProject()).getCachedDocument(file));
        final MetricsRun run = run(List.of(file), MethodMetrics.LINES_OF_CODE);
        final SourceLocator locator = new PsiSourceLocator(run, projectRoot());

        for (int times = 0; times < 3; times++) {
            assertEquals(new SourceLocation("src/p/Big.java", 11, 17),
                    locator.locate(MetricLevel.METHOD, "p.Big.broken(int)"));
            assertEquals(new SourceLocation("src/p/Big.java", 19, 19),
                    locator.locate(MetricLevel.METHOD, "p.Big.plain()"));
        }
    }

    // MTR-153: the text of a file is read once for all the issues in it, not once for each
    public void testTheTextOfAFileIsReadOnceForManyIssues() {
        final PsiFile file = myFixture.addFileToProject("p/Big.java", JAVA);
        assertNull(PsiDocumentManager.getInstance(getProject()).getCachedDocument(file));
        final MetricsRun run = run(List.of(file), MethodMetrics.LINES_OF_CODE);
        final int[] reads = {0};
        final SourceLocator locator = new PsiSourceLocator(run, projectRoot(), psi -> {
            reads[0]++;
            return psi.getText();
        });

        for (int times = 0; times < 5; times++) {
            assertEquals(new SourceLocation("src/p/Big.java", 11, 17),
                    locator.locate(MetricLevel.METHOD, "p.Big.broken(int)"));
            assertEquals(new SourceLocation("src/p/Big.java", 19, 19),
                    locator.locate(MetricLevel.METHOD, "p.Big.plain()"));
        }

        assertEquals(1, reads[0]);
    }

    // What a locator worked out for a file is not used once the file has changed
    public void testALocatorFollowsAnEditOfTheFile() {
        final PsiFile file = myFixture.addFileToProject("p/Big.java", JAVA);
        final MetricsRun run = run(List.of(file), MethodMetrics.LINES_OF_CODE);
        final SourceLocator locator = new PsiSourceLocator(run, projectRoot());
        assertEquals(new SourceLocation("src/p/Big.java", 19, 19),
                locator.locate(MetricLevel.METHOD, "p.Big.plain()"));

        final Document document = PsiDocumentManager.getInstance(getProject()).getDocument(file);
        assertNotNull(document);
        WriteCommandAction.runWriteCommandAction(getProject(), () -> {
            document.insertString(0, "// one\n// two\n");
            PsiDocumentManager.getInstance(getProject()).commitDocument(document);
        });

        assertEquals(new SourceLocation("src/p/Big.java", 21, 21),
                locator.locate(MetricLevel.METHOD, "p.Big.plain()"));
    }
}
