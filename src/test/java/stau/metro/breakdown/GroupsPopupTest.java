package stau.metro.breakdown;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.ActionLink;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.Languages;
import stau.metro.testutil.MetricTestCase;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/// The popup with the groups that a value counts ([GroupsPanel]): of the cohesion, of the response and of the coupling.
public class GroupsPopupTest extends MetricTestCase {

    private static final Metric COHESION = ClassMetrics.LACK_OF_COHESION_OF_METHODS;
    private static final Metric RESPONSE = ClassMetrics.RESPONSE_FOR_CLASS;
    private static final Metric COUPLING = ClassMetrics.COUPLING_BETWEEN_OBJECTS;

    private static final String SHOP = """
            package p;
            public class Shop {
                private int total;
                private int count;
                private String name;
                void add(int price) {
                    total += price;
                    count++;
                }
                int mean() { return total / count; }
                String title() { return name.trim(); }
                void hello() {
                    System.out.println("a");
                    System.out.println("b");
                }
            }
            """;

    private final List<ValueDetail> explained = new ArrayList<>();

    private MetricsRun measure() {
        return BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("groups", List.of(COHESION, RESPONSE, COUPLING)), 60_000);
    }

    private @Nullable BreakdownRequest request(MetricsRun run, Metric metric, String element) {
        return BreakdownRequest.ofRow(run, metric, element, explained::add);
    }

    private @NotNull ShownTree shown(MetricsRun run, Metric metric, String element, Consumer<DetailTreePanel> reader) {
        final BreakdownRequest request = request(run, metric, element);
        assertNotNull("nothing of " + element, request);
        final ShownTree shown = ShownTree.of(() -> BreakdownPopup.show(getProject(), request,
                new RelativePoint(new JPanel(), new Point())), reader);
        assertNotNull("no popup", shown);
        return shown;
    }

    private ShownTree shown(MetricsRun run, Metric metric, String element) {
        return shown(run, metric, element, panel -> {
        });
    }

    private static void press(DetailTreePanel panel, int row) {
        panel.tree().setSelectionRow(row);
        panel.tree().getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)).actionPerformed(null);
        ShownBreakdown.waitForPopup();
    }

    // Opens every row, and waits for the code of each one
    private static void openAll(DetailTreePanel panel) {
        for (int row = 0; row < panel.tree().getRowCount(); row++) {
            panel.tree().expandRow(row);
            ShownBreakdown.waitForPopup();
        }
    }

    public void testTheGroupsOfMethodsWithoutCohesion() {
        addClasses(SHOP);
        final MetricsRun run = measure();
        Languages.english(() -> assertEquals(new ShownTree("Lack of Cohesion of Methods 3",
                List.of("p.Shop", "3 groups of methods that share no field and do not call each other: each could be a class"),
                List.of("2 methods  linked by total, count", "  6  add(int)  uses total, count", "  10  mean()  uses total, count",
                        "11  title()  uses name", "12  hello()  uses no field"),
                5, List.of("Explain This Metric")), shown(run, COHESION, "p.Shop")));
        Languages.spanish(() -> assertEquals(List.of("2 métodos  unidos por total, count",
                "  6  add(int)  usa total, count", "  10  mean()  usa total, count", "11  title()  usa name",
                "12  hello()  no usa ningún campo"), shown(run, COHESION, "p.Shop").rows()));
    }

    public void testMethodsThatOnlyCallEachOther() {
        addClasses("package p;\npublic class A {\n    int own;\n    void a() { own++; b(); }\n    void b() { int x = 1; }\n}");
        final MetricsRun run = measure();
        Languages.english(() -> {
            final ShownTree shown = shown(run, COHESION, "p.A");
            assertEquals(List.of("p.A", "1 group: all the methods are linked by the fields they use or by calls"),
                    shown.notes());
            assertEquals(List.of("2 methods  linked by calls", "  4  a()  uses own, b()", "  5  b()"), shown.rows());
        });
    }

    public void testTheMethodsOfTheResponseByClass() {
        addClasses(SHOP);
        final MetricsRun run = measure();
        Languages.english(() -> assertEquals(new ShownTree("Response for Class 6",
                List.of("p.Shop", "4 of its own and 2 that it calls"),
                List.of("Methods of Shop  4 methods", "  6  add(int)", "  10  mean()", "  11  title()", "  12  hello()",
                        "PrintStream  java.io · 1 method", "  println(String)  2 lines",
                        "    13  System.out.println(\"a\");", "    14  System.out.println(\"b\");",
                        "String  java.lang · 1 method", "  11  trim()"),
                9, List.of("Explain This Metric")), shown(run, RESPONSE, "p.Shop")));
    }

    private List<PsiFile> addCoupled() {
        return addClasses("package p;\npublic class A {\n    q.B b;\n    C c;\n    C other = new C();\n}",
                "package q;\npublic class B {\n}",
                "package p;\npublic class C {\n    int x;\n    A back;\n}",
                "package q;\npublic class D {\n    p.A a;\n}");
    }

    public void testTheClassesOfTheCouplingWithTheirLines() {
        addCoupled();
        final MetricsRun run = measure();
        Languages.english(() -> {
            final ShownTree shown = shown(run, COUPLING, "p.A");
            assertEquals("Coupling Between Objects 3", shown.title());
            assertEquals(List.of("p.A"), shown.notes());
            assertEquals(List.of("A uses  1 class", "  B  q", "    Looking for the code…",
                    "A is used by  1 class", "  D  q", "    Looking for the code…",
                    "In both directions  1 class", "  C  p", "    Looking for the code…"), shown.rows());
            assertEquals(6, shown.open());

            assertEquals(List.of("A uses  1 class", "  B  q", "    3  q.B b;",
                    "A is used by  1 class", "  D  q", "    3  p.A a;",
                    "In both directions  1 class", "  C  p", "    In A", "      4  C c;", "      5  C other = new C();",
                    "    In C", "      4  A back;"),
                    shown(run, COUPLING, "p.A", GroupsPopupTest::openAll).rows());
        });
    }

    public void testALineOpensItsCode() {
        final PsiFile user = addCoupled().get(3);
        final MetricsRun run = measure();
        Languages.english(() -> {
            shown(run, COUPLING, "p.A", panel -> {
                press(panel, 3);                            // D: opens it
                assertEquals(7, panel.tree().getRowCount());
                assertEmpty(FileEditorManager.getInstance(getProject()).getOpenFiles());
                press(panel, 4);
            });
        });
        final Editor editor = FileEditorManager.getInstance(getProject()).getSelectedTextEditor();
        assertNotNull(editor);
        assertEquals(user.getFileDocument(), editor.getDocument());
        assertEquals(2, editor.getCaretModel().getLogicalPosition().line);
    }

    private void change(PsiFile file, String text) {
        WriteCommandAction.runWriteCommandAction(getProject(), () -> {
            file.getFileDocument().setText(text);
            PsiDocumentManager.getInstance(getProject()).commitAllDocuments();
        });
    }

    public void testTheCodeHasChangedSinceItWasMeasured() {
        final List<PsiFile> files = addCoupled();
        final MetricsRun run = measure();
        change(files.get(3), "package q;\npublic class D {\n}");
        Languages.english(() -> assertEquals("    The code has changed and this is not there any more. "
                        + "Calculate the metrics again to see how it is now.",
                shown(run, COUPLING, "p.A", GroupsPopupTest::openAll).rows().get(5)));
    }

    public void testTheGroupsOfNowAndTheValueOfThen() {
        final PsiFile file = addClasses(SHOP).getFirst();
        final MetricsRun run = measure();
        change(file, "package p;\npublic class Shop {\n    void a() { int x = 1; }\n}");
        Languages.english(() -> {
            final ShownTree shown = shown(run, COHESION, "p.Shop");
            assertEquals("Lack of Cohesion of Methods 1", shown.title());
            assertEquals(shown.notes().toString(), 3, shown.notes().size());
            assertTrue(shown.notes().get(1), shown.notes().get(1).contains("3"));
            assertEquals(List.of("3  a()  uses no field"), shown.rows());

            change(file, "package p;\npublic class Shop {\n    void a() { }\n}");
            final ShownTree empty = shown(run, COHESION, "p.Shop");
            assertEquals("Lack of Cohesion of Methods 0", empty.title());
            assertEquals("No method counts now: constructors, methods without code and others such as toString or equals "
                    + "are left out", empty.notes().getLast());
            assertEquals(List.of(), empty.rows());
        });
    }

    public void testTheHelpOfTheMetric() {
        addCoupled();
        final MetricsRun run = measure();
        Languages.english(() -> {
            shown(run, COUPLING, "p.A", panel ->
                    UIUtil.findComponentsOfType(panel, ActionLink.class).getLast().doClick());
        });
        assertEquals("p.A", assertOneElement(explained).name());
        assertEquals(3, explained.getFirst().value());
    }

    public void testWithoutARunThatKeepsItThereIsNoCoupling() {
        final PsiFile file = addCoupled().getFirst();
        final MetricsRun run = new MetricsRun();
        run.record(COUPLING, ((com.intellij.psi.PsiJavaFile) file).getClasses()[0], 3);
        assertNull(request(run, COUPLING, "p.A"));
        assertNull("nothing coupled", request(measure(), COUPLING, "p.Other"));
    }

    // ---------- Kotlin

    private MetricsRun measureKotlin() {
        myFixture.addFileToProject("p/Shop.kt", """
                package p

                class Shop {
                    private var total = 0
                    var name = ""
                    fun add(price: Int) { total += price }
                    fun mean(count: Int) = total / count
                    fun title() = name.trimmed()
                    fun send(to: q.Post) { to.send(name) }
                }

                fun String.trimmed(): String = this

                fun all(shop: Shop) = shop.title()
                """);
        myFixture.addFileToProject("q/Post.kt", """
                package q

                class Post {
                    fun send(text: String) { last = text }
                    var last = ""
                    var from: p.Shop? = null
                }
                """);
        return measure();
    }

    public void testTheGroupsOfAKotlinClass() {
        final MetricsRun run = measureKotlin();
        Languages.english(() -> {
            final ShownTree shown = shown(run, COHESION, "p.Shop");
            assertEquals("Lack of Cohesion of Methods 2", shown.title());
            assertEquals(List.of("2 methods  linked by total", "  6  add(Int)  uses total", "  7  mean(Int)  uses total",
                    "2 methods  linked by name", "  8  title()  uses name", "  9  send(q.Post)  uses name"), shown.rows());
        });
    }

    public void testTheResponseOfAKotlinClassAndOfItsFile() {
        final MetricsRun run = measureKotlin();
        Languages.english(() -> {
            assertEquals(List.of("Methods of Shop  5 methods", "  3  Shop()", "  6  add(Int)", "  7  mean(Int)",
                    "  8  title()", "  9  send(q.Post)", "Post  q · 1 method", "  9  send(String)",
                    "ShopKt  p · 1 method", "  8  String.trimmed()"), shown(run, RESPONSE, "p.Shop").rows());
            assertEquals(List.of("Methods of ShopKt  2 methods", "  12  String.trimmed()", "  14  all(Shop)",
                    "Shop  p · 1 method", "  14  title()"), shown(run, RESPONSE, "p.ShopKt").rows());
        });
    }

    public void testTheCouplingOfAKotlinClass() {
        final MetricsRun run = measureKotlin();
        Languages.english(() ->
                assertEquals(List.of("In both directions  2 classes",
                        "  Post  q", "    In Shop", "      9  fun send(to: q.Post) { to.send(name) }",
                        "    In Post", "      6  var from: p.Shop? = null",
                        "  ShopKt  p", "    In Shop", "      8  fun title() = name.trimmed()",
                        "    In ShopKt", "      14  fun all(shop: Shop) = shop.title()"),
                        shown(run, COUPLING, "p.Shop", GroupsPopupTest::openAll).rows()));
    }
}
