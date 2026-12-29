package stau.metro.metrics.dependency;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.ExtensionTestUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.DependencySink;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.RowContribution;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.dependency.DependencyCycles.ClassUse;
import stau.metro.metrics.dependency.DependencyCycles.Dependency;
import stau.metro.metrics.dependency.DependencyCycles.Place;
import stau.metro.metrics.kotlin.KotlinFixtures;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.KeptCycles;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static stau.metro.testutil.LoggedErrors.loggedErrors;

/// The code of each dependency of a cycle ([DependencyPlaces]), of the cycles that a run keeps.
public class DependencyPlacesTest extends MetricTestCase {

    private MetricsRun measure() {
        return KeptCycles.calculate(getProject(), new AnalysisScope(getProject()));
    }

    // `p.A -> p.B: 3 private B b; | 5 b.go();` for each step of the shortest cycle of the element
    private List<String> cycleOf(MetricsRun run, Metric metric, String element) {
        final Place place = KeptCycles.placeOf(run, metric, element);
        assertNotNull(element, place);
        final List<String> steps = new ArrayList<>();
        for (final Dependency dependency : place.group().shortestCycle(place.node())) {
            for (final ClassUse use : dependency.uses()) {
                steps.add((dependency.from() == use.from() ? "" : dependency + ": ")
                        + use.from() + " -> " + use.to() + ": " + linesOf(use));
            }
        }
        return steps;
    }

    private String linesOf(ClassUse use) {
        return KotlinFixtures.inBackground(() -> {
            final List<String> lines = new ArrayList<>();
            for (final PsiElement place : DependencyPlaces.of(getProject(), use)) {
                final Document document = place.getContainingFile().getFileDocument();
                final int line = document.getLineNumber(place.getTextOffset());
                final String text = (line + 1) + " " + document.getText().lines().skip(line).findFirst().orElse("").strip();
                if (!lines.contains(text)) {
                    lines.add(text);
                }
            }
            return String.join(" | ", lines);
        });
    }

    public void testEveryKindOfUseInJava() {
        addClasses("""
                package p;
                import java.util.List;
                public class A extends Base implements
                        I,
                        J {
                    List<B> list;
                    B make() throws
                            Problem {
                        return new Helper()
                                .first()
                                .make();
                    }
                    static class Nested {
                        Object o = B.class;
                    }
                }
                """,
                "package p; public class B { A a; }",
                "package p; public class Base { A a; }",
                "package p; public interface I { A a(); }",
                "package p; public interface J { A a(); }",
                "package p; public class Problem extends Exception { A a; }",
                "package p; public class Helper { A a; Helper first() { return this; } B make() { return null; } }");
        final MetricsRun run = measure();
        final Metric metric = ClassMetrics.NUM_CYCLIC_DEPENDENCIES;

        assertEquals(6.0, run.getResults(metric.getLevel()).getValueForMetric(metric, "p.A"));
        assertEquals(List.of("p.B -> p.A: 1 package p; public class B { A a; }",
                "p.A -> p.B: 6 List<B> list; | 7 B make() throws | 14 Object o = B.class;"), cycleOf(run, metric, "p.B"));
        assertEquals("p.A -> p.Base: 3 public class A extends Base implements", cycleOf(run, metric, "p.Base").get(1));
        assertEquals("p.A -> p.Problem: 8 Problem {", cycleOf(run, metric, "p.Problem").get(1));
        // each link of a chain of calls is in its line
        assertEquals("p.A -> p.Helper: 9 return new Helper() | 10 .first() | 11 .make();",
                cycleOf(run, metric, "p.Helper").get(1));
        assertEquals("p.A -> p.I: 4 I,", String.join("", KeptCycles.placeOf(run, metric, "p.A").group().nodes().stream()
                .filter(node -> node.name().equals("p.I"))
                .map(node -> "p.A -> p.I: " + linesOf(new ClassUse(KeptCycles.placeOf(run, metric, "p.A").node(), node)))
                .toList()));
        assertEquals("a nested class has the cycles of its class", cycleOf(run, metric, "p.A"),
                cycleOf(run, metric, "p.A.Nested"));
    }

    public void testAPackageStepHasEveryClassThatMakesIt() {
        underTestRoot(() -> {
            addClasses("package a; public class A1 { b.B b; class In { b.C c; } }",
                    "package a; public class A2 { b.B b; b.B again; }",
                    "package b; public class B { a.A1 a; }",
                    "package b; public class C { }");
            myFixture.addFileToProject("tests/a/ATest.java", "package a; public class ATest { b.C c; }");

            assertEquals(List.of(
                    "a -> b: a.A1 -> b.B: 1 package a; public class A1 { b.B b; class In { b.C c; } }",
                    "a -> b: a.A1 -> b.C: 1 package a; public class A1 { b.B b; class In { b.C c; } }",
                    "a -> b: a.A2 -> b.B: 1 package a; public class A2 { b.B b; b.B again; }",
                    "b -> a: b.B -> a.A1: 1 package b; public class B { a.A1 a; }"),
                    cycleOf(measure(), PackageMetrics.NUM_CYCLIC_DEPENDENCIES, "a"));
        });
    }

    public void testKotlinWithItsFileClassesAndCompanions() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        myFixture.addFileToProject("k/Shop.kt", """
                package k
                class Shop {
                    val cart = Cart()
                    companion object {
                        fun open() = Shop()
                    }
                }
                fun helper(shop: Shop) = shop
                """);
        myFixture.addFileToProject("k/Cart.kt", """
                package k
                class Cart {
                    fun back() {
                        helper(
                            Shop.open())
                    }
                }
                """);
        final MetricsRun run = measure();
        final Metric metric = ClassMetrics.NUM_CYCLIC_DEPENDENCIES;

        assertEquals(List.of("k.Shop -> k.Cart: 3 val cart = Cart()", "k.Cart -> k.Shop: 5 Shop.open())"),
                cycleOf(run, metric, "k.Shop"));
        assertEquals(List.of("k.ShopKt -> k.Shop: 8 fun helper(shop: Shop) = shop", "k.Shop -> k.Cart: 3 val cart = Cart()",
                "k.Cart -> k.ShopKt: 4 helper("), cycleOf(run, metric, "k.ShopKt"));
    }

    public void testAMultifileClassHasTheCodeOfAllItsFiles() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final String header = "@file:JvmMultifileClass\n@file:JvmName(\"Tools\")\npackage k\n";
        myFixture.addFileToProject("k/One.kt", header + "fun one() = 1\n");
        myFixture.addFileToProject("k/Two.kt", header + "fun two() = User()\n");
        myFixture.addFileToProject("k/User.kt", "package k\nclass User {\n    val x = one()\n}\n");

        assertEquals(List.of("k.User -> k.Tools: 3 val x = one()", "k.Tools -> k.User: 4 fun two() = User()"),
                cycleOf(measure(), ClassMetrics.NUM_CYCLIC_DEPENDENCIES, "k.User"));
    }

    public void testACycleThatTheCodeDoesNotHaveAnyMoreHasNoPlace() {
        final PsiFile file = addClasses("package p; public class A { B b; }", "package p; public class B { A a; }").get(0);
        final MetricsRun run = measure();
        final Document document = file.getFileDocument();
        WriteCommandAction.runWriteCommandAction(getProject(), () -> {
            document.setText("package p; public class A { int b; }");
            PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
        });

        assertEquals(List.of("p.A -> p.B: ", "p.B -> p.A: 1 package p; public class B { A a; }"),
                cycleOf(run, ClassMetrics.NUM_CYCLIC_DEPENDENCIES, "p.A"));
    }

    public void testARunWithoutTheseMetricsKeepsNoCycles() {
        addClasses("package p; public class A { B b; }", "package p; public class B { A a; }");

        assertNull(BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("other", List.of(ClassMetrics.NUM_DEPENDENCIES)), 120_000)
                .getDependencyCycles());
    }

    /// Fails on each `.txt` file in a way that fails the whole [DependencyMap].
    private static final class BrokenSupport implements LanguageSupport {
        @Override
        public boolean handles(@NotNull PsiFile file) {
            return file.getName().endsWith(".txt");
        }

        @Override
        public @Nullable LanguageMeasure measure(@NotNull Metric metric) {
            return null;
        }

        @Override
        public @Nullable RowContribution rowContribution(@NotNull Metric metric) {
            return null;
        }

        @Override
        public void collectDependencies(@NotNull PsiFile file, @NotNull DependencySink sink) {
            throw new NoSuchMethodError("probe");
        }
    }

    public void testWithoutTheDependenciesTheOtherMetricsHaveTheirValues() {
        ExtensionTestUtil.maskExtensions(LanguageSupport.EXTENSION_POINT_NAME, List.of(new BrokenSupport()),
                getTestRootDisposable());
        addClasses("package p; public class A { B b; }", "package p; public class B { A a; }");
        myFixture.addFileToProject("p/broken.txt", "");
        final MetricsRun[] run = new MetricsRun[1];

        final List<String> errors = loggedErrors(() -> run[0] = BackgroundRun.calculate(getProject(),
                new AnalysisScope(getProject()), BackgroundRun.enabledProfile("some",
                        ClassMetrics.NUM_CYCLIC_DEPENDENCIES, ClassMetrics.LINES_OF_CODE), 120_000));

        assertNull(run[0].getDependencyCycles());
        assertEquals(Set.of(ClassMetrics.NUM_CYCLIC_DEPENDENCIES), run[0].getFailedMetrics());
        assertNotNull(run[0].getResults(MetricLevel.CLASS).getValueForMetric(ClassMetrics.LINES_OF_CODE, "p.A"));
        assertEquals("only that of the metric: " + errors, 1, errors.size());
    }
}
