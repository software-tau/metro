package stau.metro.breakdown;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.ActionLink;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.KeptCycles;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/// The popup with the dependency cycle that a value counts ([CyclePopup]).
public class CyclePopupTest extends MetricTestCase {

    private static final Metric OF_CLASSES = ClassMetrics.NUM_CYCLIC_DEPENDENCIES;
    private static final Metric OF_PACKAGES = PackageMetrics.NUM_CYCLIC_DEPENDENCIES;

    private final List<Double> explained = new ArrayList<>();

    private MetricsRun measure() {
        return KeptCycles.calculate(getProject(), new AnalysisScope(getProject()));
    }

    private @NotNull ShownTree shown(MetricsRun run, Metric metric, String element, Consumer<DetailTreePanel> reader) {
        final CycleRequest request = CycleRequest.of(run, metric, element, explained::add);
        assertNotNull("no cycles of " + element, request);
        final ShownTree shown = ShownTree.of(() -> CyclePopup.show(getProject(), request,
                new RelativePoint(new JPanel(), new Point())), reader);
        assertNotNull("no popup", shown);
        return shown;
    }

    private ShownTree shown(MetricsRun run, Metric metric, String element) {
        return shown(run, metric, element, panel -> {
        });
    }

    // A -> B -> C -> A is the shortest cycle of A; D and E are in the group too, by B -> D -> E -> B
    private List<PsiFile> addTwoCycles() {
        return addClasses("package p;\npublic class A {\n    B b;\n    B other = new B();\n    static class Inner { }\n}",
                "package p;\npublic class B {\n    C c;\n    D d;\n}",
                "package p;\npublic class C {\n    A a;\n}",
                "package p;\npublic class D {\n    E e;\n}",
                "package p;\npublic class E {\n    B b;\n}");
    }

    private static void press(DetailTreePanel panel, int row, int key) {
        panel.tree().setSelectionRow(row);
        panel.tree().getActionForKeyStroke(KeyStroke.getKeyStroke(key, 0)).actionPerformed(null);
        ShownBreakdown.waitForPopup();
    }

    public void testTheShortestCycleWithItsCodeAndTheRestOfTheGroup() {
        addTwoCycles();
        final MetricsRun run = measure();
        Languages.english(() -> {
            assertEquals(new ShownTree("Cyclic Dependencies 4",
                    List.of("p.A", "The shortest cycle: 3 of the 5 classes that all depend on each other"),
                    List.of("A → B  2 lines", "  3  B b;", "  4  B other = new B();",
                            "B → C  1 line", "  3  C c;",
                            "C → A  1 line", "  3  A a;",
                            "2 more classes of the group  choose one to see the way to it and back",
                            "  D  p", "  E  p"), 8, List.of("Explain This Metric")), shown(run, OF_CLASSES, "p.A"));
            assertEquals("the class of the row counts as part of its top-level one",
                    List.of("p.A.Inner", "Nested class: its cycles are those of A",
                            "The shortest cycle: 3 of the 5 classes that all depend on each other"),
                    shown(run, OF_CLASSES, "p.A.Inner").notes());
        });
        Languages.spanish(() -> {
            final ShownTree shown = shown(run, OF_CLASSES, "p.A");
            assertEquals("El ciclo más corto: 3 de las 5 clases que dependen unas de otras", shown.notes().get(1));
            assertEquals("A → B  2 líneas", shown.rows().getFirst());
            assertEquals("2 clases más del grupo  elige una para ver el camino hasta ella y la vuelta",
                    shown.rows().get(7));
        });
    }

    public void testTwoClassesAndACycleWithTheWholeGroup() {
        addClasses("package p; public class A { B b; }", "package p; public class B { A a; }",
                "package q; public class X { Y y; }", "package q; public class Y { Z z; }",
                "package q; public class Z { X x; }");
        final MetricsRun run = measure();
        Languages.english(() -> {
            assertEquals("These two classes depend on each other", shown(run, OF_CLASSES, "p.B").notes().get(1));
            assertEquals("A cycle through the 3 classes that all depend on each other",
                    shown(run, OF_CLASSES, "q.X").notes().get(1));
        });
        Languages.spanish(() -> {
            assertEquals("Estas dos clases dependen la una de la otra", shown(run, OF_CLASSES, "p.B").notes().get(1));
            assertEquals("Un ciclo que pasa por las 3 clases que dependen unas de otras",
                    shown(run, OF_CLASSES, "q.X").notes().get(1));
        });
    }

    public void testAnotherClassOfTheGroupAndBack() {
        addTwoCycles();
        final MetricsRun run = measure();
        Languages.english(() -> {
            final ShownTree through = shown(run, OF_CLASSES, "p.A", panel -> {
                panel.tree().expandRow(7);
                press(panel, 9, KeyEvent.VK_ENTER);
            });
            assertEquals(List.of("p.A", "The shortest way from A to E and back"), through.notes());
            assertEquals(List.of("A → B  2 lines", "B → D  1 line", "D → E  1 line", "E → B  1 line", "B → C  1 line",
                    "C → A  1 line"), through.rows().stream().filter(row -> !row.startsWith(" ")).toList());
            assertEquals(List.of("Back to the Shortest Cycle", "Explain This Metric"), through.links());

            assertEquals(shown(run, OF_CLASSES, "p.A"), shown(run, OF_CLASSES, "p.A", panel -> {
                panel.tree().expandRow(7);
                press(panel, 9, KeyEvent.VK_ENTER);
                UIUtil.findComponentsOfType(panel, ActionLink.class).getFirst().doClick();
                ShownBreakdown.waitForPopup();
            }));
        });
    }

    public void testALineOpensItsCodeAndAStepOpensAndCloses() {
        final PsiFile file = addTwoCycles().getFirst();
        final MetricsRun run = measure();
        Languages.english(() -> {
            shown(run, OF_CLASSES, "p.A", panel -> {
                assertEquals(8, panel.tree().getRowCount());
                press(panel, 0, KeyEvent.VK_ENTER);
                assertEquals("closed", 6, panel.tree().getRowCount());
                press(panel, 0, KeyEvent.VK_ENTER);
                assertEquals(8, panel.tree().getRowCount());
                assertEmpty(FileEditorManager.getInstance(getProject()).getOpenFiles());
                press(panel, 2, KeyEvent.VK_ENTER);
            });
        });
        final Editor editor = FileEditorManager.getInstance(getProject()).getSelectedTextEditor();
        assertNotNull(editor);
        assertEquals(file.getFileDocument(), editor.getDocument());
        assertEquals("the line of the other use", 3, editor.getCaretModel().getLogicalPosition().line);
    }

    public void testBetweenPackagesEachStepHasItsClasses() {
        addClasses("package a; public class A1 {\n    b.B b;\n}", "package a; public class A2 {\n    b.C c;\n}",
                "package b; public class B {\n    int x;\n    a.A1 a;\n}", "package b; public class C { }",
                "package c; public class Alone { a.A1 a; }");
        final MetricsRun run = measure();
        Languages.english(() -> {
            assertEquals(new ShownTree("Cyclic Dependencies 1",
                    List.of("b", "These two packages depend on each other"),
                    List.of("b → a  1 dependency between classes", "  B → A1",
                            "a → b  2 dependencies between classes", "  A1 → B", "  A2 → C"),
                    5, List.of("Explain This Metric")), shown(run, OF_PACKAGES, "b"));
            shown(run, OF_PACKAGES, "b", panel -> press(panel, 1, KeyEvent.VK_ENTER));
        });
        final Editor editor = FileEditorManager.getInstance(getProject()).getSelectedTextEditor();
        assertNotNull("the first line that uses the class", editor);
        assertEquals(2, editor.getCaretModel().getLogicalPosition().line);
        assertNull(CycleRequest.of(run, OF_PACKAGES, "c", explained::add));
    }

    public void testThePackagesWithoutWhatAllHaveBefore() {
        addClasses("package org.shop.cart; public class A { org.shop.cart.api.B b; }",
                "package org.shop.cart.api; public class B { org.shop.cars.C c; }",
                "package org.shop.cars; public class C { org.shop.cart.A a; }");
        final MetricsRun run = measure();
        Languages.english(() -> {
            final ShownTree shown = shown(run, OF_PACKAGES, "org.shop.cart");
            assertEquals("org.shop.cart", shown.notes().getFirst());
            assertEquals(List.of("cart → cart.api", "cart.api → cars", "cars → cart"), shown.rows().stream()
                    .filter(row -> !row.startsWith(" ")).map(row -> row.replaceAll("  .*", "")).toList());
        });
    }

    public void testClassesOfTheSameName() {
        addClasses("package p; public class Shop { q.Shop other; }",
                "package q; public class Shop { p.Shop back; }");
        final MetricsRun run = measure();
        Languages.english(() -> assertEquals(List.of("p.Shop → q.Shop  1 line", "  1  package p; public class Shop { q.Shop other; }",
                "q.Shop → p.Shop  1 line", "  1  package q; public class Shop { p.Shop back; }"),
                shown(run, OF_CLASSES, "p.Shop").rows()));
    }

    public void testMoreStepsThanFitAreClosed() {
        addClasses(IntStream.range(0, 10).mapToObj(i -> "package p; public class C" + i + " { C" + (i + 1) % 10 + " next; }")
                .toArray(String[]::new));
        final MetricsRun run = measure();
        Languages.english(() -> {
            final ShownTree shown = shown(run, OF_CLASSES, "p.C0");
            assertEquals(20, shown.rows().size());
            assertEquals("the whole cycle is seen", 10, shown.open());
        });
    }

    public void testTheCodeHasChangedSinceItWasMeasured() {
        final PsiFile file = addTwoCycles().getFirst();
        final MetricsRun run = measure();
        final Document document = file.getFileDocument();
        WriteCommandAction.runWriteCommandAction(getProject(), () -> {
            document.setText("package p;\npublic class A {\n}");
            PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
        });
        Languages.english(() -> assertEquals("A → B  not in the code any more",
                shown(run, OF_CLASSES, "p.A").rows().getFirst()));
    }

    public void testTheHelpOfTheMetricHasTheValue() {
        addTwoCycles();
        final MetricsRun run = measure();
        Languages.english(() -> {
            shown(run, OF_CLASSES, "p.A", panel ->
                    UIUtil.findComponentsOfType(panel, ActionLink.class).getLast().doClick());
        });
        assertEquals(List.of(4.0), explained);
    }

    public void testWithoutCyclesThereIsNothingToShow() {
        addClasses("package p; public class A { B b; }", "package p; public class B { }");
        final MetricsRun run = measure();
        assertNull("no cycle", CycleRequest.of(run, OF_CLASSES, "p.A", explained::add));
        assertNull("not measured", CycleRequest.of(run, OF_CLASSES, "p.Other", explained::add));
        assertNull("another metric", CycleRequest.of(run, ClassMetrics.NUM_DEPENDENCIES, "p.A", explained::add));
        assertNull("no results", CycleRequest.of(null, OF_CLASSES, "p.A", explained::add));
    }
}
