package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.aggregate.FileMeasure;
import stau.metro.metrics.aggregate.FileMeasureCalculator;

import java.util.List;

import static stau.metro.core.Aggregation.SUM;
import static stau.metro.core.MetricDefinition.define;

/**
 * The Kotlin metrics (loaded only when the Kotlin plugin is present). One constant per metric.
 */
public final class KotlinMetrics {

    /** Scripts (.kts, such as build.gradle.kts) are not Kotlin sources. */
    private static boolean isKotlinSourceFile(PsiFile file) {
        return file instanceof KtFile ktFile && !ktFile.isScript();
    }

    public static final MetricDefinition NUM_KOTLIN_FILES_PROJECT =
            define("project.kotlin-files", MetricLevel.PROJECT, SUM,
                    m -> new FileMeasureCalculator(m, FileMeasure.FILES,
                            KotlinMetrics::isKotlinSourceFile));

    public static final MetricDefinition NUM_KOTLIN_FILES_MODULE =
            define("module.kotlin-files", MetricLevel.MODULE, SUM,
                    m -> new FileMeasureCalculator(m, FileMeasure.FILES,
                            KotlinMetrics::isKotlinSourceFile));

    public static final MetricDefinition LINES_OF_KOTLIN_PROJECT =
            define("project.kotlin-lines", MetricLevel.PROJECT, SUM,
                    m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            KotlinMetrics::isKotlinSourceFile));

    public static final MetricDefinition LINES_OF_KOTLIN_MODULE =
            define("module.kotlin-lines", MetricLevel.MODULE, SUM,
                    m -> new FileMeasureCalculator(m, FileMeasure.LINES,
                            KotlinMetrics::isKotlinSourceFile));

    public static final List<MetricDefinition> ALL = List.of(
            NUM_KOTLIN_FILES_PROJECT, NUM_KOTLIN_FILES_MODULE, LINES_OF_KOTLIN_PROJECT, LINES_OF_KOTLIN_MODULE);

    private KotlinMetrics() {
    }
}
