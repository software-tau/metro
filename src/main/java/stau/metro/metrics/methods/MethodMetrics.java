package stau.metro.metrics.methods;

import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.core.MetricComputation;
import stau.metro.core.MetricLevel;
import stau.metro.core.MetricDefinition;
import stau.metro.metrics.complexity.HalsteadVisitor;
import stau.metro.metrics.complexity.PathCount;
import stau.metro.metrics.psi.CodeSmells;

import java.util.List;
import java.util.function.Function;

import static stau.metro.core.Aggregation.NONE;
import static stau.metro.core.Aggregation.RATIO;
import static stau.metro.core.Aggregation.SUM;

/**
 * The method metrics, in the order they are registered. One constant per metric.
 */
public final class MethodMetrics {

    public static final MetricDefinition ACCESS_TO_FOREIGN_DATA =
            define("method.atfd", NONE, m -> new AccessToForeignDataMethodCalculator());

    public static final MetricDefinition COGNITIVE_COMPLEXITY =
            define("method.cognitive-complexity", SUM, m -> new CognitiveComplexityCalculator());

    public static final MetricDefinition COMMENT_LINES_OF_CODE =
            define("method.cloc", SUM, m -> new CommentLinesOfCodeMethodCalculator());

    public static final MetricDefinition COMMENT_RATIO =
            define("method.comment-ratio", RATIO, m -> new CommentRatioMethodCalculator());

    public static final MetricDefinition CONDITIONAL_NESTING_DEPTH =
            define("method.conditional-nesting-depth", NONE, m -> new ConditionalNestingDepthCalculator());

    public static final MetricDefinition CONTROL_DENSITY =
            define("method.control-density", RATIO, m -> new ControlDensityCalculator());

    public static final MetricDefinition COUPLING_DISPERSION =
            define("method.cdisp", RATIO, m -> new CouplingDispersionCalculator());

    public static final MetricDefinition COUPLING_INTENSITY =
            define("method.cint", NONE, m -> new CouplingIntensityCalculator());

    public static final MetricDefinition CYCLOMATIC_COMPLEXITY =
            define("method.cc", SUM, m -> new CyclomaticComplexityCalculator());

    public static final MetricDefinition DESIGN_COMPLEXITY =
            define("method.iv", SUM, m -> new DesignComplexityCalculator());

    public static final MetricDefinition EMPTY_CATCHES =
            define("method.empty-catches", SUM, m -> new CodeSmellMethodCalculator(CodeSmells::emptyCatches));

    public static final MetricDefinition ESSENTIAL_CYCLOMATIC_COMPLEXITY =
            define("method.ev", SUM, m -> new EssentialCyclomaticComplexityCalculator());

    public static final MetricDefinition FOREIGN_DATA_PROVIDERS =
            define("method.fdp", NONE, m -> new ForeignDataProvidersCalculator());

    public static final MetricDefinition HALSTEAD_BUGS =
            define("method.halstead-bugs", NONE, m -> new HalsteadMethodCalculator(HalsteadVisitor::getBugs));

    public static final MetricDefinition HALSTEAD_DIFFICULTY =
            define("method.halstead-difficulty", NONE,
                m -> new HalsteadMethodCalculator(HalsteadVisitor::getDifficulty));

    public static final MetricDefinition HALSTEAD_EFFORT =
            define("method.halstead-effort", NONE, m -> new HalsteadMethodCalculator(HalsteadVisitor::getEffort));

    public static final MetricDefinition HALSTEAD_LENGTH =
            define("method.halstead-length", NONE, m -> new HalsteadMethodCalculator(HalsteadVisitor::getLength));

    public static final MetricDefinition HALSTEAD_VOCABULARY =
            define("method.halstead-vocabulary", NONE,
                m -> new HalsteadMethodCalculator(HalsteadVisitor::getVocabulary));

    public static final MetricDefinition HALSTEAD_VOLUME =
            define("method.halstead-volume", NONE, m -> new HalsteadMethodCalculator(HalsteadVisitor::getVolume));

    public static final MetricDefinition JAVADOC_LINES_OF_CODE =
            define("method.jloc", SUM, m -> new JavadocLinesOfCodeMethodCalculator());

    public static final MetricDefinition LINES_OF_CODE =
            define("method.loc", SUM, m -> new LinesOfCodeMethodCalculator());

    public static final MetricDefinition LOCALITY_OF_ATTRIBUTE_ACCESSES =
            define("method.laa", RATIO, m -> new LocalityOfAttributeAccessesCalculator());

    public static final MetricDefinition LOG_ONLY_CATCHES =
            define("method.log-only-catches", SUM, m -> new CodeSmellMethodCalculator(CodeSmells::logOnlyCatches));

    public static final MetricDefinition LOOP_NESTING_DEPTH =
            define("method.loop-nesting-depth", NONE, m -> new LoopNestingDepthCalculator());

    public static final MetricDefinition MAINTAINABILITY_INDEX =
            define("method.mi", NONE, m -> new MaintainabilityIndexCalculator());

    public static final MetricDefinition NESTING_DEPTH =
            define("method.nbd", NONE, m -> new NestingDepthCalculator());

    public static final MetricDefinition NPATH_COMPLEXITY =
            define("method.npath", NONE, m -> new NPathComplexityCalculator()).saturatingAt(PathCount.CAP);

    public static final MetricDefinition NUM_ACCESSED_VARIABLES =
            define("method.noav", NONE, m -> new NumAccessedVariablesCalculator());

    public static final MetricDefinition NUM_ASSERTS =
            define("method.assert-statements", SUM, m -> new NumAssertsCalculator());

    public static final MetricDefinition NUM_BRANCH_STATEMENTS =
            define("method.branch-statements", SUM, m -> new NumBranchStatementsCalculator());

    public static final MetricDefinition NUM_CONTROL_STATEMENTS =
            define("method.control-statements", SUM, m -> new NumControlStatementsCalculator());

    public static final MetricDefinition NUM_EXCEPTIONS_CAUGHT =
            define("method.exceptions-caught", NONE, m -> new NumExceptionsCaughtCalculator());

    public static final MetricDefinition NUM_EXCEPTIONS_THROWN =
            define("method.exceptions-thrown", NONE, m -> new NumExceptionsThrownCalculator());

    public static final MetricDefinition NUM_EXECUTABLE_STATEMENTS =
            define("method.executable-statements", SUM, m -> new NumExecutableStatementsCalculator());

    public static final MetricDefinition NUM_EXPRESSIONS =
            define("method.expressions", SUM, m -> new NumExpressionsCalculator());

    public static final MetricDefinition NUM_IMPLEMENTATIONS =
            define("method.implementations", NONE, m -> new NumImplementationsMethodCalculator());

    public static final MetricDefinition NUM_LOOPS =
            define("method.loop-statements", SUM, m -> new NumLoopsCalculator());

    public static final MetricDefinition NUM_METHOD_CALLS =
            define("method.method-calls", SUM, m -> new NumMethodCallsCalculator());

    public static final MetricDefinition NUM_NULL_CHECKS =
            define("method.null-checks", SUM, m -> new NumNullChecksCalculator());

    public static final MetricDefinition NUM_OVERRIDES =
            define("method.overrides", NONE, m -> new NumOverridesMethodCalculator());

    public static final MetricDefinition NUM_PARAMETERS =
            define("method.parameters", NONE, m -> new NumParametersCalculator());

    public static final MetricDefinition NUM_RETURN_POINTS =
            define("method.return-points", NONE, m -> new NumReturnPointsCalculator());

    public static final MetricDefinition NUM_STATEMENTS =
            define("method.statements", SUM, m -> new NumStatementsCalculator());

    public static final MetricDefinition NUM_TIMES_CALLED =
            define("method.times-called", NONE, m -> new NumTimesCalledCalculator());

    public static final MetricDefinition NUM_TIMES_CALLED_PRODUCT =
            define("method.times-called-product", NONE, m -> new NumTimesCalledProductCalculator());

    public static final MetricDefinition NUM_TIMES_CALLED_TEST =
            define("method.times-called-test", NONE, m -> new NumTimesCalledTestCalculator());

    public static final MetricDefinition NUM_TYPE_CAST_EXPRESSIONS =
            define("method.type-casts", SUM, m -> new NumTypeCastExpressionsCalculator());

    public static final MetricDefinition NUM_TYPE_PARAMETERS =
            define("method.type-parameters", NONE, m -> new NumTypeParametersCalculator());

    public static final MetricDefinition QCP_CORRECTNESS =
            define("method.qcp-correctness", NONE, m -> new QCPCorrectnessCalculator());

    public static final MetricDefinition QCP_MAINTAINABILITY =
            define("method.qcp-maintainability", NONE, m -> new QCPMaintainabilityCalculator());

    public static final MetricDefinition QCP_RELIABILITY =
            define("method.qcp-reliability", NONE, m -> new QCPReliabilityCalculator());

    public static final MetricDefinition RELATIVE_LINES_OF_CODE =
            define("method.rloc", RATIO, m -> new RelativeLinesOfCodeCalculator());

    public static final MetricDefinition RETHROWS_WITHOUT_CAUSE =
            define("method.rethrows-without-cause", SUM,
                m -> new CodeSmellMethodCalculator(CodeSmells::rethrowsWithoutCause));

    public static final MetricDefinition SOURCE_LINES_OF_CODE =
            define("method.ncloc", SUM, m -> new SourceLinesOfCodeMethodCalculator());

    public static final MetricDefinition TODO_COMMENT_COUNT =
            define("method.todo-comments", SUM, m -> new TodoCommentCountMethodCalculator());

    public static final MetricDefinition TRUE_COMMENT_RATIO =
            define("method.true-comment-ratio", RATIO, m -> new TrueCommentRatioMethodCalculator());

    public static final MetricDefinition TYPE_DISPATCH =
            define("method.type-dispatch", SUM, m -> new CodeSmellMethodCalculator(CodeSmells::typeDispatch));

    public static final List<MetricDefinition> ALL = List.of(
            ACCESS_TO_FOREIGN_DATA, COGNITIVE_COMPLEXITY, COMMENT_LINES_OF_CODE, COMMENT_RATIO,
            CONDITIONAL_NESTING_DEPTH, CONTROL_DENSITY, COUPLING_DISPERSION, COUPLING_INTENSITY,
            CYCLOMATIC_COMPLEXITY, DESIGN_COMPLEXITY, EMPTY_CATCHES, ESSENTIAL_CYCLOMATIC_COMPLEXITY,
            FOREIGN_DATA_PROVIDERS, HALSTEAD_BUGS, HALSTEAD_DIFFICULTY, HALSTEAD_EFFORT, HALSTEAD_LENGTH,
            HALSTEAD_VOCABULARY, HALSTEAD_VOLUME, JAVADOC_LINES_OF_CODE, LINES_OF_CODE, LOCALITY_OF_ATTRIBUTE_ACCESSES,
            LOG_ONLY_CATCHES, LOOP_NESTING_DEPTH, MAINTAINABILITY_INDEX, NESTING_DEPTH, NPATH_COMPLEXITY,
            NUM_ACCESSED_VARIABLES, NUM_ASSERTS, NUM_BRANCH_STATEMENTS,
            NUM_CONTROL_STATEMENTS, NUM_EXCEPTIONS_CAUGHT, NUM_EXCEPTIONS_THROWN, NUM_EXECUTABLE_STATEMENTS,
            NUM_EXPRESSIONS, NUM_IMPLEMENTATIONS, NUM_LOOPS, NUM_METHOD_CALLS, NUM_NULL_CHECKS, NUM_OVERRIDES,
            NUM_PARAMETERS, NUM_RETURN_POINTS, NUM_STATEMENTS, NUM_TIMES_CALLED, NUM_TIMES_CALLED_PRODUCT,
            NUM_TIMES_CALLED_TEST, NUM_TYPE_CAST_EXPRESSIONS, NUM_TYPE_PARAMETERS, QCP_CORRECTNESS,
            QCP_MAINTAINABILITY, QCP_RELIABILITY, RELATIVE_LINES_OF_CODE, RETHROWS_WITHOUT_CAUSE, SOURCE_LINES_OF_CODE,
            TODO_COMMENT_COUNT, TRUE_COMMENT_RATIO, TYPE_DISPATCH);

    private static MetricDefinition define(String id, Aggregation aggregation,
            Function<? super Metric, ? extends MetricComputation> factory) {
        return MetricDefinition.define(id, MetricLevel.METHOD, aggregation, factory);
    }

    private MethodMetrics() {
    }
}
