package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricsProfile;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.ExtraModulesDescriptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// The keys found from the elements of a file, without a run ([FileRowKeys], [ProjectRowKeys]), are those of the rows
/// of a run of the whole project, in Java and in Kotlin, with and without namesakes in other modules and source roots.
public class ProjectRowKeysTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String LIB = "lib";
    private static final String APP = LightProjectDescriptor.TEST_MODULE_NAME;
    private static final LightProjectDescriptor TWO_MODULES = new ExtraModulesDescriptor(LIB);

    // every method, class and interface has lines of code, so a row
    private static final Map<MetricLevel, Metric> LINES = Map.of(
            MetricLevel.METHOD, MethodMetrics.LINES_OF_CODE,
            MetricLevel.CLASS, ClassMetrics.LINES_OF_CODE,
            MetricLevel.INTERFACE, InterfaceMetrics.LINES_OF_CODE);

    private static final String JAVA = """
            package p;

            import java.util.List;

            public class Shop<T> {
                private final Runnable field = new Runnable() {
                    @Override public void run() { }
                };

                public Shop() { }
                Shop(int size, String... names) { }

                void sell(int amount) { }
                void sell(List<String> names, T[] items) { }
                void sell(java.util.Date date) { }
                void sell(java.sql.Date date) { }
                static int total() {
                    class Local { int inner() { return 1; } }
                    return new Local().inner();
                }

                interface Listener { void sold(); }
                enum Kind { BIG { @Override void grow() { } }, SMALL; void grow() { } }
                record Item(String name) { Item { name = name.trim(); } }
                @interface Mark { String value(); }
            }

            class Helper { void help() { } }
            """;

    private static final String KOTLIN = """
            package p

            val top: Int
                get() = 1

            val listener = object : Runnable {
                override fun run() { }
            }

            fun f(a: Int) = a
            fun f(a: Int, vararg b: List<String>) = a
            fun String.f() = this
            fun `with spaces`() = 1

            class Till(val size: Int) {
                init { println(size) }
                constructor(name: String) : this(name.length)

                var open: Boolean = false
                    get() = field
                    set(value) { field = value }
                val String.half: Int get() = length / 2

                fun sell(amount: Int) = amount
                fun Int.sell() = this

                companion object { fun create() = Till(1) }
                object Named { fun named() = 1 }
                interface Listener { fun sold() }
                enum class Kind { BIG { override fun grow() { } }; open fun grow() { } }
                annotation class Mark(val value: String)
            }

            class Till2
            fun same() = 1
            fun same() = 2
            """;

    private VirtualFile libSrc;
    private VirtualFile appTests;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return TWO_MODULES;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        libSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + LIB + "_src");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            if (appTests != null) {
                PsiTestUtil.removeSourceRoot(getModule(), appTests);
            }
            ExtraModulesDescriptor.deleteChildren(this, libSrc);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private PsiFile addFile(VirtualFile root, String path, String text) {
        return getPsiManager().findFile(VfsTestUtil.createFile(root, path, text));
    }

    // The keys that a run of the whole project gives the elements of the file, by level and element
    private Map<MetricLevel, Map<String, PsiElement>> keysOfARun(PsiFile file) {
        final MetricsRun run = BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("p", List.copyOf(LINES.values())), 60_000);
        final Map<MetricLevel, Map<String, PsiElement>> keys = new TreeMap<>();
        for (final MetricLevel level : LINES.keySet()) {
            final MetricsResult results = run.getResults(level);
            final Map<String, PsiElement> ofLevel = new TreeMap<>();
            for (final String key : results.getMeasuredObjects()) {
                final PsiElement element = results.getElementForMeasuredObject(key);
                if (element.getContainingFile().equals(file)) {
                    ofLevel.put(key, element);
                }
            }
            keys.put(level, ofLevel);
        }
        return keys;
    }

    // The same without a run
    private static Map<MetricLevel, Map<String, PsiElement>> keysFound(PsiFile file) {
        final Map<MetricLevel, Map<String, PsiElement>> keys = new TreeMap<>();
        for (final MetricLevel level : LINES.keySet()) {
            final Map<String, PsiElement> ofLevel = new TreeMap<>();
            FileRowKeys.of(file, level).forEach((element, plain) ->
                    ofLevel.put(ProjectRowKeys.of(file, level, element, plain), element));
            keys.put(level, ofLevel);
        }
        return keys;
    }

    // @return the keys of the methods, classes and interfaces, once checked against those of the run
    private List<String> check(PsiFile file) {
        final Map<MetricLevel, Map<String, PsiElement>> expected = keysOfARun(file);
        final Map<MetricLevel, Map<String, PsiElement>> found = keysFound(file);
        assertEquals(expected, found);
        final List<String> all = new ArrayList<>();
        found.values().forEach(ofLevel -> all.addAll(ofLevel.keySet()));
        return all;
    }

    public void testJavaElements() {
        final List<String> keys = check(myFixture.addFileToProject("p/Shop.java", JAVA));

        assertContainsElements(keys, "p.Shop", "p.Shop.Listener", "p.Helper", "p.Shop.Shop()",
                "p.Shop.sell(java.util.Date)", "p.Shop.sell(java.sql.Date)", "p.Helper.help()", "p.Shop.Kind$1.grow()");
        // the platform numbers the local class too
        assertTrue(keys.toString(), keys.stream().anyMatch(key -> key.matches("p\\.Shop\\$\\d\\.run\\(\\)")));
        assertDoesntContain(keys, "p.Shop.Mark");
        assertFalse(keys.toString(), keys.stream().anyMatch(key -> key.contains("inner()") || key.contains(" [")));
    }

    // Complexity 25 and 1: with one key for both, the run had the values of one of them only
    public void testJavaOverloadsThatDifferAfterTheSeventhParameter() {
        final String seven = "String a, String b, String c, String d, String e, String f, String g, ";
        final PsiFile file = myFixture.addFileToProject("p/Report.java", "package p;\n\npublic class Report {\n"
                + "Report(" + seven + "int h) {\n" + "if (h > 0) h--;\n".repeat(24) + "}\n"
                + "Report(" + seven + "int h, int i) { }\n}\n");
        final String complex = "p.Report.Report(String, String, String, String, String, String, String, int)";
        final String simple = "p.Report.Report(String, String, String, String, String, String, String, int, int)";

        assertSameElements(check(file), "p.Report", complex, simple);

        final MetricsRun run = BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                BackgroundRun.enabledProfile("p", MethodMetrics.CYCLOMATIC_COMPLEXITY), 60_000);
        assertEquals(Map.of(complex, 25.0, simple, 1.0), run.getResults(MetricLevel.METHOD)
                .getValuesByElement(MethodMetrics.CYCLOMATIC_COMPLEXITY));
    }

    public void testKotlinElements() {
        final List<String> keys = check(myFixture.addFileToProject("p/Tills.kt", KOTLIN));

        assertContainsElements(keys, "p.Till", "p.Till.Companion", "p.Till.<init>(Int)",
                "p.Till.constructor(String)", "p.Till.open.get()", "p.Till.open.set()", "p.Till.String.half.get()",
                "p.TillsKt.top.get()", "p.TillsKt.String.f()", "p.TillsKt.with spaces()", "p.TillsKt$1.run()",
                "p.TillsKt.same()", "p.TillsKt.same()#2", "p.Till.Listener");
        assertFalse(keys.toString(), keys.stream().anyMatch(key -> key.contains(" [")));
    }

    // The file class has the name of the annotation, its functions that of the file
    public void testAKotlinFileWithJvmName() {
        final PsiFile file = myFixture.addFileToProject("p/Texts.kt",
                "@file:JvmName(\"Strings\")\npackage p\n\nfun f() = 1\n");
        assertSameElements(check(file), "p.TextsKt.f()", "p.Strings");
        assertEquals(Map.of(file, "p.Strings"), FileRowKeys.of(file, MetricLevel.CLASS));
    }

    // The class of the functions of a file has no name in the code: the file of the other one has the same name, or
    // the name of the class in the annotation
    public void testTheClassesOfKotlinFilesInTwoModules() {
        final PsiFile texts = myFixture.addFileToProject("p/Texts.kt", "package p\n\nfun f() = 1\n");
        final PsiFile strings = myFixture.addFileToProject("p/Strings.kt",
                "@file:JvmName(\"Strings\")\npackage p\n\nfun g() = 1\n");
        addFile(libSrc, "p/Texts.kt", "package p\n\nfun h() = 1\n");
        addFile(libSrc, "p/Other.kt", "@file:JvmName(\"Strings\")\npackage p\n\nfun i() = 1\n");
        addFile(libSrc, "q/Strings.kt", "@file:JvmName(\"Strings\")\npackage q\n\nfun j() = 1\n");

        assertSameElements(check(texts), "p.TextsKt [" + APP + "]", "p.TextsKt.f()");
        assertSameElements(check(strings), "p.Strings [" + APP + "]", "p.StringsKt.g()");
    }

    // One of them has the name in the annotation, and the other one in the code
    public void testTheClassOfAKotlinFileAndAJavaClassOfAnotherModule() {
        final PsiFile texts = myFixture.addFileToProject("p/Texts.kt",
                "@file:JvmName(\"Strings\")\npackage p\n\nfun f() = 1\n");
        final PsiFile strings = addFile(libSrc, "p/Strings.java", "package p; public class Strings { void g() { } }");

        assertSameElements(check(texts), "p.Strings [" + APP + "]", "p.TextsKt.f()");
        assertSameElements(check(strings), "p.Strings [" + LIB + "]", "p.Strings.g()");
    }

    public void testAClassWithTheSignOfABinaryNameInAnotherModule() {
        final String text = "package p; public class $Shop$Types { void a() { } }";
        final PsiFile app = myFixture.addFileToProject("p/$Shop$Types.java", text);
        addFile(libSrc, "p/$Shop$Types.java", text);

        assertSameElements(check(app), "p.$Shop$Types [" + APP + "]", "p.$Shop$Types.a() [" + APP + "]");
    }

    // The lines of an abstract method are measured, and its complexity is not: it has a row only in the first run
    public void testTheRowsOfAModuleHaveTheKeysOfAProjectMeasuredWithTheSameMetrics() {
        myFixture.addFileToProject("p/Shop.java", "package p; public class Shop { int sell(int a) { return a; } }");
        myFixture.addFileToProject("p/Tills.kt", "package p\n\nopen class Till { open fun open(n: Int) = n }\n");
        addFile(libSrc, "p/Shop.java", "package p; public abstract class Shop { abstract int sell(int a); }");
        addFile(libSrc, "p/Tills.kt", "package p\n\nabstract class Till { abstract fun open(n: Int): Int }\n");
        final List<String> rows = List.of("p.Shop.sell(int)", "p.Till.open(Int)");

        for (final Metric metric : List.of(MethodMetrics.LINES_OF_CODE, MethodMetrics.CYCLOMATIC_COMPLEXITY)) {
            final MetricsProfile profile = BackgroundRun.enabledProfile("p", metric);
            final MetricsRun module = BackgroundRun.calculate(getProject(), new AnalysisScope(getModule()), profile,
                    60_000);
            // not in the EDT nor in a read action, as for the command
            final Map<MetricLevel, Map<String, String>> found = PlatformTestUtil.waitForFuture(
                    ApplicationManager.getApplication().executeOnPooledThread(() ->
                            ProjectRowKeys.ofRows(getProject(), module, Map.of(MetricLevel.METHOD, rows))), 60_000);
            final List<String> whole = List.of(BackgroundRun.calculate(getProject(), new AnalysisScope(getProject()),
                    profile, 60_000).getResults(MetricLevel.METHOD).getMeasuredObjects());

            for (final String row : rows) {
                final String key = found.getOrDefault(MetricLevel.METHOD, Map.of()).getOrDefault(row, row);
                assertEquals(metric.getId(), metric == MethodMetrics.LINES_OF_CODE ? row + " [" + APP + "]" : row, key);
                assertContainsElements(whole, key);
            }
        }
    }

    public void testJavaNamesakesInAnotherModule() {
        final PsiFile app = myFixture.addFileToProject("p/Shop.java", JAVA);
        // the same class with other members, and no Helper
        final PsiFile lib = addFile(libSrc, "p/Shop.java", """
                package p;
                public class Shop<T> {
                    void sell(int amount) { }
                    void onlyInLib() { }
                    interface Listener { void sold(); }
                }
                """);
        // the word, but not the class nor the package
        myFixture.addFileToProject("p/Client.java", "package p; class Client { Shop<String> shop; }");
        myFixture.addFileToProject("q/Shop.java", "package q; public class Shop { void sell(int amount) { } }");

        final List<String> keys = check(app);
        assertContainsElements(keys, "p.Shop [" + APP + "]", "p.Shop.sell(int) [" + APP + "]",
                "p.Shop.Listener.sold() [" + APP + "]", "p.Helper", "p.Shop.total()");
        assertContainsElements(check(lib), "p.Shop [" + LIB + "]", "p.Shop.onlyInLib()");
    }

    public void testKotlinNamesakesInAnotherModule() {
        final PsiFile app = myFixture.addFileToProject("p/Tills.kt", KOTLIN);
        final PsiFile lib = addFile(libSrc, "p/Tills.kt", """
                package p

                val other = object : Runnable {
                    override fun run() { }
                }

                val top: Int
                    get() = 2

                fun `with spaces`() = 2
                fun String.f() = this
                fun onlyInLib() = 1

                class Till(val size: Int) { fun sell(amount: Int) = amount }
                """);

        assertContainsElements(check(app), "p.Till [" + APP + "]", "p.Till.<init>(Int) [" + APP + "]",
                "p.TillsKt$1.run() [" + APP + "]", "p.TillsKt.top.get() [" + APP + "]",
                "p.TillsKt.with spaces() [" + APP + "]", "p.TillsKt.f(Int)", "p.Till.open.get()");
        assertContainsElements(check(lib), "p.TillsKt.String.f() [" + LIB + "]", "p.TillsKt.onlyInLib()");
    }

    public void testNamesakesInTwoSourceRootsOfAModule() throws Exception {
        appTests = myFixture.getTempDirFixture().findOrCreateDir("tests");
        PsiTestUtil.addSourceRoot(getModule(), appTests, true);
        final String text = "package p; public class Util { void a() { } }";
        final PsiFile main = myFixture.addFileToProject("p/Util.java", text);
        final PsiFile tests = addFile(appTests, "p/Util.java", text);
        final PsiFile lib = addFile(libSrc, "p/Util.java", text);

        assertContainsElements(check(main), "p.Util [" + APP + ", src]");
        assertContainsElements(check(tests), "p.Util.a() [" + APP + ", tests]");
        assertContainsElements(check(lib), "p.Util [" + LIB + "]");
    }

    // Every key a run can give is one of those that the file alone knows to be possible
    public void testThePossibleKeysHaveTheOneOfTheRun() {
        final PsiFile app = myFixture.addFileToProject("p/Shop.java", JAVA);
        addFile(libSrc, "p/Shop.java", JAVA);
        final RowOrigin origin = RowOrigin.of(getProject(), app.getVirtualFile());
        FileRowKeys.of(app, MetricLevel.METHOD).forEach((element, plain) -> {
            final List<String> possible = RowKeys.possibleKeys(plain, origin);
            assertEquals(plain, possible.get(0));
            assertContainsElements(possible, ProjectRowKeys.of(app, MetricLevel.METHOD, element, plain));
        });
        assertEquals(List.of("p.Shop"), RowKeys.possibleKeys("p.Shop", null));
    }

    public void testOnlyMethodsClassesAndInterfacesHaveKeys() {
        final PsiFile file = myFixture.addFileToProject("p/Shop.java", JAVA);
        assertEquals(Map.of(), FileRowKeys.of(file, MetricLevel.PACKAGE));
        assertEquals(Map.of(), FileRowKeys.of(myFixture.addFileToProject("p/a.txt", "text"), MetricLevel.CLASS));
    }
}
