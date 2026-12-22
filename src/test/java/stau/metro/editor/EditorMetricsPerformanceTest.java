package stau.metro.editor;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.run.FileRowKeys;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.Profiles;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/// The editor on a large file: about 10,000 lines (5 classes of 50 methods of 38 lines with nested control flow), in
/// Java and in Kotlin. The hints of the default options and the problems of the inspection with the Quick health check,
/// each computed from an empty cache, take less than [#LIMIT_MS] in the best of five runs after a warm-up; a second
/// collection on the unchanged file reuses the values.
public class EditorMetricsPerformanceTest extends MetricTestCase {

    /// Far above what a developer machine takes (from under a hundred milliseconds for the Java hints to a few hundred
    /// for the Kotlin inspection), so that a slow CI agent passes; a computation that grew with the size of the
    /// project, or repeated per element, would not.
    private static final long LIMIT_MS = 1_500;

    private static final int CLASSES = 5;
    private static final int METHODS = 50;
    private static final int RUNS = 5;

    private static final Set<HintOption> DEFAULTS = EnumSet.of(HintOption.CYCLOMATIC_COMPLEXITY,
            HintOption.COGNITIVE_COMPLEXITY, HintOption.WEIGHTED_METHOD_COMPLEXITY);

    public void testJavaHints() {
        final PsiFile file = bigFile("Big.java", EditorTestSupport.bigJavaFile(CLASSES, METHODS));
        assertUnderTheLimit("Java hints", file, () -> hints(file));
    }

    public void testKotlinHints() {
        final PsiFile file = bigFile("Big.kt", EditorTestSupport.bigKotlinFile(CLASSES, METHODS));
        assertUnderTheLimit("Kotlin hints", file, () -> hints(file));
    }

    public void testJavaInspection() {
        final PsiFile file = bigFile("Big.java", EditorTestSupport.bigJavaFile(CLASSES, METHODS));
        assertUnderTheLimit("Java inspection", file, () -> problems(file));
    }

    public void testKotlinInspection() {
        final PsiFile file = bigFile("Big.kt", EditorTestSupport.bigKotlinFile(CLASSES, METHODS));
        assertUnderTheLimit("Kotlin inspection", file, () -> problems(file));
    }

    public void testJavaInspectionWithEveryValueAccepted() {
        final PsiFile file = bigFile("Big.java", EditorTestSupport.bigJavaFile(CLASSES, METHODS));
        final Acceptances accepted = everyValueAccepted(file);
        assertUnderTheLimit("Java inspection, all accepted", file,
                () -> problems(file, EditorAcceptances.of(file, accepted)));
    }

    public void testKotlinInspectionWithEveryValueAccepted() {
        final PsiFile file = bigFile("Big.kt", EditorTestSupport.bigKotlinFile(CLASSES, METHODS));
        final Acceptances accepted = everyValueAccepted(file);
        assertUnderTheLimit("Kotlin inspection, all accepted", file,
                () -> problems(file, EditorAcceptances.of(file, accepted)));
    }

    public void testASecondCollectionReusesTheValues() {
        final PsiFile file = bigFile("Big.java", EditorTestSupport.bigJavaFile(CLASSES, METHODS));
        final List<Metric> metrics = MetricHints.metricsOf(DEFAULTS);
        final Map<Metric, Map<PsiElement, Double>> first = EditorTestSupport.inBackground(
                () -> FileValues.of(file).of(metrics));
        assertEquals(CLASSES * (METHODS + 1), hints(file));
        final Map<Metric, Map<PsiElement, Double>> second = EditorTestSupport.inBackground(
                () -> FileValues.of(file).of(metrics));
        for (final Metric metric : metrics) {
            assertSame(metric.getId(), first.get(metric), second.get(metric));
        }
    }

    private PsiFile bigFile(String name, String text) {
        assertTrue(name, StringUtil.countNewLines(text) > 9_500);
        return myFixture.configureByText(name, text);
    }

    // The best of RUNS runs after a warm-up, each from an empty cache; the work must find something, so that a
    // computation that failed quickly does not pass
    private void assertUnderTheLimit(String what, PsiFile file, Supplier<Integer> work) {
        final int found = measure(file, work)[0];
        assertTrue(what + " found nothing", found > CLASSES);
        long best = Long.MAX_VALUE;
        for (int run = 0; run < RUNS; run++) {
            best = Math.min(best, measure(file, work)[1]);
        }
        System.out.println(what + " over " + StringUtil.countNewLines(file.getText()) + " lines: best of " + RUNS
                + " runs " + best + " ms");
        assertTrue(what + " took " + best + " ms, over the limit of " + LIMIT_MS + " ms", best < LIMIT_MS);
    }

    // {how many items the work found, how many milliseconds it took}
    private static int[] measure(PsiFile file, Supplier<Integer> work) {
        FileValues.drop(file);
        final long start = System.nanoTime();
        final int found = work.get();
        return new int[]{found, (int) ((System.nanoTime() - start) / 1_000_000)};
    }

    private static int hints(PsiFile file) {
        final int[] count = new int[1];
        Profiles.withSelected(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK), () -> count[0] =
                EditorTestSupport.inBackground(() -> MetricHints.collect(file, DEFAULTS,
                        ProfileLimits.of(ProfileLimits.LAST_USED)).size()));
        return count[0];
    }

    // Every value of the file that the inspection can report, accepted
    private static Acceptances everyValueAccepted(PsiFile file) {
        final List<Acceptance> accepted = new ArrayList<>();
        for (final MetricLevel level : List.of(MetricLevel.METHOD, MetricLevel.CLASS)) {
            for (final String key : keys(file, level)) {
                for (final Metric metric : ProfileLimits.of(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK))
                        .enabledLocalMetricsWithLimits()) {
                    if (metric.getLevel() == level) {
                        accepted.add(new Acceptance(metric, key, 1_000_000, null));
                    }
                }
            }
        }
        return Acceptances.of(accepted);
    }

    private static List<String> keys(PsiFile file, MetricLevel level) {
        return EditorTestSupport.inBackground(() -> List.copyOf(FileRowKeys.of(file, level).values()));
    }

    private static int problems(PsiFile file) {
        return problems(file, EditorAcceptances.of(file, Acceptances.NONE));
    }

    private static int problems(PsiFile file, EditorAcceptances acceptances) {
        final ProfileLimits limits = ProfileLimits.of(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK));
        return EditorTestSupport.inBackground(() -> ThresholdInspection.problems(file,
                limits.enabledLocalMetricsWithLimits(), limits, false, acceptances, true)
                .values().stream().mapToInt(List::size).sum());
    }
}
