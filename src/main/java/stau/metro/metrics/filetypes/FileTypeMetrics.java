package stau.metro.metrics.filetypes;

import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;

import java.util.List;
import java.util.function.Function;

import static stau.metro.core.Aggregation.RATIO;
import static stau.metro.core.Aggregation.SUM;

/**
 * The file type metrics, in the order they are registered. One constant per metric.
 */
public final class FileTypeMetrics {

    public static final MetricDefinition COMMENT_LINES_OF_CODE =
            define("filetype.cloc", SUM, CommentLinesOfCodeFileTypeCalculator::new);

    public static final MetricDefinition COMMENT_RATIO =
            define("filetype.comment-ratio", RATIO, CommentRatioFileTypeCalculator::new);

    public static final MetricDefinition LINES_OF_CODE =
            define("filetype.loc", SUM, LinesOfCodeFileTypeCalculator::new);

    public static final MetricDefinition NON_COMMENT_LINES_OF_CODE =
            define("filetype.ncloc", SUM, NonCommentLinesOfCodeFileTypeCalculator::new);

    public static final MetricDefinition NUM_FILES =
            define("filetype.files", SUM, NumFilesFileTypeCalculator::new);

    public static final MetricDefinition TODO_COMMENT_COUNT =
            define("filetype.todo-comments", SUM, TodoCommentCountFileTypeCalculator::new);

    public static final List<MetricDefinition> ALL = List.of(
            COMMENT_LINES_OF_CODE, COMMENT_RATIO, LINES_OF_CODE, NON_COMMENT_LINES_OF_CODE, NUM_FILES,
            TODO_COMMENT_COUNT);

    private static MetricDefinition define(String id, Aggregation aggregation,
            Function<? super Metric, ? extends MetricComputation> factory) {
        return MetricDefinition.define(id, MetricLevel.FILE_TYPE, aggregation, factory);
    }

    private FileTypeMetrics() {
    }
}
