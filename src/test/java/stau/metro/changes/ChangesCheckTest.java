package stau.metro.changes;

import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiFile;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.editor.ThresholdInspection;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.ExcludedPaths;
import stau.metro.testutil.Profiles;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/// What got worse, what is new and what got better with a change, and above all what is none of that. The thresholds of
/// the Quick health check for the complexity are 10 and 20.
public class ChangesCheckTest extends ChangesFixture {

    private static final String PACKAGE = "package p;\n";

    // ---------- worse, better and new

    public void testAValueThatGoesBeyondAThresholdIsWorse() {
        final ChangesReport report = check(changed("p/Shop.java", PACKAGE + type("Shop", method("sell", 5, "x")),
                PACKAGE + type("Shop", method("sell", 12, "x"))));
        assertEquals(List.of("WORSE p.Shop.sell(int): method.cc 6 -> 13"), linesOf(report));
        assertTrue(report.isWorse());
        assertEquals(1, report.files());
    }

    public void testAValueWithinItsThresholdsIsNotWorseHoweverMuchItGrows() {
        final ChangesReport report = check(changed("p/Shop.java", PACKAGE + type("Shop", method("sell", 1, "x")),
                PACKAGE + type("Shop", method("sell", 9, "x"))));
        assertEmpty(report.elements());
        assertFalse(report.isWorse());
    }

    public void testAValueBeyondAThresholdIsWorseIfItGrowsAndBetterIfItShrinks() {
        final String before = PACKAGE + type("Shop", method("grows", 12, "x"), method("shrinks", 14, "y"),
                method("fixed", 15, "z"), method("same", 13, "w"));
        assertEquals(List.of("WORSE p.Shop.grows(int): method.cc 13 -> 14",
                        "BETTER p.Shop.fixed(int): method.cc 16 -> 3", "BETTER p.Shop.shrinks(int): method.cc 15 -> 14",
                        "BETTER p.Shop: class.wmc 58 -> 45"),
                linesOf(check(changed("p/Shop.java", before, PACKAGE + type("Shop", method("grows", 13, "x"),
                        method("shrinks", 13, "y"), method("fixed", 2, "z"), method("same", 13, "w"))))));
    }

    public void testANewElementCountsOnlyBeyondAThreshold() {
        final String shop = PACKAGE + type("Shop", method("sell", 2, "x"));
        assertEquals(List.of("NEW p.Shop.buy(int): method.cc - -> 13"), linesOf(check(changed("p/Shop.java", shop,
                PACKAGE + type("Shop", method("sell", 2, "x"), method("buy", 12, "y"), method("fine", 3, "z"))))));
    }

    public void testEveryElementOfANewFileIsNew() {
        final ChangesReport report = check(changed("p/Shop.java", null,
                PACKAGE + type("Shop", method("sell", 12, "x"), method("fine", 2, "y"))));
        assertEquals(List.of("NEW p.Shop.sell(int): method.cc - -> 13"), linesOf(report));
        assertNull(report.elements().getFirst().before());
    }

    public void testWhatChangedMostGoesFirstAndTheBetterLast() {
        final String before = PACKAGE + type("Shop", method("better", 14, "x"), method("warning", 2, "y"),
                method("error", 2, "z"));
        assertEquals(List.of("WORSE p.Shop.error(int): method.cc 3 -> 25", "WORSE p.Shop.warning(int): method.cc 3 -> 12",
                        "NEW p.Shop.brandNew(int): method.cc - -> 31", "BETTER p.Shop.better(int): method.cc 15 -> 14"),
                linesOf(check(changed("p/Shop.java", before, PACKAGE + type("Shop", method("better", 13, "x"),
                        method("warning", 11, "y"), method("error", 24, "z"), method("brandNew", 30, "w"))))).stream()
                        .filter(line -> line.contains("(int)")).map(ChangesCheckTest::onlyComplexity).toList());
    }

    // A class that was far beyond its thresholds before the changes is not what they did
    public void testTheMethodsGoBeforeTheTotalsOfTheirClass() {
        final String[] many = {method("a", 14, "x"), method("b", 14, "y"), method("c", 14, "z"), method("d", 9, "w")};
        final String large = PACKAGE + type("Large", many);
        assertEquals(List.of("WORSE p.Shop.sell(int): method.cc 6 -> 13", "WORSE p.Shop.buy(int): method.cc 11 -> 12",
                        "WORSE p.Large: class.wmc 55 -> 58"),
                linesOf(check(changed("p/Large.java", large, large.replace("int d(int a) {\n",
                                "int d(int a) {\n        if (a > 1) { a++; }\n")
                                .replaceFirst("}\n$", method("e", 1, "v") + "}\n")),
                        changed("p/Shop.java", PACKAGE + type("Shop", method("sell", 5, "x"), method("buy", 10, "y")),
                                PACKAGE + type("Shop", method("sell", 12, "x"), method("buy", 11, "y"))))).stream()
                        .filter(line -> !line.contains("Large.d")).toList());
    }

    // the other metrics of the profile that such a method goes beyond too
    private static String onlyComplexity(String line) {
        final int start = line.indexOf("method.cc");
        final int end = line.indexOf(',', start);
        return line.substring(0, line.indexOf(':') + 2) + line.substring(start, end < 0 ? line.length() : end);
    }

    // ---------- what only moved or changed its name

    public void testARenamedMethodIsTheSameOne() {
        final String before = PACKAGE + type("Shop", method("sell", 14, "x"), method("other", 1, "y"));
        assertEmpty(check(changed("p/Shop.java", before, before.replace("int sell(", "int sellAll(")
                .replace("other", "another"))).elements());
        final ChangesReport grown = check(changed("p/Shop2.java", before.replace("Shop", "Shop2"),
                PACKAGE + type("Shop2", method("sellAll", 15, "x"), method("other", 1, "y"))));
        assertEquals(List.of("WORSE p.Shop2.sellAll(int): method.cc 15 -> 16"), linesOf(grown));
        assertTrue(grown.elements().getFirst().isRenamed());
        assertEquals("sell(int)", grown.elements().getFirst().before().name());
    }

    public void testAMethodWithOtherParametersIsTheSameOneThoughItsCodeChangesToo() {
        final String before = PACKAGE + type("Shop", method("sell", 14, "x"));
        final String after = PACKAGE + type("Shop", method("sell", 12, "other").replace("(int a)", "(int a, String b)"));
        assertEquals(List.of("BETTER p.Shop.sell(int, String): method.cc 15 -> 13"),
                linesOf(check(changed("p/Shop.java", before, after))));
    }

    public void testAMethodThatMovesInItsFileIsTheSameOne() {
        assertEmpty(check(changed("p/Shop.java",
                PACKAGE + type("Shop", method("one", 14, "x"), method("two", 15, "y")),
                PACKAGE + type("Shop", method("two", 15, "y"), "    int added;\n", method("one", 14, "x")))).elements());
    }

    public void testARenamedClassIsTheSameOneWithItsMethodsAndConstructor() {
        final String constructor = method("Shop", 13, "c").replace("int Shop(", "Shop(").replace("return a;", "");
        final String before = PACKAGE + type("Shop", constructor, method("sell", 14, "x"));
        final PsiFile now = myFixture.addFileToProject("p/Store.java", before.replace("Shop", "Store"));
        assertEmpty(check(new ChangedText(now.getVirtualFile(), "Shop.java", before, null)).elements());
    }

    // As a version control system that does not follow the renames tells it
    public void testAClassMovedToAnotherPackageIsTheSameOne() {
        final String before = PACKAGE + type("Shop", method("sell", 14, "x"));
        final ChangedText added = changed("q/Shop.java", null, before.replace("package p;", "package q;"));
        assertEmpty(check(added, deleted("Shop.java", before)).elements());
        assertEmpty(check(deleted("Shop.java", before), added).elements());
    }

    public void testAMethodMovedToAnotherClassIsTheSameOne() {
        assertEmpty(check(changed("p/Shop.java", PACKAGE + type("Shop", method("sell", 14, "x"), method("a", 1, "y")),
                        PACKAGE + type("Shop", method("a", 1, "y"))),
                changed("p/Desk.java", PACKAGE + type("Desk", method("b", 1, "z")),
                        PACKAGE + type("Desk", method("b", 1, "z"), method("sell", 14, "x")))).elements());
    }

    public void testACopyOfAMethodIsNew() {
        final String sell = method("sell", 14, "x");
        assertEquals(List.of("NEW p.Shop.sellAgain(int): method.cc - -> 15"), linesOf(check(changed("p/Shop.java",
                PACKAGE + type("Shop", sell), PACKAGE + type("Shop", sell, sell.replace("sell", "sellAgain"))))));
    }

    public void testAPartTakenOutOfALongMethodIsNotANewProblem() {
        final String part = method("part", 12, "y");
        final String body = part.substring(part.indexOf("{\n") + 2, part.indexOf("        return"));
        final String whole = method("sell", 5, "x").replace("        return a;", body + "        return a;");
        final String after = method("sell", 5, "x").replace("return a;", "return part(a);");
        assertEquals(List.of("BETTER p.Shop.sell(int): method.cc 18 -> 6, "
                + "method.cognitive-complexity 17 -> 5"), linesOf(check(changed("p/Shop.java",
                PACKAGE + type("Shop", whole), PACKAGE + type("Shop", after, part)))));
    }

    public void testTwoShortElementsThatLookAlikeAreNotTheSameOne() {
        final String many = "(int a, int b, int c, int d, int e, int f, int g, int h) { return a; }\n";
        assertEquals(List.of("NEW p.Shop.two(int, int, int, int, int, int, int, ...): method.parameters - -> 8"),
                linesOf(check(changed("p/Shop.java", PACKAGE + type("Shop", "    int one() { return 1; }\n"),
                        PACKAGE + type("Shop", "    int two" + many)))));
    }

    // ---------- code that did not change

    public void testCodeFormattedInAnotherWayIsTheSame() {
        final String before = PACKAGE + type("Shop", method("sell", 14, "x"), method("wide", 60, "y"));
        assertEmpty(check(changed("p/Shop.java", before,
                before.replace("{ a +=", "{\n a +=").replace("    ", "  "))).elements());
    }

    // The average grows without a method that is worse
    public void testAClassIsNotWorseBecauseASimpleMethodGoes() {
        final String complex = method("sell", 9, "x");
        assertEmpty(check(changed("p/Shop.java", PACKAGE + type("Shop", complex, method("a", 0, "y")),
                PACKAGE + type("Shop", complex))).elements());
    }

    public void testAClassThatGrowsBeyondAThresholdIsWorse() {
        final List<String> before = List.of(method("a", 8, "x"), method("b", 8, "y"), method("c", 8, "z"));
        final String[] after = {before.get(0), before.get(1), before.get(2), method("d", 8, "v"), method("e", 8, "u"),
                method("f", 8, "w")};
        assertEquals(List.of("WORSE p.Shop: class.wmc 27 -> 54"), linesOf(check(changed("p/Shop.java",
                PACKAGE + type("Shop", before.toArray(String[]::new)), PACKAGE + type("Shop", after)))));
    }

    // ---------- what is told before a commit

    private static final String LARGE =
            type("Shop", method("a", 9, "x"), method("b", 9, "y"), method("c", 9, "z"), method("d", 9, "w"),
                    method("e", 9, "v"));

    private static String largeWith(String... more) {
        return PACKAGE + LARGE.replaceFirst("}\n$", String.join("\n", more) + "}\n");
    }

    // As when a method is split: its class was beyond a threshold before, and no method is worse
    public void testATotalThatWasBeyondItsThresholdAndGrowsIsNotToldBeforeACommit() {
        final ChangesReport report = check(changed("p/Shop.java", largeWith(), largeWith(method("small", 1, "u"))));
        assertEquals(List.of("WORSE p.Shop: class.wmc 50 -> 52"), linesOf(report));
        assertTrue("My Changes shows it", report.isWorse());
        assertFalse(report.isWorthTellingBeforeCommit());
    }

    public void testATotalIsToldBeforeACommitWhenItGoesBeyondAThresholdOrAMethodIsBeyondOne() {
        final String fine = PACKAGE + type("Shop", method("a", 9, "x"), method("b", 9, "y"), method("c", 9, "z"));
        final ChangesReport crossed = check(changed("p/Shop.java", fine, largeWith()));
        assertEquals(List.of("WORSE p.Shop: class.wmc 30 -> 50"), linesOf(crossed));
        assertTrue(crossed.isWorthTellingBeforeCommit());

        assertTrue("a new method", check(changed("p/Shop2.java", largeWith().replace("Shop", "Shop2"),
                largeWith(method("complex", 12, "u")).replace("Shop", "Shop2"))).isWorthTellingBeforeCommit());
        assertTrue("a worse method", check(changed("p/Shop3.java",
                largeWith(method("grows", 5, "u")).replace("Shop", "Shop3"),
                largeWith(method("grows", 12, "u")).replace("Shop", "Shop3"))).isWorthTellingBeforeCommit());
        assertTrue("a new class", check(changed("p/Shop4.java", null, largeWith().replace("Shop", "Shop4")))
                .isWorthTellingBeforeCommit());
    }

    // ---------- what the project says

    public void testAnAcceptedValueIsNotWorseUntilItIsWorseThanAccepted() {
        ProjectBaseline.getInstance(getProject()).accept(List.of(
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.sell(int)", 13, null),
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.buy(int)", 13, null)));
        assertEquals(List.of("WORSE p.Shop.buy(int): method.cc 6 -> 14"), linesOf(check(changed("p/Shop.java",
                PACKAGE + type("Shop", method("sell", 5, "x"), method("buy", 5, "y")),
                PACKAGE + type("Shop", method("sell", 12, "x"), method("buy", 13, "y"))))));
    }

    // Who tells that nothing got worse has to say that the project accepts something that did
    public void testTheAcceptedValuesThatWouldCountAreCounted() {
        ProjectBaseline.getInstance(getProject()).accept(List.of(
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.sell(int)", 13, null),
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Till.fresh(int)", 13, null),
                new Acceptance(MethodMetrics.CYCLOMATIC_COMPLEXITY, "p.Shop.better(int)", 15, null)));
        final ChangesReport report = check(changed("p/Shop.java",
                PACKAGE + type("Shop", method("sell", 5, "x"), method("better", 14, "y")),
                PACKAGE + type("Shop", method("sell", 12, "x"), method("better", 12, "y"))),
                changed("p/Till.java", null, PACKAGE + type("Till", method("fresh", 12, "z"))));
        assertEquals(List.of("BETTER p.Shop.better(int): method.cc 15 -> 13"), linesOf(report));
        assertEquals("sell and fresh", 2, report.accepted());
        assertFalse(report.isWorse());
    }

    public void testWhatTheCodeAsksNotToReportIsNotWorse() {
        final String quiet = "    @SuppressWarnings(\"" + ThresholdInspection.SHORT_NAME + "\")\n";
        assertEmpty(check(changed("p/Shop.java", PACKAGE + type("Shop", quiet + method("sell", 5, "x")),
                PACKAGE + type("Shop", quiet + method("sell", 12, "x"),
                        quiet + method("buy", 12, "y"))))
                .elements());
    }

    public void testOnlyTheErrorsCountIfTheInspectionReportsOnlyThem() {
        final ThresholdInspection inspection = new ThresholdInspection();
        inspection.onlyErrors = true;
        myFixture.enableInspections(inspection);
        assertEquals(List.of("WORSE p.Shop.error(int): method.cc 3 -> 22"), linesOf(check(changed("p/Shop.java",
                PACKAGE + type("Shop", method("warning", 2, "x"), method("error", 2, "y")),
                PACKAGE + type("Shop", method("warning", 12, "x"), method("error", 21, "y"))))));
    }

    public void testExcludedCodeIsNotCompared() {
        final ChangedText change = changed("p/Shop.java", PACKAGE + type("Shop", method("sell", 2, "x")),
                PACKAGE + type("Shop", method("sell", 12, "x")));
        ExcludedPaths.set(getProject(), getTestRootDisposable(), change.file());
        final ChangesReport report = check(change);
        assertEmpty(report.elements());
        assertEquals(0, report.files());
    }

    public void testTheReportTellsWhichMetricsOfTheProfileItLeavesOut() {
        final ChangesReport report = check(changed("p/Shop.java", null, PACKAGE + type("Shop", method("sell", 2, "x"))));
        assertTrue(report.hasThresholds());
        assertNotNull(report.profileName());
        assertEquals(List.of("method.mi", "class.lcom"),
                report.leftOut().stream().map(metric -> metric.getId()).toList());
    }

    // ---------- the versions

    // As a commit of some of the lines of a file
    public void testTheVersionAfterMayNotBeTheOneOfTheProject() {
        final String before = PACKAGE + type("Shop", method("sell", 2, "x"));
        final PsiFile file = myFixture.addFileToProject("p/Shop.java", PACKAGE + type("Shop", method("sell", 25, "x")));
        assertEquals(List.of("WORSE p.Shop.sell(int): method.cc 3 -> 13"), linesOf(check(new ChangedText(
                file.getVirtualFile(), file.getName(), before, PACKAGE + type("Shop", method("sell", 12, "x"))))));
        assertEmpty(check(new ChangedText(file.getVirtualFile(), file.getName(), before, before)).elements());
    }

    public void testItCanBeCancelled() {
        final ChangedText change = changed("p/Shop.java", null, PACKAGE + type("Shop", method("sell", 2, "x")));
        final EmptyProgressIndicator cancelled = new EmptyProgressIndicator();
        cancelled.cancel();
        assertTrue(inBackground(() -> {
            try {
                ProgressManager.getInstance().executeProcessUnderProgress(
                        () -> ChangesCheck.of(getProject(), List.of(change)), cancelled);
                return false;
            } catch (ProcessCanceledException e) {
                return true;
            }
        }));
    }

    // ---------- Kotlin

    public void testKotlinIsComparedTheSameWay() {
        final String before = "package p\n\nclass Till {\n" + function("sell", 5, "x") + function("moved", 1, "y")
                + "}\n\n" + function("top", 14, "z");
        final String after = "package p\n\n" + function("renamed", 14, "z") + "\nclass Till {\n"
                + function("moved", 1, "y") + function("sell", 12, "x") + function("added", 11, "w") + "}\n"
                + "@Suppress(\"" + ThresholdInspection.SHORT_NAME + "\")\n" + function("quiet", 11, "v");
        assertEquals(List.of("WORSE p.Till.sell(Int): method.cc 6 -> 13", "NEW p.Till.added(Int): method.cc - -> 12"),
                linesOf(check(changed("p/Till.kt", before, after))));
    }

    // ---------- the class that Java sees in a Kotlin file

    // Several functions of a complexity of 9, which is within its thresholds: a WMC of 9 for each
    private static String functions(String... names) {
        return Arrays.stream(names).map(name -> function(name, 8, name + "w"))
                .collect(Collectors.joining("\n"));
    }

    private static final String FIVE = "package k\n\n" + functions("a", "b", "c", "d", "e");

    public void testTheTopLevelFunctionsOfAKotlinFileAreAClassThatGetsWorse() {
        final ChangesReport report = check(changed("k/Util.kt", FIVE, FIVE + "\n" + functions("f")));
        assertEquals(List.of("WORSE k.UtilKt: class.wmc 45 -> 54"), linesOf(report));
        assertTrue(report.elements().getFirst().element().ofFile());
        assertEquals("UtilKt", report.elements().getFirst().element().name());
    }

    public void testTheClassOfANewKotlinFileIsNew() {
        assertEquals(List.of("NEW k.UtilKt: class.wmc - -> 54"),
                linesOf(check(changed("k/Util.kt", null, FIVE + "\n" + functions("f")))));
    }

    public void testTheClassOfARenamedKotlinFileIsTheSameOne() {
        final String six = FIVE + "\n" + functions("f");
        final PsiFile same = myFixture.addFileToProject("k/Helpers.kt", six);
        assertEmpty(check(new ChangedText(same.getVirtualFile(), "Util.kt", six, null)).elements());

        final PsiFile grown = myFixture.addFileToProject("k/Tools.kt", six);
        final ChangesReport report = check(new ChangedText(grown.getVirtualFile(), "Util.kt", FIVE, null));
        assertEquals(List.of("WORSE k.ToolsKt: class.wmc 45 -> 54"), linesOf(report));
        assertTrue(report.elements().getFirst().isRenamed());
        assertEquals("k.UtilKt", report.elements().getFirst().before().key());
    }

    public void testAChangeInAClassSaysNothingOfTheFunctionsBesideIt() {
        final String six = FIVE + "\n" + functions("f") + "\nclass Shop {\n";
        assertEquals(List.of("WORSE k.Shop.sell(Int): method.cc 3 -> 13"), linesOf(check(changed("k/Util.kt",
                six + function("sell", 2, "x") + "}\n", six + function("sell", 12, "x") + "}\n"))).stream()
                .map(ChangesCheckTest::onlyComplexity).toList());
    }

    public void testTheClassOfAKotlinFileCanBeSuppressedInTheFile() {
        final String suppressed = "@file:Suppress(\"StauMetroThreshold\")\n\n";
        assertEmpty(check(changed("k/Util.kt", suppressed + FIVE, suppressed + FIVE + "\n" + functions("f")))
                .elements());
    }

    // ---------- what is not known

    // Not compared, but whoever tells that nothing got worse has to know of it
    public void testAFileWithConflictsIsToldApart() {
        final PsiFile file = myFixture.addFileToProject("p/Shop.java", PACKAGE + "<<<<<<< HEAD\n"
                + type("Shop", method("sell", 12, "x")));
        final ChangesReport report = check(ChangedText.inConflict(file.getVirtualFile()),
                changed("p/Till.java", PACKAGE + type("Till", method("a", 2, "x")),
                        PACKAGE + type("Till", method("a", 12, "x"))));
        assertEquals(List.of("Shop.java"), report.conflicts());
        assertEquals(1, report.files());
        assertEquals("the one after it is judged as its own", List.of("WORSE p.Till.a(int): method.cc 3 -> 13"),
                linesOf(report));
    }

    // No other element of the file had a value of the metric before
    public void testAMethodThatGetsItsBodyIsWorse() {
        assertEquals(List.of("WORSE p.Shop.sell(int): method.cc"), linesOf(check(changed("p/Shop.java",
                PACKAGE + "public interface Shop {\n    int sell(int a);\n}\n",
                PACKAGE + "public interface Shop {\n" + method("sell", 12, "x").replace("int sell", "default int sell")
                        + "}\n"))).stream().map(line -> line.replaceFirst("(method\\.cc) .*", "$1")).toList());
    }

    public void testAMetricThatCannotBeCalculatedIsTold() {
        final MetricsProfile quick = MetricsProfileRepository.getInstance().getSelectedProfile();
        final MetricInstance complexity = quick.getMetricInstance(MethodMetrics.CYCLOMATIC_COMPLEXITY);
        final AtomicInteger left = new AtomicInteger();
        final Metric failing = (Metric) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{Metric.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("createComputation") && left.getAndDecrement() > 0) {
                        throw new IllegalStateException("on purpose");
                    }
                    return method.getName().equals("equals") ? proxy == arguments[0]
                            : method.invoke(MethodMetrics.CYCLOMATIC_COMPLEXITY, arguments);
                });
        final MetricInstance instance = new MetricInstance(failing);
        instance.copyFrom(complexity);
        final MetricsProfile profile = new MetricsProfile("Failing", List.of(instance));
        Profiles.withSelected(profile, () -> {
            final ChangedText change = changed("p/Shop.java", PACKAGE + type("Shop", method("sell", 2, "x")),
                    PACKAGE + type("Shop", method("sell", 12, "x")));
            left.set(1);
            final ChangesReport unknown = check(change);
            assertEquals("the version after has no value", List.of(), linesOf(unknown));
            assertEquals(List.of("method.cc"), unknown.failed().stream().map(Metric::getId).toList());

            final ChangesReport known = check(change);
            assertEquals(List.of("WORSE p.Shop.sell(int): method.cc 3 -> 13"), linesOf(known));
            assertEmpty(known.failed());
        });
    }
}
