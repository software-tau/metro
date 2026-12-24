package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.PsiTestUtil;
import org.jetbrains.jps.model.java.JavaSourceRootType;
import org.jetbrains.jps.model.java.JpsJavaExtensionService;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.settings.RunSettings;
import stau.metro.settings.StauMetroConfig;
import stau.metro.testutil.SharedRunSettings;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.function.Consumer;

/// Generated code, under a source root marked as generated or in a class annotated with `@Generated`, is left out of
/// the traversals of a run, unless the settings include it.
public class GeneratedCodeTest extends MetricsRunnerTestCase {

    private StauMetroConfig config;
    private boolean saved;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        config = StauMetroConfig.getInstance();
        saved = config.isIncludeGeneratedCode();
        config.setIncludeGeneratedCode(false);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            config.setIncludeGeneratedCode(saved);
        } finally {
            super.tearDown();
        }
    }

    public void testFileUnderAGeneratedSourceRootIsNotTraversedUnlessTheSettingsIncludeIt() {
        underGeneratedRoot("gen/G.java", "package gen; public class G {}", file -> {
            final PsiClass g = ((PsiJavaFile) file).getClasses()[0];
            final AnalysisScope scope = new AnalysisScope(getProject());

            assertTrue(scope.contains(file.getVirtualFile()));
            assertTrue(GeneratedCode.isGenerated(file));
            assertFalse(TraversedFiles.isTraversable(file));
            assertFalse(TraversedFiles.isTraversed(scope, g));

            config.setIncludeGeneratedCode(true);
            assertTrue(TraversedFiles.isTraversable(file));
            assertTrue(TraversedFiles.isTraversed(scope, g));
            // the scope lists its files without the generated sources, and then no longer contains them
            assertTrue(scope.getFileCount() > 0);
            assertFalse(scope.contains(file.getVirtualFile()));
            assertTrue(TraversedFiles.isTraversed(scope, g));
            assertEquals(List.of(file.getVirtualFile()), TraversedFiles.generatedFilesLeftOutByTheScope(scope));

            config.setIncludeGeneratedCode(false);
            assertEmpty(TraversedFiles.generatedFilesLeftOutByTheScope(scope));
        });
    }

    // A scope with nothing but generated code has a file to measure only when the settings include it
    public void testAScopeOfGeneratedCodeHasSourcesOnlyWhenTheSettingsIncludeIt() {
        underGeneratedRoot("gen/G.java", "package gen; public class G {}", file -> {
            assertFalse(TraversedFiles.hasSource(new AnalysisScope(getProject())));

            config.setIncludeGeneratedCode(true);
            final AnalysisScope scope = new AnalysisScope(getProject());
            assertTrue(TraversedFiles.hasSource(scope));
            // also once the scope has listed its files, without the generated ones
            scope.getFileCount();
            assertTrue(TraversedFiles.hasSource(scope));
        });
    }

    public void testClassesAnnotatedWithTheKnownGeneratedAnnotationsAreNotTraversed() {
        // all three are of retention SOURCE, as the real ones
        for (String annotationPackage : new String[]{"javax.annotation", "javax.annotation.processing",
                "jakarta.annotation"}) {
            addGeneratedAnnotation(annotationPackage, "@java.lang.annotation.Retention("
                    + "java.lang.annotation.RetentionPolicy.SOURCE)");
        }

        assertNotTraversable("package p; @javax.annotation.Generated(\"x\") public class A {}");
        assertNotTraversable("package p; import javax.annotation.processing.Generated; "
                + "@Generated(\"x\") public class B {}");
        assertNotTraversable("package p; @jakarta.annotation.Generated(\"x\") public class C {}");
    }

    public void testAnyOtherGeneratedAnnotationCountsUnlessItsRetentionIsSource() {
        addGeneratedAnnotation("lombok", "@java.lang.annotation.Retention("
                + "java.lang.annotation.RetentionPolicy.CLASS)");
        addGeneratedAnnotation("runtime", "@java.lang.annotation.Retention("
                + "java.lang.annotation.RetentionPolicy.RUNTIME)");
        addGeneratedAnnotation("plain", "");
        addGeneratedAnnotation("source", "@java.lang.annotation.Retention("
                + "java.lang.annotation.RetentionPolicy.SOURCE)");

        assertNotTraversable("package p; @lombok.Generated public class A {}");
        assertNotTraversable("package p; @runtime.Generated public class B {}");
        assertNotTraversable("package p; @plain.Generated public class C {}");
        assertTraversable("package p; @source.Generated public class D {}");
    }

    public void testAnUnresolvedOrOtherAnnotationDoesNotCount() {
        assertTraversable("package p; @Generated public class A {}");
        assertTraversable("package p; @Deprecated public class B {}");
    }

    public void testAFileWithAHandWrittenClassBesideTheGeneratedOneIsTraversed() {
        addGeneratedAnnotation("lombok", "");

        assertTraversable("package p; @lombok.Generated class A {} class B {}");
        // a nested class does not make the file generated
        assertTraversable("package p; class C { @lombok.Generated static class D {} }");
    }

    public void testAGeneratedClassIsTraversedWhenTheSettingsIncludeIt() {
        addGeneratedAnnotation("lombok", "");
        final PsiFile file = myFixture.addClass("package p; @lombok.Generated public class A {}")
                .getContainingFile();
        config.setIncludeGeneratedCode(true);

        assertTrue(GeneratedCode.isGenerated(file));
        assertTrue(TraversedFiles.isTraversable(file));
    }

    public void testARunLeavesGeneratedCodeOut() {
        addGeneratedAnnotation("lombok", "");
        myFixture.addClass("package p; public class A {}");
        myFixture.addClass("package p; @lombok.Generated public class AImpl extends A { A a; }");

        underGeneratedRoot("gen/G.java", "package gen; public class G extends p.A { p.A a; }", file -> {
            final MetricsRun run = calculateInBackground(profile(ProjectMetrics.NUM_CLASSES,
                    ClassMetrics.NUM_DEPENDENTS, ClassMetrics.NUM_CHILDREN), new AnalysisScope(getProject()));

            // A and the annotation type lombok.Generated
            assertEquals(2.0, value(run, MetricLevel.PROJECT, ProjectMetrics.NUM_CLASSES, "project"));
            assertEquals(0.0, value(run, MetricLevel.CLASS, ClassMetrics.NUM_DEPENDENTS, "p.A"));
            assertEquals(0.0, value(run, MetricLevel.CLASS, ClassMetrics.NUM_CHILDREN, "p.A"));
            assertNull(value(run, MetricLevel.CLASS, ClassMetrics.NUM_DEPENDENTS, "p.AImpl"));
            assertNull(value(run, MetricLevel.CLASS, ClassMetrics.NUM_DEPENDENTS, "gen.G"));
        });
    }

    public void testARunMeasuresGeneratedCodeWhenTheSettingsIncludeIt() {
        addGeneratedAnnotation("lombok", "");
        myFixture.addClass("package p; public class A {}");
        myFixture.addClass("package p; @lombok.Generated public class AImpl extends A { A a; }");

        underGeneratedRoot("gen/G.java", "package gen; public class G extends p.A { p.A a; }", file -> {
            config.setIncludeGeneratedCode(true);
            final MetricsRun run = calculateInBackground(profile(ProjectMetrics.NUM_CLASSES,
                    ClassMetrics.NUM_DEPENDENTS, ClassMetrics.NUM_CHILDREN), new AnalysisScope(getProject()));

            assertEquals(4.0, value(run, MetricLevel.PROJECT, ProjectMetrics.NUM_CLASSES, "project"));
            assertEquals(2.0, value(run, MetricLevel.CLASS, ClassMetrics.NUM_DEPENDENTS, "p.A"));
            assertEquals(2.0, value(run, MetricLevel.CLASS, ClassMetrics.NUM_CHILDREN, "p.A"));
            assertNotNull(value(run, MetricLevel.CLASS, ClassMetrics.NUM_DEPENDENTS, "gen.G"));
        });
    }

    // MTR-164: the setting the project shares in .idea/stau-metro-run.xml goes before that of the IDE, both ways
    public void testTheSettingOfTheProjectDecidesWhetherARunMeasuresGeneratedCode() {
        addGeneratedAnnotation("lombok", "");
        myFixture.addClass("package p; public class A {}");
        myFixture.addClass("package p; @lombok.Generated public class AImpl extends A {}");

        // A and the annotation type lombok.Generated, with the IDE leaving generated code out
        assertEquals(2.0, classesOfARun());

        SharedRunSettings.share(getProject(), new RunSettings(true, false, false, false), getTestRootDisposable());
        assertEquals(3.0, classesOfARun());

        config.setIncludeGeneratedCode(true);
        SharedRunSettings.share(getProject(), RunSettings.DEFAULT, getTestRootDisposable());
        assertEquals(2.0, classesOfARun());

        // without the file, the IDE again
        SharedRunSettings.share(getProject(), null, getTestRootDisposable());
        assertEquals(3.0, classesOfARun());
    }

    private Double classesOfARun() {
        final MetricsRun run = calculateInBackground(profile(ProjectMetrics.NUM_CLASSES),
                new AnalysisScope(getProject()));
        return value(run, MetricLevel.PROJECT, ProjectMetrics.NUM_CLASSES, "project");
    }

    private void addGeneratedAnnotation(String packageName, String retention) {
        myFixture.addClass("package " + packageName + "; " + retention + " public @interface Generated { "
                + "String[] value() default {}; }");
    }

    private void assertNotTraversable(String source) {
        final PsiFile file = myFixture.addClass(source).getContainingFile();
        assertTrue(file.getName(), GeneratedCode.isGenerated(file));
        assertFalse(file.getName(), TraversedFiles.isTraversable(file));
    }

    private void assertTraversable(String source) {
        final PsiFile file = myFixture.addClass(source).getContainingFile();
        assertFalse(file.getName(), GeneratedCode.isGenerated(file));
        assertTrue(file.getName(), TraversedFiles.isTraversable(file));
    }

    // A source root marked as generated inside the source root, with the file in it, for the test
    private void underGeneratedRoot(String relativePath, String text, Consumer<PsiFile> test) {
        final VirtualFile srcRoot = ModuleRootManager.getInstance(getModule()).getSourceRoots()[0];
        try {
            final VirtualFile gen = WriteAction.computeAndWait(
                    () -> srcRoot.createChildDirectory(this, "generated"));
            PsiTestUtil.addSourceRoot(getModule(), gen, JavaSourceRootType.SOURCE,
                    JpsJavaExtensionService.getInstance().createSourceRootProperties("", true));
            try {
                final PsiFile file = WriteAction.computeAndWait(() -> {
                    VirtualFile dir = gen;
                    final String[] parts = relativePath.split("/");
                    for (int i = 0; i < parts.length - 1; i++) {
                        dir = dir.createChildDirectory(this, parts[i]);
                    }
                    final VirtualFile created = dir.createChildData(this, parts[parts.length - 1]);
                    VfsUtil.saveText(created, text);
                    return PsiManager.getInstance(getProject()).findFile(created);
                });
                assertNotNull(file);
                test.accept(file);
            } finally {
                PsiTestUtil.removeSourceRoot(getModule(), gen);
                WriteAction.runAndWait(() -> gen.delete(this));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
