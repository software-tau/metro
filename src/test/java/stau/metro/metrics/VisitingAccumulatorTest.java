package stau.metro.metrics;

import com.intellij.analysis.AnalysisScope;
import com.intellij.psi.JavaRecursiveElementVisitor;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiRecursiveElementVisitor;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.aggregate.RowCountAccumulator;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.metrics.project.ProjectMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class VisitingAccumulatorTest extends MetricTestCase {

    private Set<String> visitedFiles(PsiElementVisitor visitor, Set<String> names) {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("p/A.java", "package p; class A {}"),
                myFixture.addFileToProject("p/K.kt", "package p\nfun f() = 1\n"),
                myFixture.addFileToProject("p/notes.xml", "<a>\n  <b/>\n</a>\n"));
        final VisitingAccumulator accumulator =
                new VisitingAccumulator(ProjectMetrics.NUM_MODULES_IN_PROJECT) {
            @Override
            protected PsiElementVisitor createVisitor() {
                return visitor;
            }

            @Override
            public void finish(ResultSink sink) {
            }
        };
        accumulator.start(new SimpleRunContext(getProject(), new AnalysisScope(getProject())));
        for (PsiFile file : files) {
            accumulator.processFile(file);
        }
        return names;
    }

    public void testAJavaVisitorOnlyVisitsJavaFiles() {
        final Set<String> names = new HashSet<>();
        visitedFiles(new JavaRecursiveElementVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                names.add(element.getContainingFile().getName());
                super.visitElement(element);
            }
        }, names);
        assertEquals(Set.of("A.java"), names);
    }

    // Guard: passes before the change too; it fixes the default for visitors that are not Java ones
    public void testAnyOtherVisitorVisitsEveryFile() {
        final Set<String> names = new HashSet<>();
        visitedFiles(new PsiRecursiveElementVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                names.add(element.getContainingFile().getName());
                super.visitElement(element);
            }
        }, names);
        assertEquals(Set.of("A.java", "K.kt", "notes.xml"), names);
    }

    private Set<String> visitedByRowAccumulator(Metric metric) {
        final Set<String> names = new HashSet<>();
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("p/A.java", "package p; class A {}"),
                myFixture.addFileToProject("p/K.kt", "package p\nfun f() = 1\n"));
        final RowCountAccumulator accumulator = new RowCountAccumulator(metric) {
            @Override
            protected PsiElementVisitor createVisitor() {
                return new PsiRecursiveElementVisitor() {
                    @Override
                    public void visitFile(@NotNull PsiFile file) {
                        names.add(file.getName());
                    }
                };
            }
        };
        accumulator.start(new SimpleRunContext(getProject(), new AnalysisScope(getProject())));
        for (PsiFile file : files) {
            accumulator.processFile(file);
        }
        return names;
    }

    // The case of FileMeasureCalculator: package.loc has no Kotlin contribution, so its visitor sees the Kotlin file
    public void testARowAccumulatorWithoutContributionVisitsKotlinWithItsVisitor() {
        assertEquals(Set.of("A.java", "K.kt"), visitedByRowAccumulator(PackageMetrics.LINES_OF_CODE));
    }

    public void testARowAccumulatorWithAContributionLeavesKotlinToIt() {
        assertEquals(Set.of("A.java"), visitedByRowAccumulator(PackageMetrics.TOTAL_CYCLOMATIC_COMPLEXITY));
    }
}
