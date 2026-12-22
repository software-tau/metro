package stau.metro.hotspots;

import com.intellij.psi.PsiFile;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.run.MetricsRun;
import stau.metro.testutil.BackgroundRun;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/// The design smells of Java and Kotlin code measured with the **Design smells** profile, from the code to the names.
public class MeasuredSmellsTest extends MetricTestCase {

    private static final long TIMEOUT_MS = 60_000;

    // The ids of the smells of the hot spots of the files that have some, by element
    private Map<String, List<String>> smells(List<PsiFile> files) {
        final MetricsProfile profile = MetricsProfileRepository.getInstance().getPrebuiltProfile("design-smells");
        assertNotNull(profile);
        final MetricsRun run = BackgroundRun.calculate(getProject(), scopeOf(files), profile, TIMEOUT_MS);
        assertEquals(Set.of(), run.getFailedMetrics());
        assertEquals(Set.of(), run.getPartialMetrics());
        return HotSpotFinder.find(run, null, profile).hotSpots().stream().filter(spot -> !spot.smells().isEmpty())
                .collect(Collectors.toMap(HotSpot::element,
                        spot -> spot.smells().stream().map(smell -> smell.smell().id()).toList(), (a, b) -> a,
                        TreeMap::new));
    }

    private static String repeat(int from, int to, String text) {
        return IntStream.range(from, to).mapToObj(i -> text.replace("#", String.valueOf(i)))
                .collect(Collectors.joining());
    }

    public void testJavaCode() {
        final List<PsiFile> files = addClasses(
                "package p; public class Data { public int " + "a0, a1, a2, a3, a4, a5; }",
                "package p; public class Service {" + repeat(0, 9, " public void op#() { }") + " }",
                repeatClass(),
                // each method uses a field of its own, so no two of them are connected
                "package p; public class God {" + repeat(0, 10, """
                         private int f#;
                         public int m#(int x) {
                           if (x > 1) f#++; if (x > 2) f#++; if (x > 3) f#++; if (x > 4) f#++; return f#;
                         }
                        """)
                        + " public int data(Data d) { return d.a0 + d.a1 + d.a2 + d.a3 + d.a4 + d.a5 + f0; } }",
                "package p; public class Methods {\n"
                        + " int envy(Data d) { return d.a0 + d.a1 + d.a2 + d.a3 + d.a4 + d.a5; }\n"
                        + " int brain(int a, int b, int c, int d, int e, int f, int g) {\n int r = 0;\n"
                        + " if (a > 0) {\n if (b > 0) {\n if (c > 0) {\n r = d + e + f + g;\n }\n }\n }\n"
                        + repeat(0, 60, " r += #;\n") + " return r;\n }\n"
                        + " void intensive(Service s, int x) { if (x > 0) { if (x > 1) {"
                        + repeat(0, 8, " s.op#();") + " } } }\n"
                        + " void dispersed(" + parameters() + " int x) { if (x > 0) { if (x > 1) {"
                        + repeat(0, 8, " s#.run();") + " } } }\n"
                        + " int plain(int x) { return x + 1; }\n}");

        assertEquals(Map.of("p.God", List.of("god-class"),
                "p.God.data(Data)", List.of("feature-envy"),
                "p.Methods.envy(Data)", List.of("feature-envy"),
                "p.Methods.brain(int, int, int, int, int, int, int)", List.of("brain-method"),
                "p.Methods.intensive(Service, int)", List.of("intensive-coupling"),
                "p.Methods.dispersed(S0, S1, S2, S3, S4, S5, S6, ...)", List.of("dispersed-coupling")),
                smells(files));
    }

    private static String parameters() {
        return repeat(0, 8, " S# s#,");
    }

    private static String repeatClass() {
        return "package p; public class S0 { public void run() { } }"
                + repeat(1, 8, " class S# { public void run() { } }");
    }

    public void testKotlinCode() {
        final PsiFile file = myFixture.addFileToProject("k/Smells.kt", "package k\n"
                + "class Data { var a0 = 0; var a1 = 0; var a2 = 0; var a3 = 0; var a4 = 0; var a5 = 0 }\n"
                + "class Service {" + repeat(0, 9, " fun op#() { }\n") + " }\n"
                + "class God {\n" + repeat(0, 10, " private var f# = 0\n fun m#(x: Int): Int {\n"
                + " if (x > 1) f#++\n if (x > 2) f#++\n if (x > 3) f#++\n if (x > 4) f#++\n return f#\n }\n")
                + " fun data(d: Data): Int = d.a0 + d.a1 + d.a2 + d.a3 + d.a4 + d.a5 + f0\n}\n"
                + "class Methods {\n fun envy(d: Data): Int = d.a0 + d.a1 + d.a2 + d.a3 + d.a4 + d.a5\n"
                + " fun intensive(s: Service, x: Int) { if (x > 0) { if (x > 1) {\n" + repeat(0, 8, " s.op#()\n")
                + " } } }\n}\n");

        final Map<String, List<String>> smells = smells(List.of(file));

        assertEquals(List.of("god-class"), smells.get("k.God"));
        assertEquals(List.of("feature-envy"), smells.get(only(smells, "k.Methods.envy(")));
        assertEquals(List.of("intensive-coupling"), smells.get(only(smells, "k.Methods.intensive(")));
        assertEquals(smells.toString(), 4, smells.size());   // and God.data()
    }

    private static String only(Map<String, List<String>> smells, String prefix) {
        return smells.keySet().stream().filter(element -> element.startsWith(prefix)).findFirst()
                .orElseThrow(() -> new AssertionError(prefix + " is not in " + smells));
    }
}
