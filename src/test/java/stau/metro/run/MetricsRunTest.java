package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.openapi.fileTypes.PlainTextFileType;
import com.intellij.psi.PsiAnonymousClass;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.metrics.psi.MethodSignatures;
import stau.metro.profile.MetricsProfile;
import stau.metro.scope.ChangedFilesScope;

import java.util.List;
import java.util.Set;

public class MetricsRunTest extends BasePlatformTestCase {

    public void testFileTypeRowsAreKeyedByTheFileTypeName() {
        final MetricsRun run = new MetricsRun();

        run.record(FileTypeMetrics.NUM_FILES, JavaFileType.INSTANCE, 3.0);

        final MetricsResult results = run.getResults(MetricLevel.FILE_TYPE);
        // The name is stable; the description follows the IDE language
        assertEquals(List.of(JavaFileType.INSTANCE.getName()), List.of(results.getMeasuredObjects()));
        assertSame(JavaFileType.INSTANCE, results.getOriginalForMeasuredObject(JavaFileType.INSTANCE.getName()));
    }

    public void testRecordFilesTheValueUnderTheLevelOfTheMetric() {
        final PsiClass aClass =
                ((PsiJavaFile) myFixture.addFileToProject("A.java", "class A { void m(int i) { } }")).getClasses()[0];
        final PsiMethod method = aClass.getMethods()[0];
        final Metric metric = MethodMetrics.LINES_OF_CODE;
        final MetricsRun run = new MetricsRun();

        run.record(metric, method, 7.0);

        final MetricsResult results = run.getResults(MetricLevel.METHOD);
        final String signature = MethodSignatures.of(method);
        assertEquals(List.of(signature), List.of(results.getMeasuredObjects()));
        assertEquals(7.0, results.getValueForMetric(metric, signature));
        assertSame(method, results.getElementForMeasuredObject(signature));
    }

    public void testAPlainValueHasDenominatorOne() {
        final MetricsRun run = new MetricsRun();

        run.record(ProjectMetrics.NUM_FILES, getProject(), 5.0);

        final MetricsResult results = run.getResults(MetricLevel.PROJECT);
        assertEquals(new MetricsResult.Fraction(5.0, 1.0),
                results.getFractionForMetric(ProjectMetrics.NUM_FILES, "project"));
    }

    public void testAClassWithoutQualifiedNameRecordsNothing() {
        final PsiClass anonymous = PsiTreeUtil.findChildOfType(
                myFixture.addFileToProject("B.java", "class B { Object o = new Object() { }; }"),
                PsiAnonymousClass.class);
        assertNotNull(anonymous);
        final MetricsRun run = new MetricsRun();

        run.record(ClassMetrics.LINES_OF_CODE, anonymous, 3.0);

        final MetricsResult results = run.getResults(MetricLevel.CLASS);
        assertEquals(0, results.getMeasuredObjects().length);
        assertNull(results.getElementForMeasuredObject(null));
    }

    public void testRecordRejectsAnElementOfAnotherLevel() {
        final PsiClass aClass =
                ((PsiJavaFile) myFixture.addFileToProject("A.java", "class A { }")).getClasses()[0];
        final Metric metric = MethodMetrics.LINES_OF_CODE;

        try {
            new MetricsRun().record(metric, aClass, 1.0);
            fail("A class is not a method");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains(metric.getId()));
            assertTrue(expected.getMessage(), expected.getMessage().contains("METHOD"));
        }
    }

    public void testWithMetricsKeepsOnlyTheChosenMetrics() {
        final Metric first = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final Metric second = MethodMetrics.LINES_OF_CODE;
        final MetricsRun run = new MetricsRun();
        run.setProfileName("p");
        final TimeStamp timestamp = new TimeStamp();
        run.setTimestamp(timestamp);
        final MetricsResult results = run.getResults(MetricLevel.METHOD);
        results.postValue(first, "A.m()", 3.0);
        results.postValue(first, "A.n()", 5.0);
        results.postValue(second, "A.m()", 10.0);

        final MetricsRun kept = run.withMetrics(metric -> metric == first);

        assertEquals(List.of(first), kept.getMetrics());
        assertEquals("p", kept.getProfileName());
        assertSame(timestamp, kept.getTimestamp());
        final MetricsResult keptResults = kept.getResults(MetricLevel.METHOD);
        assertEquals(List.of("A.m()", "A.n()"), List.of(keptResults.getMeasuredObjects()));
        assertEquals(3.0, keptResults.getValueForMetric(first, "A.m()"));
        assertEquals(5.0, keptResults.getValueForMetric(first, "A.n()"));
        assertNull(keptResults.getValueForMetric(second, "A.m()"));
        assertEquals(2, results.getMetrics().length);
    }

    public void testANewRunDoesNotKnowWhatItCalculated() {
        assertNull(new MetricsRun().getCalculatedMetrics());
    }

    public void testCopiesKeepTheCalculatedMetrics() {
        final Metric a = MethodMetrics.CYCLOMATIC_COMPLEXITY;
        final Metric b = MethodMetrics.LINES_OF_CODE;
        final MetricsProfile profile = new MetricsProfile("p", List.of());
        final MetricsRun run = new MetricsRun();

        assertNull(run.withMetrics(m -> true).getCalculatedMetrics());
        assertNull(run.filterRowsWithoutWarnings(profile).getCalculatedMetrics());

        run.setCalculatedMetrics(List.of(a, b));

        assertEquals(Set.of(a), run.withMetrics(m -> m == a).getCalculatedMetrics());
        assertEquals(Set.of(a, b), run.filterRowsWithoutWarnings(profile).getCalculatedMetrics());
    }

    // MTR-119: the rows the accumulators publish for no file are not results; the values of file types are
    public void testARunThatMeasuredNoSourceFileHasOnlyTheResultsOfFileTypes() {
        final MetricsRun run = new MetricsRun();
        run.record(ProjectMetrics.NUM_FILES, getProject(), 0.0);
        assertEquals(-1, run.getSourceFiles());
        assertTrue("unknown, as for a snapshot: the values decide", run.hasResults());

        run.setSourceFiles(0);
        assertFalse(run.hasResults());
        assertFalse(run.withMetrics(m -> true).hasResults());
        assertEquals(0, run.filterRowsWithoutWarnings(new MetricsProfile("p", List.of())).getSourceFiles());

        run.record(FileTypeMetrics.NUM_FILES, PlainTextFileType.INSTANCE, 1.0);
        assertTrue(run.hasResults());

        final MetricsRun measured = new MetricsRun();
        measured.record(ProjectMetrics.NUM_FILES, getProject(), 1.0);
        measured.setSourceFiles(1);
        assertTrue(measured.hasResults());
    }

    public void testTheSignatureOfAMethodIsComputedOncePerFile() {
        final PsiClass aClass =
                ((PsiJavaFile) myFixture.addFileToProject("A.java", "class A { void m(int i) { } }")).getClasses()[0];
        final PsiMethod method = aClass.getMethods()[0];
        final MetricsRun run = new MetricsRun();

        final String key = run.methodKey(method);

        assertEquals(MethodSignatures.of(method), key);
        assertSame(key, run.methodKey(method));
        run.forgetCurrentFile();
        assertNotSame(key, run.methodKey(method));
    }

    public void testElementsOfTwoFilesRecordedUnderOneKeyGetARowEach() {
        // the path of a language measure, which gives the key: two declarations of one source root
        final PsiClass first = ((PsiJavaFile) myFixture.addFileToProject("a/X.java", "class X { }")).getClasses()[0];
        final PsiClass second = ((PsiJavaFile) myFixture.addFileToProject("b/X.java", "class X { }")).getClasses()[0];
        final Metric metric = ClassMetrics.LINES_OF_CODE;
        final MetricsRun run = new MetricsRun();

        run.record(metric, "p.X", first, 1.0, 1.0);
        run.record(metric, "p.X", first, 2.0, 1.0);
        assertEquals(List.of("p.X"), List.of(run.getResults(MetricLevel.CLASS).getMeasuredObjects()));
        run.record(metric, "p.X", second, 3.0, 1.0);

        final MetricsResult results = run.getResults(MetricLevel.CLASS);
        final String module = getModule().getName();
        final String firstKey = "p.X [" + module + ", src, a/X.java]";
        final String secondKey = "p.X [" + module + ", src, b/X.java]";
        assertEquals(List.of(firstKey, secondKey), List.of(results.getMeasuredObjects()));
        assertEquals(2.0, results.getValueForMetric(metric, firstKey));
        assertEquals(3.0, results.getValueForMetric(metric, secondKey));
        assertSame(first, results.getElementForMeasuredObject(firstKey));
        assertSame(second, results.getElementForMeasuredObject(secondKey));
    }

    private static MetricsRun runOf(String projectName, String scopeName) {
        final MetricsRun run = new MetricsRun();
        run.setProjectName(projectName);
        run.setScopeName(scopeName);
        return run;
    }

    public void testRunsOfAnotherProjectOrScopeDoNotHaveTheSameOrigin() {
        final MetricsRun run = runOf("p", "Project 'p'");

        assertTrue(run.sameOriginAs(runOf("p", "Project 'p'")));
        assertFalse(run.sameOriginAs(runOf("q", "Project 'p'")));
        assertFalse(run.sameOriginAs(runOf("p", "Module 'm'")));
        // an old snapshot does not know its origin
        assertTrue(run.sameOriginAs(runOf(null, null)));
        assertTrue(runOf(null, null).sameOriginAs(run));
    }

    public void testTheOriginOfARunWithAContextIsItsScope() {
        final AnalysisScope scope = new AnalysisScope(getProject());
        final MetricsRun run = new MetricsRun();
        run.setScope(scope);

        assertEquals(getProject().getName(), run.getProjectName());
        assertEquals(scope.getDisplayName(), run.getScopeName());
        assertEquals(scope.getDisplayName(), run.withMetrics(m -> true).getScopeName());
        final MetricsRun snapshot = runOf("p", "s");
        assertEquals("s", snapshot.filterRowsWithoutWarnings(new MetricsProfile("p", List.of())).getScopeName());
    }

    // The platform translates the text of a scope: the same scope shows another text with the IDE in another language
    private static AnalysisScope displayedAs(PsiDirectory directory, String text) {
        return new AnalysisScope(directory) {
            @Override
            public String getDisplayName() {
                return text;
            }
        };
    }

    private MetricsRun runOver(AnalysisScope scope) {
        final MetricsRun run = new MetricsRun();
        run.setProjectName(getProject().getName());
        run.setScope(scope);
        return run;
    }

    private PsiDirectory directoryOf(String path) {
        return myFixture.addFileToProject(path, "class " + path.replaceAll("\\W", "_") + " { }")
                .getContainingDirectory();
    }

    // MTR-36
    public void testTheSameScopeInTwoLanguagesHasTheSameOrigin() {
        final PsiDirectory directory = directoryOf("a/src/A.java");
        final MetricsRun english = runOver(displayedAs(directory, "Directory 'a/src'"));
        final MetricsRun spanish = runOver(displayedAs(directory, "Directorio 'a/src'"));

        assertTrue(english.sameOriginAs(spanish));
        assertTrue(spanish.sameOriginAs(english));
    }

    // MTR-178: the run of the files changed since a reference measured only some of the files of its scope
    public void testOnlyARunOverChangedFilesIsPartial() {
        assertTrue(runOver(new ChangedFilesScope(getProject(), "main", null)).isPartial());
        assertTrue(runOver(new ChangedFilesScope(getProject(), "main", new AnalysisScope(getProject()))).isPartial());
        assertFalse(runOver(new AnalysisScope(getProject())).isPartial());
        assertFalse(new MetricsRun().isPartial());
    }

    // MTR-190: a run of changed files is compared with the scope they changed within, told by its scope or by its key
    public void testTheWithinOriginOfARunOfChangedFiles() {
        final MetricsRun live = runOver(new ChangedFilesScope(getProject(), "main", null));
        assertEquals("project", live.withinOrigin().getScopeKey());
        assertEquals(getProject().getName(), live.withinOrigin().getProjectName());
        final MetricsRun read = new MetricsRun();
        read.setProjectName("demo");
        read.setScopeKey("changed:origin/main:module:app;no-tests");
        assertEquals("module:app;no-tests", read.withinOrigin().getScopeKey());
        assertEquals("demo", read.withinOrigin().getProjectName());
        assertFalse(read.withinOrigin().isPartial());
        final MetricsRun whole = new MetricsRun();
        whole.setScopeKey("project");
        assertSame(whole, whole.withinOrigin());
        final MetricsRun old = new MetricsRun();
        assertSame(old, old.withinOrigin());
    }

    // MTR-178: a snapshot has no scope, only the key it was written with
    public void testARunWithTheKeyOfChangedFilesIsPartial() {
        final MetricsRun changed = new MetricsRun();
        changed.setScopeKey("changed:origin/main:module:app;no-tests");
        final MetricsRun project = new MetricsRun();
        project.setScopeKey("project");
        final MetricsRun old = new MetricsRun();
        old.setScopeName("Whole project");

        assertTrue(changed.isPartial());
        assertFalse(project.isPartial());
        assertFalse(old.isPartial());
    }

    // MTR-192: the reference of a run of changed files, told by its scope or by its key
    public void testTheReferenceOfARunOfChangedFiles() {
        assertEquals("main", runOver(new ChangedFilesScope(getProject(), "main", null)).getChangedSince());
        final MetricsRun read = new MetricsRun();
        read.setScopeKey("changed:origin/main:module:app;no-tests");
        assertEquals("origin/main", read.getChangedSince());
        final MetricsRun project = new MetricsRun();
        project.setScopeKey("project");
        assertNull(project.getChangedSince());
        assertNull(runOver(new AnalysisScope(getProject())).getChangedSince());
        assertNull(new MetricsRun().getChangedSince());
    }

    // MTR-192: a whole run and a run of the files changed within its scope compare without a warning of another origin,
    // either way round, and so do two runs of files changed within the same scope since other references
    public void testRunsOfChangedFilesHaveTheOriginOfTheScopeTheyChangedWithin() {
        final MetricsRun whole = snapshotOf("project");
        final MetricsRun changed = snapshotOf("changed:main:project");
        final MetricsRun since = snapshotOf("changed:develop:project");
        final MetricsRun module = snapshotOf("module:app");
        final MetricsRun changedInModule = snapshotOf("changed:main:module:app");

        assertTrue(whole.hasComparableOrigin(changed));
        assertTrue(changed.hasComparableOrigin(whole));
        assertTrue(changed.hasComparableOrigin(since));
        assertTrue(module.hasComparableOrigin(changedInModule));
        assertFalse(whole.hasComparableOrigin(changedInModule));
        assertFalse(changedInModule.hasComparableOrigin(changed));
        assertFalse(whole.hasComparableOrigin(module));
    }

    private static MetricsRun snapshotOf(String scopeKey) {
        final MetricsRun run = new MetricsRun();
        run.setProjectName("demo");
        run.setScopeKey(scopeKey);
        return run;
    }

    // MTR-36
    public void testTwoDirectoriesWithTheSameDisplayedNameDoNotHaveTheSameOrigin() {
        final MetricsRun first = runOver(displayedAs(directoryOf("a/src/A.java"), "Directory 'src'"));
        final MetricsRun second = runOver(displayedAs(directoryOf("b/src/B.java"), "Directory 'src'"));

        assertFalse(first.sameOriginAs(second));
        assertFalse(second.sameOriginAs(first));
    }

    // MTR-36
    public void testARunWithoutAScopeKeyIsComparedByTheDisplayedName() {
        final PsiDirectory directory = directoryOf("a/src/A.java");
        final MetricsRun run = runOver(displayedAs(directory, "Directory 'a/src'"));
        final MetricsRun old = new MetricsRun();
        old.setScopeName("Directory 'a/src'");
        final MetricsRun oldInSpanish = new MetricsRun();
        oldInSpanish.setScopeName("Directorio 'a/src'");

        assertNull(old.getScopeKey());
        assertTrue(run.sameOriginAs(old));
        assertTrue(old.sameOriginAs(run));
        assertFalse(run.sameOriginAs(oldInSpanish));
    }

    // MTR-121: Compare with Previous Run and the history do not take a run without the test sources for one of the same
    // scope with them, which would show every test class as added or removed; the CI command warns of a baseline so
    private MetricsRun runOverProject(boolean includeTests) {
        final AnalysisScope scope = new AnalysisScope(getProject());
        scope.setIncludeTestSource(includeTests);
        final MetricsRun run = runOver(scope);
        run.setProfileName("p");
        return run;
    }

    public void testRunsWithAndWithoutTheTestSourcesAreNotOfTheSameSeries() {
        final MetricsRun withTests = runOverProject(true);
        final MetricsRun withoutTests = runOverProject(false);

        assertFalse(withTests.sameSeriesAs(withoutTests));
        assertFalse(withoutTests.sameSeriesAs(withTests));
        assertFalse(withTests.sameOriginAs(withoutTests));
        assertTrue(withoutTests.sameSeriesAs(runOverProject(false)));
        assertTrue(withTests.sameSeriesAs(runOverProject(true)));
        assertFalse(withTests.getScopeName().equals(withoutTests.getScopeName()));
    }
}
