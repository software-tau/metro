package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtBreakExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression;
import org.jetbrains.kotlin.psi.KtCatchClause;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtContinueExpression;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtExpressionWithLabel;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtIfExpression;
import org.jetbrains.kotlin.psi.KtLambdaExpression;
import org.jetbrains.kotlin.psi.KtLoopExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtReturnExpression;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;
import org.jetbrains.kotlin.psi.KtThrowExpression;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import stau.metro.core.ClassMeasure;
import stau.metro.core.KeyedMeasurement;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.Metric;
import stau.metro.core.MethodMeasure;
import stau.metro.core.MetricLevel;
import stau.metro.core.PartCollector;
import stau.metro.core.PartKind;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.complexity.MaintainabilityIndex;
import stau.metro.metrics.dependency.DependencyMap;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.dependency.MethodCallMap;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.psi.CodeSmells;
import stau.metro.metrics.psi.CurrentFileCache;
import stau.metro.metrics.psi.FileInProgress;
import stau.metro.metrics.psi.LineCounts;
import stau.metro.metrics.psi.TestSources;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntBiFunction;
import java.util.function.ToIntFunction;

/// The Kotlin computation of each covered method, class or interface metric, by metric id. Each is the twin of the
/// Java computation of its metric and follows its definition, over the rows of [KotlinRows] with the keys of
/// [KotlinKeys].
final class KotlinComputations {

    private static final Map<String, Supplier<LanguageMeasure>> MEASURES = Map.ofEntries(
            Map.entry(MethodMetrics.LINES_OF_CODE.getId(),
                    () -> methodMeasure(method -> KotlinCode.of(method).lines())),
            Map.entry(ClassMetrics.LINES_OF_CODE.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass,
                            KotlinComputations::linesWithoutInnerClasses)),
            Map.entry(InterfaceMetrics.LINES_OF_CODE.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredInterface,
                            KotlinComputations::linesWithoutInnerClasses)),
            Map.entry(MethodMetrics.SOURCE_LINES_OF_CODE.getId(),
                    () -> methodMeasure(method -> {
                        final KotlinCode code = KotlinCode.of(method);
                        return code.lines() - code.commentOnlyLines();
                    })),
            Map.entry(ClassMetrics.SOURCE_LINES_OF_CODE.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass,
                            KotlinComputations::sourceLinesWithoutInnerClasses)),
            Map.entry(InterfaceMetrics.SOURCE_LINES_OF_CODE.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredInterface,
                            KotlinComputations::sourceLinesWithoutInnerClasses)),
            Map.entry(MethodMetrics.RELATIVE_LINES_OF_CODE.getId(),
                    KotlinComputations::relativeLinesMeasure),
            Map.entry(MethodMetrics.COMMENT_LINES_OF_CODE.getId(),
                    () -> methodMeasure(method -> KotlinCode.of(method).commentLines())),
            Map.entry(MethodMetrics.COMMENT_RATIO.getId(),
                    KotlinComputations::methodCommentRatioMeasure),
            Map.entry(MethodMetrics.TRUE_COMMENT_RATIO.getId(),
                    KotlinComputations::methodTrueCommentRatioMeasure),
            Map.entry(MethodMetrics.TODO_COMMENT_COUNT.getId(),
                    () -> (file, context, out) -> {
                        final CurrentFileCache cache = context.get(CurrentFileCache.INPUT);
                        for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods()
                                .entrySet()) {
                            out.value(row.getValue(), row.getKey(), KotlinCode.of(row.getKey()).todoItems(cache));
                        }
                    }),
            Map.entry(ClassMetrics.COMMENT_LINES_OF_CODE.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinComments::ownCommentLines)),
            Map.entry(InterfaceMetrics.COMMENT_LINES_OF_CODE.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredInterface, KotlinComments::ownCommentLines)),
            Map.entry(ClassMetrics.COMMENT_RATIO.getId(),
                    () -> classCommentRatioMeasure(KotlinComputations::isMeasuredClass, false)),
            Map.entry(InterfaceMetrics.COMMENT_RATIO.getId(),
                    () -> classCommentRatioMeasure(KotlinComputations::isMeasuredInterface, false)),
            Map.entry(ClassMetrics.TRUE_COMMENT_RATIO.getId(),
                    () -> classCommentRatioMeasure(KotlinComputations::isMeasuredClass, true)),
            Map.entry(InterfaceMetrics.TRUE_COMMENT_RATIO.getId(),
                    () -> classCommentRatioMeasure(KotlinComputations::isMeasuredInterface, true)),
            Map.entry(ClassMetrics.TODO_COMMENT_COUNT.getId(),
                    () -> classTodoMeasure(KotlinComputations::isMeasuredClass)),
            Map.entry(InterfaceMetrics.TODO_COMMENT_COUNT.getId(),
                    () -> classTodoMeasure(KotlinComputations::isMeasuredInterface)),
            Map.entry(MethodMetrics.JAVADOC_LINES_OF_CODE.getId(),
                    () -> methodMeasure(method -> KotlinCode.of(method).docLines())),
            Map.entry(ClassMetrics.JAVADOC_LINES_OF_CODE.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinComments::ownDocLines)),
            Map.entry(InterfaceMetrics.JAVADOC_LINES_OF_CODE.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredInterface, KotlinComments::ownDocLines)),
            Map.entry(ClassMetrics.PERCENT_METHODS_JAVADOCED.getId(),
                    () -> docCoverageMeasure(KotlinComputations::isMeasuredClass, KotlinComments::documentableMethods)),
            Map.entry(InterfaceMetrics.PERCENT_METHODS_JAVADOCED.getId(),
                    () -> docCoverageMeasure(KotlinComputations::isMeasuredInterface,
                            KotlinComments::documentableMethods)),
            Map.entry(ClassMetrics.NUM_TEST_METHODS.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinComputations::testMethods)),
            Map.entry(ClassMetrics.NUM_TEST_ASSERTS.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinComputations::testAssertions)),
            Map.entry(ClassMetrics.PERCENT_FIELDS_JAVADOCED.getId(),
                    () -> docCoverageMeasure(KotlinComputations::isMeasuredClass, KotlinComments::documentableFields)),
            Map.entry(InterfaceMetrics.PERCENT_FIELDS_JAVADOCED.getId(),
                    () -> docCoverageMeasure(KotlinComputations::isMeasuredInterface,
                            KotlinComments::documentableFields)),
            Map.entry(MethodMetrics.CYCLOMATIC_COMPLEXITY.getId(),
                    () -> codeMeasure(KotlinCyclomaticComplexity::calculate)),
            Map.entry(MethodMetrics.ESSENTIAL_CYCLOMATIC_COMPLEXITY.getId(),
                    () -> codeMeasure(method -> KotlinCyclomaticComplexity.calculate(method,
                            decision -> !Reductions.isEssentialReducible(decision)))),
            Map.entry(MethodMetrics.DESIGN_COMPLEXITY.getId(),
                    () -> codeMeasure(method -> KotlinCyclomaticComplexity.calculate(method,
                            decision -> !Reductions.isDesignReducible(decision)))),
            Map.entry(MethodMetrics.COGNITIVE_COMPLEXITY.getId(),
                    () -> codeMeasure(KotlinCognitiveComplexity::calculate)),
            Map.entry(MethodMetrics.NESTING_DEPTH.getId(),
                    () -> codeMeasure(KotlinControlFlow::nestingDepth)),
            Map.entry(MethodMetrics.CONDITIONAL_NESTING_DEPTH.getId(),
                    () -> codeMeasure(KotlinControlFlow::conditionalNestingDepth)),
            Map.entry(MethodMetrics.LOOP_NESTING_DEPTH.getId(),
                    () -> codeMeasure(KotlinControlFlow::loopNestingDepth)),
            Map.entry(MethodMetrics.CONTROL_DENSITY.getId(),
                    KotlinComputations::controlDensityMeasure),
            Map.entry(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass,
                            aClass -> totalComplexity(aClass, KotlinCyclomaticComplexity::calculateBranches, null))),
            Map.entry(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY.getId(),
                    () -> operationComplexityMeasure(true, KotlinCyclomaticComplexity::calculateBranches)),
            Map.entry(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY.getId(),
                    () -> operationComplexityMeasure(false, KotlinCyclomaticComplexity::calculateBranches)),
            Map.entry(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass,
                            aClass -> totalComplexity(aClass, KotlinCognitiveComplexity::calculate, null))),
            Map.entry(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY.getId(),
                    () -> operationComplexityMeasure(true, KotlinCognitiveComplexity::calculate)),
            Map.entry(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY.getId(),
                    () -> operationComplexityMeasure(false, KotlinCognitiveComplexity::calculate)),
            Map.entry(MethodMetrics.NUM_STATEMENTS.getId(),
                    () -> codeMeasure(KotlinCounts::statements)),
            Map.entry(MethodMetrics.NUM_EXECUTABLE_STATEMENTS.getId(),
                    () -> codeMeasure(KotlinCounts::executableStatements)),
            Map.entry(MethodMetrics.NUM_BRANCH_STATEMENTS.getId(),
                    () -> codeMeasure(KotlinCounts::branchStatements)),
            Map.entry(MethodMetrics.NUM_CONTROL_STATEMENTS.getId(),
                    () -> codeMeasure(KotlinCounts::controlStatements)),
            Map.entry(MethodMetrics.NUM_LOOPS.getId(),
                    () -> codeMeasure(KotlinCounts::loops)),
            Map.entry(MethodMetrics.NUM_EXCEPTIONS_CAUGHT.getId(),
                    () -> codeMeasure(KotlinCounts::exceptionsCaught)),
            Map.entry(MethodMetrics.NUM_NULL_CHECKS.getId(),
                    () -> codeMeasure(KotlinCounts::nullChecks)),
            Map.entry(MethodMetrics.NUM_RETURN_POINTS.getId(),
                    () -> codeMeasure(KotlinCounts::returnPoints)),
            Map.entry(MethodMetrics.NUM_TYPE_CAST_EXPRESSIONS.getId(),
                    () -> codeMeasure(KotlinCounts::typeCasts)),
            Map.entry(MethodMetrics.NUM_ASSERTS.getId(),
                    () -> codeMeasure(KotlinCounts::asserts)),
            Map.entry(MethodMetrics.NUM_EXCEPTIONS_THROWN.getId(),
                    () -> methodMeasure(KotlinCounts::exceptionsThrown)),
            Map.entry(MethodMetrics.NUM_METHOD_CALLS.getId(),
                    () -> codeMeasure(KotlinCalls::inMethod)),
            Map.entry(MethodMetrics.NUM_EXPRESSIONS.getId(),
                    () -> codeMeasure(KotlinExpressions::count)),
            // as for Java, an abstract function has these two
            Map.entry(MethodMetrics.NUM_PARAMETERS.getId(),
                    () -> methodMeasure(KotlinCounts::parameters)),
            Map.entry(MethodMetrics.NUM_TYPE_PARAMETERS.getId(),
                    () -> methodMeasure(KotlinCounts::typeParameters)),
            Map.entry(MethodMetrics.NUM_TIMES_CALLED.getId(),
                    () -> timesCalledMeasure(MethodCallMap::countCalls, MethodCallMap::countCalls,
                            file -> true)),
            Map.entry(MethodMetrics.NUM_TIMES_CALLED_PRODUCT.getId(),
                    () -> timesCalledMeasure(MethodCallMap::countProductCalls,
                            MethodCallMap::countProductCalls, TestSources::isProduction)),
            Map.entry(MethodMetrics.NUM_TIMES_CALLED_TEST.getId(),
                    () -> timesCalledMeasure(MethodCallMap::countTestCalls,
                            MethodCallMap::countTestCalls, TestSources::isTest)),
            Map.entry(ClassMetrics.MESSAGE_PASSING_COUPLING.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinCalls::messagesOf)),
            Map.entry(ClassMetrics.RESPONSE_FOR_CLASS.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinCalls::responseOf)),
            Map.entry(ClassMetrics.NUM_STATEMENTS.getId(),
                    KotlinComputations::classStatementsMeasure),
            Map.entry(ClassMetrics.AVERAGE_OPERATION_SIZE.getId(),
                    () -> operationSizeMeasure(true)),
            Map.entry(ClassMetrics.MAXIMUM_OPERATION_SIZE.getId(),
                    () -> operationSizeMeasure(false)),
            Map.entry(ClassMetrics.AVERAGE_OPERATION_PARAMETERS.getId(),
                    KotlinComputations::operationParametersMeasure),
            Map.entry(ClassMetrics.NUM_CONSTRUCTORS.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinComputations::constructors)),
            Map.entry(ClassMetrics.NUM_INNER_CLASSES.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass,
                            aClass -> KotlinRows.innerClasses(aClass).size())),
            Map.entry(ClassMetrics.NUM_COMMANDS.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinCounts::commands)),
            Map.entry(ClassMetrics.NUM_QUERIES.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinCounts::queries)),
            Map.entry(InterfaceMetrics.NUM_COMMANDS.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredInterface, KotlinCounts::commands)),
            Map.entry(InterfaceMetrics.NUM_QUERIES.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredInterface, KotlinCounts::queries)),
            Map.entry(ClassMetrics.NUM_TYPE_PARAMETERS.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinCounts::classTypeParameters)),
            Map.entry(InterfaceMetrics.NUM_TYPE_PARAMETERS.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredInterface, KotlinCounts::classTypeParameters)),
            Map.entry(MethodMetrics.HALSTEAD_LENGTH.getId(),
                    () -> methodHalsteadMeasure(KotlinHalstead.Counts::length)),
            Map.entry(MethodMetrics.HALSTEAD_VOCABULARY.getId(),
                    () -> methodHalsteadMeasure(KotlinHalstead.Counts::vocabulary)),
            Map.entry(MethodMetrics.HALSTEAD_DIFFICULTY.getId(),
                    () -> methodHalsteadMeasure(KotlinHalstead.Counts::difficulty)),
            Map.entry(MethodMetrics.HALSTEAD_VOLUME.getId(),
                    () -> methodHalsteadMeasure(KotlinHalstead.Counts::volume)),
            Map.entry(MethodMetrics.HALSTEAD_EFFORT.getId(),
                    () -> methodHalsteadMeasure(KotlinHalstead.Counts::effort)),
            Map.entry(MethodMetrics.HALSTEAD_BUGS.getId(),
                    () -> methodHalsteadMeasure(KotlinHalstead.Counts::bugs)),
            Map.entry(MethodMetrics.QCP_CORRECTNESS.getId(),
                    () -> qcpMeasure(counts -> counts.halstead().difficulty() + counts.controls()
                            + counts.executable() + 2 * counts.branches())),
            Map.entry(MethodMetrics.QCP_MAINTAINABILITY.getId(),
                    () -> qcpMeasure(counts -> 3 * counts.halstead().length() + counts.executable() + counts.controls()
                            + counts.depth() + 2 * counts.branches() + counts.jumps())),
            Map.entry(MethodMetrics.QCP_RELIABILITY.getId(),
                    () -> qcpMeasure(counts -> counts.halstead().length() + 2 * counts.depth()
                            + 3 * counts.branches() + counts.jumps() + counts.controls() + counts.executable())),
            Map.entry(ClassMetrics.HALSTEAD_LENGTH.getId(),
                    () -> classHalsteadMeasure(KotlinHalstead.Counts::length)),
            Map.entry(ClassMetrics.HALSTEAD_VOCABULARY.getId(),
                    () -> classHalsteadMeasure(KotlinHalstead.Counts::vocabulary)),
            Map.entry(ClassMetrics.HALSTEAD_DIFFICULTY.getId(),
                    () -> classHalsteadMeasure(KotlinHalstead.Counts::difficulty)),
            Map.entry(ClassMetrics.HALSTEAD_VOLUME.getId(),
                    () -> classHalsteadMeasure(KotlinHalstead.Counts::volume)),
            Map.entry(ClassMetrics.HALSTEAD_EFFORT.getId(),
                    () -> classHalsteadMeasure(KotlinHalstead.Counts::effort)),
            Map.entry(ClassMetrics.HALSTEAD_BUGS.getId(),
                    () -> classHalsteadMeasure(KotlinHalstead.Counts::bugs)),
            Map.entry(ClassMetrics.NUM_ATTRIBUTES_ADDED.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass,
                            aClass -> KotlinMembers.attributes(aClass).size())),
            Map.entry(InterfaceMetrics.INTERFACE_SIZE_ATTRIBUTES.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredInterface,
                            aClass -> KotlinMembers.attributes(aClass).size())),
            Map.entry(ClassMetrics.CLASS_SIZE_ATTRIBUTES.getId(),
                    () -> attributeSumMeasure(KotlinComputations::isMeasuredClass,
                            ClassMetrics.NUM_ATTRIBUTES_INHERITED)),
            Map.entry(ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES.getId(),
                    () -> attributeSumMeasure(KotlinComputations::isMeasuredClass,
                            ClassMetrics.NUM_ATTRIBUTES_INHERITED, ClassMetrics.CLASS_SIZE_OPERATIONS)),
            Map.entry(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS_ATTRIBUTES.getId(),
                    () -> attributeSumMeasure(KotlinComputations::isMeasuredInterface,
                            InterfaceMetrics.INTERFACE_SIZE_OPERATIONS)),
            // a companion object is part of its class: its row takes the value of the class
            Map.entry(ClassMetrics.LACK_OF_COHESION_OF_METHODS.getId(),
                    () -> cohesionMeasure((cohesion, out) -> out.value(cohesion.lcom()))),
            Map.entry(MethodMetrics.ACCESS_TO_FOREIGN_DATA.getId(),
                    () -> usesMeasure((uses, out) -> out.value(uses.accesses().foreign().size()))),
            Map.entry(ClassMetrics.ACCESS_TO_FOREIGN_DATA.getId(),
                    () -> classMeasure(KotlinComputations::isMeasuredClass, KotlinForeignData::ofClass)),
            Map.entry(MethodMetrics.FOREIGN_DATA_PROVIDERS.getId(),
                    () -> usesMeasure((uses, out) -> out.value(uses.accesses().providers()))),
            Map.entry(MethodMetrics.LOCALITY_OF_ATTRIBUTE_ACCESSES.getId(),
                    () -> usesMeasure((uses, out) -> uses.accesses().locality(out))),
            Map.entry(MethodMetrics.COUPLING_INTENSITY.getId(),
                    () -> usesMeasure((uses, out) -> out.value(uses.intensity()))),
            Map.entry(MethodMetrics.COUPLING_DISPERSION.getId(),
                    () -> usesMeasure(KotlinMethodUses::dispersion)),
            Map.entry(MethodMetrics.NUM_ACCESSED_VARIABLES.getId(),
                    () -> usesMeasure((uses, out) -> out.value(uses.accesses().variables()))),
            Map.entry(ClassMetrics.WEIGHT_OF_CLASS.getId(),
                    KotlinComputations::weightOfClassMeasure),
            Map.entry(ClassMetrics.TIGHT_CLASS_COHESION.getId(),
                    () -> cohesionMeasure((cohesion, out) -> cohesion.uses().tightClassCohesion(out))),
            Map.entry(ClassMetrics.LOOSE_CLASS_COHESION.getId(),
                    () -> cohesionMeasure((cohesion, out) -> cohesion.uses().looseClassCohesion(out))),
            Map.entry(ClassMetrics.LACK_OF_COHESION_HENDERSON_SELLERS.getId(),
                    () -> cohesionMeasure((cohesion, out) -> cohesion.uses().lackOfCohesionHendersonSellers(out))),
            Map.entry(MethodMetrics.MAINTAINABILITY_INDEX.getId(),
                    () -> methodComplexityMeasure(FileComplexity::maintainability)),
            Map.entry(MethodMetrics.NPATH_COMPLEXITY.getId(),
                    () -> methodComplexityMeasure(FileComplexity::paths)),
            Map.entry(ClassMetrics.AVERAGE_MAINTAINABILITY_INDEX.getId(),
                    () -> classComplexityMeasure(FileComplexity::maintainability, Aggregate.AVERAGE)),
            Map.entry(ClassMetrics.MINIMUM_MAINTAINABILITY_INDEX.getId(),
                    () -> classComplexityMeasure(FileComplexity::maintainability, Aggregate.MINIMUM)),
            Map.entry(ClassMetrics.MAXIMUM_NPATH_COMPLEXITY.getId(),
                    () -> classComplexityMeasure(FileComplexity::paths, Aggregate.MAXIMUM)),
            // type dispatch, catch blocks and mutable fields (KotlinCodeSmells)
            Map.entry(MethodMetrics.TYPE_DISPATCH.getId(),
                    () -> KotlinCodeSmells.methodMeasure(CodeSmells::typeDispatch)),
            Map.entry(ClassMetrics.TYPE_DISPATCH.getId(),
                    () -> KotlinCodeSmells.classMeasure(CodeSmells::typeDispatch)),
            Map.entry(MethodMetrics.EMPTY_CATCHES.getId(),
                    () -> KotlinCodeSmells.methodMeasure(CodeSmells::emptyCatches)),
            Map.entry(ClassMetrics.EMPTY_CATCHES.getId(),
                    () -> KotlinCodeSmells.classMeasure(CodeSmells::emptyCatches)),
            Map.entry(MethodMetrics.LOG_ONLY_CATCHES.getId(),
                    () -> KotlinCodeSmells.methodMeasure(CodeSmells::logOnlyCatches)),
            Map.entry(ClassMetrics.LOG_ONLY_CATCHES.getId(),
                    () -> KotlinCodeSmells.classMeasure(CodeSmells::logOnlyCatches)),
            Map.entry(MethodMetrics.RETHROWS_WITHOUT_CAUSE.getId(),
                    () -> KotlinCodeSmells.methodMeasure(CodeSmells::rethrowsWithoutCause)),
            Map.entry(ClassMetrics.RETHROWS_WITHOUT_CAUSE.getId(),
                    () -> KotlinCodeSmells.classMeasure(CodeSmells::rethrowsWithoutCause)),
            Map.entry(ClassMetrics.MUTABLE_FIELD_RATIO.getId(), KotlinCodeSmells::mutableFieldRatioMeasure),
            Map.entry(ClassMetrics.MUTABLE_STATIC_FIELDS.getId(), KotlinCodeSmells::mutableStaticFieldsMeasure));

    /// The metrics of the hierarchy, which have no input of the dependency map but ask `InheritorMap`: the Java
    /// computation applied to the node of each row ([#graphMeasure]).
    private static final Set<String> HIERARCHY_METRICS = Set.of(ClassMetrics.DEPTH_OF_INHERITANCE.getId(),
            ClassMetrics.NUM_CHILDREN.getId(), ClassMetrics.NUM_SUBCLASSES.getId(),
            ClassMetrics.NUM_INTERFACES_IMPLEMENTED.getId(), InterfaceMetrics.NUM_IMPLEMENTATIONS.getId(),
            InterfaceMetrics.NUM_SUBINTERFACES.getId());

    /// The metrics of the operations of a class or an interface, which count the methods that Java sees and somebody
    /// wrote (`ClassMembers`): the Java computation applied to the node of each row, plus those that Java does not see
    /// ([#operationMeasure]).
    private static final Set<String> OPERATION_METRICS = Set.of(ClassMetrics.CLASS_SIZE_OPERATIONS.getId(),
            ClassMetrics.NUM_OPERATIONS_ADDED.getId(), ClassMetrics.NUM_OPERATIONS_INHERITED.getId(),
            ClassMetrics.NUM_OPERATIONS_OVERRIDDEN.getId(), InterfaceMetrics.INTERFACE_SIZE_OPERATIONS.getId());

    /// The attributes that a class inherits: the Java computation applied to the node of each row ([#graphMeasure]),
    /// which counts the fields of the superclasses that Java sees.
    private static final Set<String> ATTRIBUTE_METRICS = Set.of(ClassMetrics.NUM_ATTRIBUTES_INHERITED.getId());

    /// The metrics of the overriding of methods, which ask `InheritorMap`: the Java computation applied to the
    /// method that Java sees for each method row, and the same rules applied to a function or an accessor that Java
    /// does not see ([#rowMethodMeasure]).
    private static final Set<String> OVERRIDING_METRICS = Set.of(MethodMetrics.NUM_OVERRIDES.getId(),
            MethodMetrics.NUM_IMPLEMENTATIONS.getId());

    /// The class metrics that the file class row has a value of ([KotlinRows#hasFileClassRow]), apart from those of
    /// the dependency map, by metric id: the complexity (cyclomatic, cognitive and NPath) and the maintainability of
    /// its methods, its calls and its response, its operations and its lines.
    /// The other class metrics (the hierarchy, the attributes, the cohesion, the comments, Halstead...) leave it
    /// empty: it has no supertypes, no instances and no declaration of its own.
    private static final Map<String, FileClassValue> FILE_CLASS_MEASURES = Map.ofEntries(
            Map.entry(ClassMetrics.WEIGHTED_METHOD_COMPLEXITY.getId(), (file, context, key, out) ->
                    out.value(key, file, totalComplexity(file, KotlinCyclomaticComplexity::calculateBranches, null))),
            Map.entry(ClassMetrics.AVERAGE_OPERATION_COMPLEXITY.getId(), (file, context, key, out) ->
                    operationComplexity(KotlinRows.fileClassMethodsOf(file), key, file, true,
                            KotlinCyclomaticComplexity::calculateBranches, out)),
            Map.entry(ClassMetrics.MAXIMUM_OPERATION_COMPLEXITY.getId(), (file, context, key, out) ->
                    operationComplexity(KotlinRows.fileClassMethodsOf(file), key, file, false,
                            KotlinCyclomaticComplexity::calculateBranches, out)),
            Map.entry(ClassMetrics.TOTAL_COGNITIVE_COMPLEXITY.getId(), (file, context, key, out) ->
                    out.value(key, file, totalComplexity(file, KotlinCognitiveComplexity::calculate, null))),
            Map.entry(ClassMetrics.AVERAGE_COGNITIVE_COMPLEXITY.getId(), (file, context, key, out) ->
                    operationComplexity(KotlinRows.fileClassMethodsOf(file), key, file, true,
                            KotlinCognitiveComplexity::calculate, out)),
            Map.entry(ClassMetrics.MAXIMUM_COGNITIVE_COMPLEXITY.getId(), (file, context, key, out) ->
                    operationComplexity(KotlinRows.fileClassMethodsOf(file), key, file, false,
                            KotlinCognitiveComplexity::calculate, out)),
            Map.entry(ClassMetrics.AVERAGE_MAINTAINABILITY_INDEX.getId(), (file, context, key, out) ->
                    aggregateComplexity(KotlinRows.fileClassMethodsOf(file), key, file,
                            FileComplexity.of(file, context), FileComplexity::maintainability, Aggregate.AVERAGE, out)),
            Map.entry(ClassMetrics.MINIMUM_MAINTAINABILITY_INDEX.getId(), (file, context, key, out) ->
                    aggregateComplexity(KotlinRows.fileClassMethodsOf(file), key, file,
                            FileComplexity.of(file, context), FileComplexity::maintainability, Aggregate.MINIMUM, out)),
            Map.entry(ClassMetrics.MAXIMUM_NPATH_COMPLEXITY.getId(), (file, context, key, out) ->
                    aggregateComplexity(KotlinRows.fileClassMethodsOf(file), key, file,
                            FileComplexity.of(file, context), FileComplexity::paths, Aggregate.MAXIMUM, out)),
            Map.entry(ClassMetrics.MESSAGE_PASSING_COUPLING.getId(), (file, context, key, out) ->
                    out.value(key, file, KotlinCalls.messagesOf(file))),
            Map.entry(ClassMetrics.RESPONSE_FOR_CLASS.getId(), (file, context, key, out) ->
                    out.value(key, file, KotlinCalls.responseOf(file))),
            // every function and accessor of the file class is static and none is a constructor: the operations it
            // declares are all it has, and those that are not abstract are all added
            Map.entry(ClassMetrics.CLASS_SIZE_OPERATIONS.getId(), (file, context, key, out) ->
                    out.value(key, file, KotlinRows.declaredFileClassMethodsOf(file).size())),
            Map.entry(ClassMetrics.NUM_OPERATIONS_ADDED.getId(), (file, context, key, out) ->
                    out.value(key, file, KotlinRows.declaredFileClassMethodsOf(file).stream()
                            .filter(method -> !isAbstract(method)).count())),
            Map.entry(ClassMetrics.LINES_OF_CODE.getId(), (file, context, key, out) ->
                    out.value(key, file, KotlinCode.ofFileClass(file).lines())),
            Map.entry(ClassMetrics.SOURCE_LINES_OF_CODE.getId(), (file, context, key, out) -> {
                final KotlinCode code = KotlinCode.ofFileClass(file);
                out.value(key, file, code.lines() - code.commentOnlyLines());
            }));

    /// What a class metric gives the file class row of a file, reported with its key and the file.
    @FunctionalInterface
    private interface FileClassValue {
        void measure(@NotNull KtFile file, @NotNull RunContext context, @NotNull String key,
                     @NotNull KeyedMeasurement out);
    }

    private KotlinComputations() {
    }

    /// A new computation of the metric for one run, or `null` if the metric has no Kotlin computation: a twin of a
    /// Java computation, or one of the Kotlin idioms ([KotlinIdioms]), coroutine risks ([KotlinCoroutines]) or design
    /// idioms ([KotlinDesignIdioms]).
    static @Nullable LanguageMeasure measure(@NotNull String metricId) {
        final Supplier<LanguageMeasure> measure = MEASURES.get(metricId);
        if (measure != null) {
            return measure.get();
        }
        LanguageMeasure idiom = KotlinIdioms.measure(metricId);
        if (idiom == null) {
            idiom = KotlinCoroutines.measure(metricId);
        }
        return idiom == null ? KotlinDesignIdioms.measure(metricId) : idiom;
    }

    /// A new computation of the metric for one run: that of its id ([#measure(String)]), or, for a class or interface
    /// metric of the dependency map (it declares `DependencyMap.INPUT` and its computation is a `ClassMeasure`) or of
    /// the hierarchy ([#HIERARCHY_METRICS]) or of the operations ([#OPERATION_METRICS]), the Java computation applied
    /// to the nodes of the class rows ([#graphMeasure]); for one of the operations, that computation plus those
    /// that Java does not see ([#operationMeasure]); `null` if there is none. A companion object is part of its
    /// class in the dependency map, so its row takes the values of the map of its class. For a class metric that the
    /// file class row has ([#fileClassMeasure]), the measure gives that row its value too, after the class rows.
    static @Nullable LanguageMeasure measure(@NotNull Metric metric) {
        final LanguageMeasure rows = rowMeasure(metric);
        final LanguageMeasure fileClass = fileClassMeasure(metric);
        if (fileClass == null || rows == null) {
            return fileClass == null ? rows : fileClass;
        }
        return (file, context, out) -> {
            rows.measure(file, context, out);
            fileClass.measure(file, context, out);
        };
    }

    /// The measure of the metric for the rows of the classes and methods of the file, without the file class row.
    private static @Nullable LanguageMeasure rowMeasure(@NotNull Metric metric) {
        final LanguageMeasure own = measure(metric.getId());
        if (own != null) {
            return own;
        }
        if ((metric.getLevel() == MetricLevel.CLASS || metric.getLevel() == MetricLevel.INTERFACE)
                && OPERATION_METRICS.contains(metric.getId())
                && metric.createComputation() instanceof ClassMeasure java) {
            return operationMeasure(metric.getId(), java);
        }
        if ((metric.getLevel() == MetricLevel.CLASS || metric.getLevel() == MetricLevel.INTERFACE)
                && metric.createComputation() instanceof ClassMeasure java) {
            if (metric.getInputs().contains(DependencyMap.INPUT)) {
                // the row must be of the level, since the class of a companion object may be an interface
                final Predicate<KtClassOrObject> ofTheLevel = metric.getLevel() == MetricLevel.CLASS
                        ? KotlinComputations::isMeasuredClass : KotlinComputations::isMeasuredInterface;
                return graphMeasure(java, row -> ofTheLevel.test(row) ? KotlinGraph.ownerOf(row) : null);
            }
            if (HIERARCHY_METRICS.contains(metric.getId()) || ATTRIBUTE_METRICS.contains(metric.getId())) {
                return graphMeasure(java, Function.identity());
            }
        }
        if (metric.getLevel() == MetricLevel.METHOD && OVERRIDING_METRICS.contains(metric.getId())
                && metric.createComputation() instanceof MethodMeasure java) {
            return rowMethodMeasure(metric.getId(), java);
        }
        return null;
    }

    /// The measure of the file class row of each file that has one, for a class metric: that of
    /// [#FILE_CLASS_MEASURES], or, for a metric of the dependency map, the Java computation applied to the node of the
    /// file class ([KotlinGraph#nodes]), as for a class row; `null` for any other metric. The files of a
    /// `@file:JvmMultifileClass` share that node, so each of their rows has the dependencies of the whole class.
    private static @Nullable LanguageMeasure fileClassMeasure(@NotNull Metric metric) {
        if (metric.getLevel() != MetricLevel.CLASS) {
            return null;
        }
        final FileClassValue own = FILE_CLASS_MEASURES.get(metric.getId());
        if (own != null) {
            return (file, context, out) -> {
                final String key = FileRows.of(file, context).fileClass();
                if (key != null) {
                    own.measure((KtFile) file, context, key, out);
                }
            };
        }
        if (!metric.getInputs().contains(DependencyMap.INPUT)
                || !(metric.createComputation() instanceof ClassMeasure java)) {
            return null;
        }
        return (file, context, out) -> {
            final String key = FileRows.of(file, context).fileClass();
            final PsiClass node = key == null ? null : KotlinGraph.nodes((KtFile) file).get(file);
            if (node == null) {
                return;
            }
            java.measure(node, context, new Measurement() {
                @Override
                public void value(double value) {
                    out.value(key, file, value);
                }

                @Override
                public void ratio(double numerator, double denominator) {
                    out.ratio(key, file, numerator, denominator);
                }
            });
        };
    }

    /// A measure that applies the Java computation of a metric to the node of the class that `measured` gives for
    /// each class row ([KotlinGraph#nodes]), which Java sees as the class, and reports what it gives with the key and
    /// the declaration of the row; a row for which `measured` gives `null` has no value. The queries are those of
    /// Java, and so is the filter of classes or interfaces.
    private static @NotNull LanguageMeasure graphMeasure(@NotNull ClassMeasure java,
                                                         @NotNull Function<KtClassOrObject, KtClassOrObject> measured) {
        return (file, context, out) -> {
            final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes((KtFile) file);
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                final KtClassOrObject aClass = measured.apply(row.getKey());
                final PsiClass node = (aClass == null) ? null : nodes.get(aClass);
                if (node == null) {
                    continue;
                }
                java.measure(node, context, new Measurement() {
                    @Override
                    public void value(double value) {
                        out.value(row.getValue(), row.getKey(), value);
                    }

                    @Override
                    public void ratio(double numerator, double denominator) {
                        out.ratio(row.getValue(), row.getKey(), numerator, denominator);
                    }
                });
            }
        };
    }

    /// A measure that adds to the attributes of the tree of each class row the value that the Java computation of
    /// each of the `parts` gives for the node of the row ([KotlinGraph#nodes]), as the Java metric adds up its own
    /// pieces, with those that Java does not see for a part of the operations ([#operations]); a row for which a part
    /// has no value has none.
    private static @NotNull LanguageMeasure attributeSumMeasure(@NotNull Predicate<KtClassOrObject> measured,
                                                                @NotNull Metric... parts) {
        return (file, context, out) -> {
            final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes((KtFile) file);
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                final PsiClass node = nodes.get(row.getKey());
                if (node == null || !measured.test(row.getKey())) {
                    continue;
                }
                double sum = KotlinMembers.attributes(row.getKey()).size();
                boolean reported = true;
                for (final Metric part : parts) {
                    final ClassMeasure java = (ClassMeasure) part.createComputation();
                    final Double value = OPERATION_METRICS.contains(part.getId())
                            ? operations(part.getId(), java, row.getKey(), node, context)
                            : javaValue(java, node, context);
                    if (value == null) {
                        reported = false;
                        break;
                    }
                    sum += value;
                }
                if (reported) {
                    out.value(row.getValue(), row.getKey(), sum);
                }
            }
        };
    }

    /// A measure that applies the Java computation of a method metric of the overriding to the method that Java sees
    /// for each method row ([KotlinGraph#rowMethodOf]) and reports what it gives with the key and the declaration of
    /// the row, as [#timesCalledMeasure]; a function or an accessor that Java does not see gets the value of the same
    /// rules from the Kotlin PSI ([#hiddenOverriding]); any other row without a method has no value.
    private static @NotNull LanguageMeasure rowMethodMeasure(@NotNull String metricId, @NotNull MethodMeasure java) {
        return (file, context, out) -> {
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                final PsiMethod method = KotlinGraph.rowMethodOf(row.getKey());
                if (method == null) {
                    final Integer value = hiddenOverriding(metricId, row.getKey(), context.get(InheritorMap.INPUT));
                    if (value != null) {
                        out.value(row.getValue(), row.getKey(), value);
                    }
                } else {
                    java.measure(method, context, new Measurement() {
                        @Override
                        public void value(double value) {
                            out.value(row.getValue(), row.getKey(), value);
                        }

                        @Override
                        public void ratio(double numerator, double denominator) {
                            out.ratio(row.getValue(), row.getKey(), numerator, denominator);
                        }
                    });
                }
            }
        };
    }

    /// `method.overrides` or `method.implementations` of a function or an accessor that Java does not see, by the rules
    /// of `NumOverridesMethodCalculator` and `NumImplementationsMethodCalculator`: the functions that override it
    /// ([KotlinHiddenFunctions#overriding]) if it can be overridden and is not abstract, or those of them that are not
    /// abstract if it is abstract. The row of an accessor is never abstract, so it only has overrides
    /// ([KotlinHiddenAccessors#overrides]). `null` if the metric has no value for the row.
    private static @Nullable Integer hiddenOverriding(@NotNull String metricId, @NotNull KtDeclaration method,
                                                      @NotNull InheritorMap inheritors) {
        final boolean ofOverrides = metricId.equals(MethodMetrics.NUM_OVERRIDES.getId());
        if (method instanceof KtPropertyAccessor accessor) {
            return ofOverrides ? KotlinHiddenAccessors.overrides(accessor, inheritors) : null;
        }
        if (!(method instanceof KtNamedFunction function) || !KotlinHiddenFunctions.isHidden(function)) {
            return null;
        }
        if (ofOverrides) {
            return isAbstract(function) || !KotlinHiddenFunctions.isOverridable(function) ? null
                    : KotlinHiddenFunctions.overriding(function, inheritors).size();
        }
        if (!isAbstract(function) || KotlinHiddenFunctions.ownerOf(function) == null) {
            return null;
        }
        int implementations = 0;
        for (final KtNamedFunction overriding : KotlinHiddenFunctions.overriding(function, inheritors)) {
            if (!isAbstract(overriding)) {
                implementations++;
            }
        }
        return implementations;
    }

    /// A measure of the operations of a class or an interface ([#OPERATION_METRICS]) that gives each class row with
    /// a node its value ([#operations]).
    private static @NotNull LanguageMeasure operationMeasure(@NotNull String metricId, @NotNull ClassMeasure java) {
        return (file, context, out) -> {
            final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes((KtFile) file);
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                final PsiClass node = nodes.get(row.getKey());
                if (node != null) {
                    final Double value = operations(metricId, java, row.getKey(), node, context);
                    if (value != null) {
                        out.value(row.getValue(), row.getKey(), value);
                    }
                }
            }
        };
    }

    /// The value of a metric of the operations for a class row: what the Java computation gives for its node, plus
    /// the functions ([KotlinHiddenFunctions]) and accessors ([KotlinHiddenAccessors]) that Java does not see that the
    /// rule of the metric takes: those that the class declares and those it inherits for the size
    /// (`ClassMembers.memberMethods`), with the constructors that Java does not see ([#hiddenConstructors]); the
    /// declared ones that are not abstract and are private or override no concrete one for the added; the inherited
    /// ones that are not abstract for the inherited; the declared ones that are not abstract and override a concrete
    /// one for the overridden. `null` if the Java computation gives no value (a class that is not measured).
    private static @Nullable Double operations(@NotNull String metricId, @NotNull ClassMeasure java,
                                               @NotNull KtClassOrObject aClass, @NotNull PsiClass node,
                                               @NotNull RunContext context) {
        final Double value = javaValue(java, node, context);
        if (value == null) {
            return null;
        }
        final List<KtNamedFunction> declared = KotlinHiddenFunctions.declaredIn(aClass);
        final List<KotlinHiddenAccessors.Accessor> declaredAccessors = KotlinHiddenAccessors.declaredIn(aClass);
        int hidden = 0;
        if (metricId.equals(ClassMetrics.CLASS_SIZE_OPERATIONS.getId())
                || metricId.equals(InterfaceMetrics.INTERFACE_SIZE_OPERATIONS.getId())) {
            hidden = declared.size() + KotlinHiddenFunctions.inherited(aClass, node).size()
                    + declaredAccessors.size() + KotlinHiddenAccessors.inherited(aClass, node).size()
                    + hiddenConstructors(aClass);
        } else if (metricId.equals(ClassMetrics.NUM_OPERATIONS_INHERITED.getId())) {
            for (final KtNamedFunction function : KotlinHiddenFunctions.inherited(aClass, node)) {
                hidden += isAbstract(function) ? 0 : 1;
            }
            for (final KotlinHiddenAccessors.Accessor accessor : KotlinHiddenAccessors.inherited(aClass, node)) {
                hidden += accessor.isAbstract() ? 0 : 1;
            }
        } else {
            final boolean added = metricId.equals(ClassMetrics.NUM_OPERATIONS_ADDED.getId());
            for (final KtNamedFunction function : declared) {
                if (!isAbstract(function) && (added
                        ? KotlinHiddenFunctions.isPrivate(function)
                                || !KotlinOverrides.hasConcreteSuper(function, false)
                        : KotlinOverrides.hasConcreteSuper(function, false))) {
                    hidden++;
                }
            }
            for (final KotlinHiddenAccessors.Accessor accessor : declaredAccessors) {
                if (!accessor.isAbstract() && (added
                        ? accessor.isPrivate()
                                || !KotlinOverrides.hasConcreteSuper(accessor.property(), accessor.isSetter())
                        : KotlinOverrides.hasConcreteSuper(accessor.property(), accessor.isSetter()))) {
                    hidden++;
                }
            }
        }
        return value + hidden;
    }

    /// The constructors that the class writes and that Java does not see, for which its node has no constructor: those
    /// of a `value class`, or with `@JvmSynthetic`.
    private static int hiddenConstructors(@NotNull KtClassOrObject aClass) {
        int hidden = aClass.getPrimaryConstructor() != null && KotlinGraph.methodOf(aClass) == null ? 1 : 0;
        for (final KtSecondaryConstructor constructor : aClass.getSecondaryConstructors()) {
            hidden += KotlinGraph.methodOf(constructor) == null ? 1 : 0;
        }
        return hidden;
    }

    /// The value that the Java computation gives for the node, or `null` if it gives none.
    private static @Nullable Double javaValue(@NotNull ClassMeasure java, @NotNull PsiClass node,
                                              @NotNull RunContext context) {
        final Double[] value = {null};
        java.measure(node, context, new Measurement() {
            @Override
            public void value(double measured) {
                value[0] = measured;
            }

            @Override
            public void ratio(double numerator, double denominator) {
            }
        });
        return value[0];
    }

    /// What a measure of a method row gives for the declaration.
    @FunctionalInterface
    interface MethodValue {
        double of(@NotNull KtDeclaration method);
    }

    /// What a measure of a class row gives for the class.
    @FunctionalInterface
    interface ClassValue {
        double of(@NotNull KtClassOrObject aClass);
    }

    /// A measure that gives every method row of the file its value.
    static @NotNull LanguageMeasure methodMeasure(@NotNull MethodValue value) {
        return (file, context, out) -> {
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                out.value(row.getValue(), row.getKey(), value.of(row.getKey()));
            }
        };
    }

    /// How `MethodCallMap` counts the calls of a declaration that Java does not see as a method.
    @FunctionalInterface
    private interface HiddenCount {
        int of(@NotNull MethodCallMap map, @NotNull PsiElement declaration,
               @NotNull Function<PsiElement, List<? extends PsiElement>> supers);
    }

    /// `method.times-called`, `-product` or `-test`, as the Java calculators do: what the `MethodCallMap` of the run
    /// counts for the method that Java sees ([KotlinGraph#methodOf]) or, for a function or a constructor that Java does
    /// not see, or sees with another name, for its declaration ([#searchedDeclaration]), with the functions it
    /// overrides; and the entries of the enum that call it if it is a constructor ([KotlinEnumCalls]) and its file is
    /// one of those that the metric counts. The initialization of an `object` or a companion, which nobody can call,
    /// and any other row without a method have no value.
    private static @NotNull LanguageMeasure timesCalledMeasure(
            @NotNull ToIntBiFunction<MethodCallMap, PsiMethod> count, @NotNull HiddenCount hiddenCount,
            @NotNull Predicate<PsiFile> counted) {
        return (file, context, out) -> {
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                if (row.getKey() instanceof KtObjectDeclaration) {
                    continue;
                }
                final PsiMethod method = KotlinGraph.methodOf(row.getKey());
                final KtDeclaration declaration = searchedDeclaration(row.getKey(), method);
                if (method == null && declaration == null) {
                    continue;
                }
                final MethodCallMap calls = context.get(MethodCallMap.INPUT);
                out.value(row.getValue(), row.getKey(), (declaration == null ? count.applyAsInt(calls, method)
                        : hiddenCount.of(calls, declaration, KotlinHiddenFunctions::callSupers))
                        + (counted.test(file) ? KotlinEnumCalls.of(row.getKey()) : 0));
            }
        };
    }

    // The declaration whose references are the calls of the method row, when those of the method that Java sees are
    // not or there is none: a function that Java does not see (KotlinHiddenFunctions) or sees with the name of a
    // `@JvmName`, which Kotlin code does not write; and a constructor that Java does not see, that of a value class or
    // one with a value class in its parameters. `null` for any other row
    private static @Nullable KtDeclaration searchedDeclaration(KtDeclaration row, @Nullable PsiMethod method) {
        if (row instanceof KtNamedFunction function) {
            final String name = function.getName();
            // Java sees `name$module` for an `internal` function, which the search of the method takes into account
            return method == null ? KotlinHiddenFunctions.isHidden(function) ? function : null
                    : name == null || method.getName().equals(name) || method.getName().startsWith(name + "$") ? null
                            : function;
        }
        final KtClassOrObject owner = row instanceof KtSecondaryConstructor constructor
                ? constructor.getContainingClassOrObject() : row instanceof KtClassOrObject aClass ? aClass : null;
        // the constructors of a class that Java does not see, as a local one, have no value
        if (method != null || owner == null || !(owner.getContainingFile() instanceof KtFile file) || file.isCompiled()
                || !KotlinGraph.nodes(file).containsKey(owner)) {
            return null;
        }
        return owner == row ? owner.getPrimaryConstructor() : row;
    }

    /// A measure that gives the class rows of the file that the filter accepts their value.
    static @NotNull LanguageMeasure classMeasure(@NotNull Predicate<KtClassOrObject> measured,
                                                 @NotNull ClassValue value) {
        return (file, context, out) -> {
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                if (measured.test(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), value.of(row.getKey()));
                }
            }
        };
    }

    /// A measure of LCOM, TCC, LCC or LCOM-HS ([FileCohesion]) for the class rows, which reports what the metric
    /// gives, if anything. A companion object is part of its class: its row takes the value of the class.
    private static @NotNull LanguageMeasure cohesionMeasure(@NotNull BiConsumer<KotlinCohesion, Measurement> metric) {
        return (file, context, out) -> {
            final FileCohesion cohesion = FileCohesion.of(file, context);
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                final KtClassOrObject owner = KotlinGraph.ownerOf(row.getKey());
                if (!isMeasuredClass(owner)) {
                    continue;
                }
                metric.accept(cohesion.ofClass(owner), new Measurement() {
                    @Override
                    public void value(double value) {
                        out.value(row.getValue(), row.getKey(), value);
                    }

                    @Override
                    public void ratio(double numerator, double denominator) {
                        out.ratio(row.getValue(), row.getKey(), numerator, denominator);
                    }
                });
            }
        };
    }

    /// A measure that gives every method row of the file that is not abstract its value, as for Java an abstract
    /// method has none.
    static @NotNull LanguageMeasure codeMeasure(@NotNull MethodValue value) {
        return (file, context, out) -> {
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                if (!isAbstract(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), value.of(row.getKey()));
                }
            }
        };
    }

    /// A measure of what the code of every method row of the file that is not abstract uses ([FileUses]), which
    /// reports its value or its ratio, or nothing, as a Java `MethodMeasure` does.
    static @NotNull LanguageMeasure usesMeasure(@NotNull BiConsumer<KotlinMethodUses, Measurement> metric) {
        return (file, context, out) -> {
            final FileUses uses = FileUses.of(file, context);
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                if (isAbstract(row.getKey())) {
                    continue;
                }
                metric.accept(uses.ofMethod(row.getKey()), new Measurement() {
                    @Override
                    public void value(double value) {
                        out.value(row.getValue(), row.getKey(), value);
                    }

                    @Override
                    public void ratio(double numerator, double denominator) {
                        out.ratio(row.getValue(), row.getKey(), numerator, denominator);
                    }
                });
            }
        };
    }

    /// Whether the method row is abstract, as `MethodTraits.isAbstract` for Java: a function without a body that is
    /// not `external`. An `external` function is the `native` method of Kotlin: no body, but not abstract.
    static boolean isAbstract(@NotNull KtDeclaration method) {
        return method instanceof KtNamedFunction function && !function.hasBody()
                && !function.hasModifier(KtTokens.EXTERNAL_KEYWORD);
    }

    /// Whether the method row has a body, as `PsiMethod#getBody` is not `null` for Java: every row but a function
    /// without one. A secondary constructor always has one, as a Java constructor (`constructor() : this(1)` is
    /// `A() { this(1); }`); an accessor has a row only with a body.
    static boolean hasBody(@NotNull KtDeclaration method) {
        return !(method instanceof KtNamedFunction function) || function.hasBody();
    }

    /// `method.halstead-*`, as `HalsteadMethodCalculator` does for Java: the measure of the Halstead counts of every
    /// method row that is not abstract, counted once per file ([FileHalstead]).
    private static @NotNull LanguageMeasure methodHalsteadMeasure(
            @NotNull ToDoubleFunction<KotlinHalstead.Counts> measure) {
        return (file, context, out) -> {
            final FileHalstead halstead = FileHalstead.of(file, context);
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                if (!isAbstract(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), measure.applyAsDouble(halstead.ofMethod(row.getKey())));
                }
            }
        };
    }

    /// The counts that the three quality criteria profiles of a method row add up, as `QCPCounts` for Java: `branches`
    /// is the cyclomatic complexity without `&&`, `||` and `catch`, and `jumps`, the `break` and `continue`.
    private record QcpCounts(KotlinHalstead.Counts halstead, int branches, int controls, int executable, int jumps,
                             int depth) {
    }

    /// `method.qcp-*`, with the formulas of `QCPCorrectnessCalculator`, `QCPMaintainabilityCalculator` and
    /// `QCPReliabilityCalculator`, of every method row that is not abstract; the Halstead counts are those of the
    /// file ([FileHalstead]).
    private static @NotNull LanguageMeasure qcpMeasure(@NotNull ToDoubleFunction<QcpCounts> formula) {
        return (file, context, out) -> {
            final FileHalstead halstead = FileHalstead.of(file, context);
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                final KtDeclaration method = row.getKey();
                if (!isAbstract(method)) {
                    out.value(row.getValue(), method, formula.applyAsDouble(new QcpCounts(
                            halstead.ofMethod(method),
                            KotlinCyclomaticComplexity.calculateBranches(method), KotlinCounts.controlStatements(method),
                            KotlinCounts.executableStatements(method), KotlinCounts.branchStatements(method),
                            KotlinControlFlow.nestingDepthWithoutNestedCode(method))));
                }
            }
        };
    }

    /// `class.halstead-*`, as `HalsteadClassCalculator` does for Java: the measure of the Halstead counts of the code
    /// of every class row of the class metrics, counted once per file ([FileHalstead]).
    private static @NotNull LanguageMeasure classHalsteadMeasure(
            @NotNull ToDoubleFunction<KotlinHalstead.Counts> measure) {
        return (file, context, out) -> {
            final FileHalstead halstead = FileHalstead.of(file, context);
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                if (isMeasuredClass(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), measure.applyAsDouble(halstead.ofClass(row.getKey())));
                }
            }
        };
    }

    // As NumConstructorsCalculator does for Java: the constructors that are written, the primary one being written when
    // the header has its parentheses
    private static double constructors(KtClassOrObject aClass) {
        return (aClass.getPrimaryConstructorParameterList() == null ? 0 : 1) + aClass.getSecondaryConstructors().size();
    }

    // As NumTestMethodsClassCalculator does for Java: the test cases of the methods of the class, and those of its
    // `@Nested` classes, which are part of it; for a Kotest or Spek spec, its tests, which are lambdas (KotlinSpecs)
    private static double testMethods(KtClassOrObject aClass) {
        double tests = KotlinSpecs.of(aClass).tests();
        for (final KtDeclaration method : KotlinRows.declaredMethodsOf(aClass)) {
            tests += KotlinTests.testCount(method);
        }
        for (final KtClassOrObject nested : KotlinTests.nestedClasses(aClass)) {
            tests += testMethods(nested);
        }
        return tests;
    }

    // As NumTestAssertsClassCalculator does for Java: the assertion calls of the test methods of the class, and of its
    // `@Nested` classes, which are part of it; for a Kotest or Spek spec, those of its tests (KotlinSpecs)
    private static double testAssertions(KtClassOrObject aClass) {
        double assertions = KotlinSpecs.of(aClass).assertions();
        for (final KtDeclaration method : KotlinRows.declaredMethodsOf(aClass)) {
            if (KotlinTests.isTestMethod(method)) {
                assertions += KotlinTests.assertions(method);
            }
        }
        for (final KtClassOrObject nested : KotlinTests.nestedClasses(aClass)) {
            assertions += testAssertions(nested);
        }
        return assertions;
    }

    /// As `ClassTotals` does for Java (`class.wmc`, with the branches of the method, and `class.cognitive-total`, with
    /// its cognitive complexity): the sum of the complexity of the methods of the class that are not abstract, its
    /// `<init>` and the members of the object expressions of its initialization code included.
    ///
    /// @param row   the class, or the file for its file class
    /// @param parts is told the value of each method, if there is one
    static int totalComplexity(@NotNull KtElement row, @NotNull ToIntFunction<KtDeclaration> complexityOf,
                               @Nullable PartCollector parts) {
        int total = 0;
        for (final KtDeclaration method : row instanceof KtFile file
                ? KotlinRows.fileClassMethodsOf(file) : KotlinRows.methodsOf((KtClassOrObject) row)) {
            if (!isAbstract(method)) {
                final int value = complexityOf.applyAsInt(method);
                total += value;
                if (parts != null) {
                    parts.add(method, PartKind.METHOD, value, 0);
                }
            }
        }
        return total;
    }

    /// `class.ocavg` (`average`) or `class.ocmax`, as `AverageOperationComplexityCalculator` and
    /// `MaximumOperationComplexityCalculator` do for Java: over the branches of the methods of the class with a
    /// body ([KotlinRows#methodsOf], `<init>` included); a class without any has no value. With the cognitive
    /// complexity of the method as `complexityOf`, they are `class.cognitive-avg` and `class.cognitive-max`.
    private static @NotNull LanguageMeasure operationComplexityMeasure(boolean average,
                                                                       ToIntFunction<KtDeclaration> complexityOf) {
        return (file, context, out) -> {
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                if (isMeasuredClass(row.getKey())) {
                    operationComplexity(KotlinRows.methodsOf(row.getKey()), row.getValue(), row.getKey(), average,
                                        complexityOf, out);
                }
            }
        };
    }

    /// What a measure of the complexity of a method row reads from the values of its file.
    @FunctionalInterface
    private interface ComplexityValue {
        double of(@NotNull FileComplexity complexity, @NotNull KtDeclaration method);
    }

    /// How a class row sums up the values of its methods.
    private enum Aggregate { AVERAGE, MINIMUM, MAXIMUM }

    /// `method.mi` or `method.npath`, as `MaintainabilityIndexCalculator` and `NPathComplexityCalculator` do for
    /// Java: the value of every method row that is not abstract, computed once per file ([FileComplexity]).
    private static @NotNull LanguageMeasure methodComplexityMeasure(@NotNull ComplexityValue value) {
        return (file, context, out) -> {
            final FileComplexity complexity = FileComplexity.of(file, context);
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                if (!isAbstract(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), value.of(complexity, row.getKey()));
                }
            }
        };
    }

    /// `class.mi-avg`, `class.mi-min` or `class.npath-max`, as `MaintainabilityIndexClassCalculator` and
    /// `MaximumNPathComplexityCalculator` do for Java: over the values of the methods of the class with a body
    /// ([KotlinRows#methodsOf], `<init>` included), the methods of `class.ocavg`; a class without any has no value.
    private static @NotNull LanguageMeasure classComplexityMeasure(@NotNull ComplexityValue value,
                                                                   @NotNull Aggregate aggregate) {
        return (file, context, out) -> {
            final FileComplexity complexity = FileComplexity.of(file, context);
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                if (isMeasuredClass(row.getKey())) {
                    aggregateComplexity(KotlinRows.methodsOf(row.getKey()), row.getValue(), row.getKey(), complexity,
                            value, aggregate, out);
                }
            }
        };
    }

    // Reports what sums up the values of the methods with a body of a class or of the file class, nothing if none has a
    // body
    private static void aggregateComplexity(List<KtDeclaration> methods, String key, PsiElement element,
                                            FileComplexity complexity, ComplexityValue value, Aggregate aggregate,
                                            KeyedMeasurement out) {
        double sum = 0;
        double minimum = Double.POSITIVE_INFINITY;
        double maximum = Double.NEGATIVE_INFINITY;
        int numMethods = 0;
        for (final KtDeclaration method : methods) {
            if (hasBody(method)) {
                final double methodValue = value.of(complexity, method);
                sum += methodValue;
                minimum = Math.min(minimum, methodValue);
                maximum = Math.max(maximum, methodValue);
                numMethods++;
            }
        }
        if (numMethods != 0) {
            switch (aggregate) {
                case AVERAGE -> out.ratio(key, element, sum, numMethods);
                case MINIMUM -> out.value(key, element, minimum);
                case MAXIMUM -> out.value(key, element, maximum);
            }
        }
    }

    // Reports the average or the maximum of the branches of the methods with a body of a class or of the file class,
    // nothing if none has a body
    private static void operationComplexity(List<KtDeclaration> methods, String key, PsiElement element,
                                            boolean average, ToIntFunction<KtDeclaration> complexityOf,
                                            KeyedMeasurement out) {
        int complexity = 0;
        int maxComplexity = 0;
        int numMethods = 0;
        for (final KtDeclaration method : methods) {
            if (hasBody(method)) {
                final int branches = complexityOf.applyAsInt(method);
                complexity += branches;
                maxComplexity = Math.max(maxComplexity, branches);
                numMethods++;
            }
        }
        if (numMethods != 0) {
            if (average) {
                out.ratio(key, element, complexity, numMethods);
            } else {
                out.value(key, element, maxComplexity);
            }
        }
    }

    /// `class.statements`, as `NumStatementsClassCalculator` does for Java: the statements of the code of the class
    /// itself, not that of its nested classes with a row.
    private static @NotNull LanguageMeasure classStatementsMeasure() {
        return (file, context, out) -> {
            final Map<KtClassOrObject, String> classes = FileRows.of(file, context).classes();
            final Set<KtClassOrObject> rows = classes.keySet();
            for (final Map.Entry<KtClassOrObject, String> row : classes.entrySet()) {
                if (isMeasuredClass(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), KotlinCounts.statements(row.getKey(), rows));
                }
            }
        };
    }

    /// `class.osavg` (`average`) or `class.osmax`, as `AverageOperationSizeCalculator` and
    /// `MaximumOperationSizeCalculator` do for Java: the statements of the functions of the class with a body; a class
    /// without any has no value.
    private static @NotNull LanguageMeasure operationSizeMeasure(boolean average) {
        return (file, context, out) -> {
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                if (!isMeasuredClass(row.getKey())) {
                    continue;
                }
                final List<Integer> sizes = KotlinCounts.operationSizes(row.getKey());
                if (!sizes.isEmpty()) {
                    if (average) {
                        out.ratio(row.getValue(), row.getKey(), sizes.stream().mapToInt(Integer::intValue).sum(),
                                sizes.size());
                    } else {
                        out.value(row.getValue(), row.getKey(), Collections.max(sizes));
                    }
                }
            }
        };
    }

    /// `class.opavg`, as `AverageOperationParametersCalculator` does for Java: the parameters of the methods of the
    /// class over their number, those without a body and `<init>` (with the parameters of the primary constructor)
    /// included.
    private static @NotNull LanguageMeasure operationParametersMeasure() {
        return (file, context, out) -> {
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                if (isMeasuredClass(row.getKey())) {
                    final List<KtDeclaration> methods = KotlinRows.declaredMethodsOf(row.getKey());
                    int parameters = 0;
                    for (final KtDeclaration method : methods) {
                        parameters += KotlinCounts.parameters(method);
                    }
                    out.ratio(row.getValue(), row.getKey(), parameters, methods.size());
                }
            }
        };
    }

    /// `method.control-density`, as `ControlDensityCalculator` does for Java: the control statements over the
    /// statements of every method row that is not abstract, 0 without statements.
    private static @NotNull LanguageMeasure controlDensityMeasure() {
        return (file, context, out) -> {
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                if (!isAbstract(row.getKey())) {
                    final KotlinControlFlow.Density density = KotlinControlFlow.density(row.getKey());
                    if (density.statements() == 0) {
                        out.value(row.getValue(), row.getKey(), 0);
                    } else {
                        out.ratio(row.getValue(), row.getKey(), density.controls(), density.statements());
                    }
                }
            }
        };
    }

    /// `method.rloc`, as `RelativeLinesOfCodeCalculator` does for Java: the lines of the method over those of its
    /// class (the class itself for `<init>`); a function that is not in a class has no value.
    private static @NotNull LanguageMeasure relativeLinesMeasure() {
        return (file, context, out) -> {
            // the lines of each class, counted once per class and not per method
            final Map<KtClassOrObject, Integer> classLines = new HashMap<>();
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                final KtClassOrObject owner = KotlinRows.isInitRow(row.getKey()) ? (KtClassOrObject) row.getKey()
                        : PsiTreeUtil.getParentOfType(row.getKey(), KtClassOrObject.class, true);
                if (owner != null) {
                    final int numClassLines = classLines.computeIfAbsent(owner,
                            KotlinComputations::linesWithoutInnerClasses);
                    // no lines of its own to divide by: the cell stays empty
                    if (numClassLines > 0) {
                        out.ratio(row.getValue(), row.getKey(), KotlinCode.of(row.getKey()).lines(), numClassLines);
                    }
                }
            }
        };
    }

    /// `method.comment-ratio`, as `CommentRatioMethodCalculator` does for Java: the lines of the comments of the
    /// code of the row ([KotlinCode]) over its lines; 0 if it has none.
    private static @NotNull LanguageMeasure methodCommentRatioMeasure() {
        return (file, context, out) -> {
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                final KotlinCode code = KotlinCode.of(row.getKey());
                final int lines = code.lines();
                if (lines == 0) {
                    out.value(row.getValue(), row.getKey(), 0);
                } else {
                    out.ratio(row.getValue(), row.getKey(), code.commentLines(), lines);
                }
            }
        };
    }

    /// `method.true-comment-ratio`, as `TrueCommentRatioMethodCalculator` does for Java: the lines that only hold
    /// comments over the other lines of the code of the row ([KotlinCode]).
    private static @NotNull LanguageMeasure methodTrueCommentRatioMeasure() {
        return (file, context, out) -> {
            for (final Map.Entry<KtDeclaration, String> row : FileRows.of(file, context).methods().entrySet()) {
                final KotlinCode code = KotlinCode.of(row.getKey());
                final int commentLines = code.commentOnlyLines();
                out.ratio(row.getValue(), row.getKey(), commentLines, code.lines() - commentLines);
            }
        };
    }

    /// `class.comment-ratio` or, with `onlyComments`, `class.true-comment-ratio` (and those of interfaces), as
    /// `CommentRatioTypeCalculator` and `TrueCommentRatioTypeCalculator` do for Java: the lines of the comments of the
    /// class over its own lines, or the own lines that only hold comments over its other own lines.
    private static @NotNull LanguageMeasure classCommentRatioMeasure(@NotNull Predicate<KtClassOrObject> measured,
                                                                     boolean onlyComments) {
        return (file, context, out) -> {
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                final KtClassOrObject aClass = row.getKey();
                if (!measured.test(aClass)) {
                    continue;
                }
                final int lines = linesWithoutInnerClasses(aClass);
                if (onlyComments) {
                    final Set<KtClassOrObject> inner = Set.copyOf(KotlinRows.innerClassesWithRow(aClass));
                    final int commentLines = LineCounts.countCommentOnlyLines(aClass, inner::contains);
                    out.ratio(row.getValue(), aClass, commentLines, lines - commentLines);
                } else {
                    out.ratio(row.getValue(), aClass, KotlinComments.ownCommentLines(aClass), lines);
                }
            }
        };
    }

    /// `class.javadoc-method-coverage`, `class.javadoc-field-coverage` and those of interfaces, as
    /// `PercentMethodsJavadocedTypeCalculator` and `PercentFieldsJavadocedClassCalculator` do for Java: the documented
    /// declarations among those the class has to document; 0 over 0 if it has none.
    private static @NotNull LanguageMeasure docCoverageMeasure(
            @NotNull Predicate<KtClassOrObject> measured,
            @NotNull Function<KtClassOrObject, List<KtDeclaration>> documentable) {
        return (file, context, out) -> {
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                if (measured.test(row.getKey())) {
                    final List<KtDeclaration> declarations = documentable.apply(row.getKey());
                    out.ratio(row.getValue(), row.getKey(),
                            declarations.stream().filter(KotlinComments::isDocumented).count(), declarations.size());
                }
            }
        };
    }

    /// `class.woc`, as `WeightOfClassCalculator` does for Java ([KotlinMembers#weight]): the functional public members
    /// over the public members; 0 over 0 for a class without public members.
    private static @NotNull LanguageMeasure weightOfClassMeasure() {
        return (file, context, out) -> {
            for (final Map.Entry<KtClassOrObject, String> row : FileRows.of(file, context).classes().entrySet()) {
                if (isMeasuredClass(row.getKey())) {
                    final KotlinMembers.Weight weight = KotlinMembers.weight(row.getKey());
                    out.ratio(row.getValue(), row.getKey(), weight.functional(), weight.members());
                }
            }
        };
    }

    /// `class.todo-comments` and `interface.todo-comments`, as `TodoCommentCountTypeCalculator` does for Java: the TODO
    /// items inside the declaration of the class that no nested class or interface with a value holds. Those of an
    /// `object` expression, a local class or an annotation class count in the class that holds them.
    private static @NotNull LanguageMeasure classTodoMeasure(@NotNull Predicate<KtClassOrObject> measured) {
        return (file, context, out) -> {
            final CurrentFileCache cache = context.get(CurrentFileCache.INPUT);
            final Map<KtClassOrObject, String> rows = FileRows.of(file, context).classes();
            final Predicate<PsiElement> hasRow = element -> element instanceof KtClassOrObject aClass
                    && rows.containsKey(aClass) && (isMeasuredClass(aClass) || isMeasuredInterface(aClass));
            for (final Map.Entry<KtClassOrObject, String> row : rows.entrySet()) {
                if (measured.test(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), cache.ownTodoItemsCount(row.getKey(), hasRow));
                }
            }
        };
    }

    /// A row of the class metrics, as `ClassTraits.isMeasuredClass` for Java: neither an interface nor an annotation
    /// class.
    static boolean isMeasuredClass(@NotNull KtClassOrObject aClass) {
        return !KotlinRows.isInterface(aClass) && !KotlinRows.isAnnotation(aClass);
    }

    /// A row of the interface metrics, as `ClassTraits.isMeasuredInterface` for Java: an interface, not an annotation
    /// class.
    static boolean isMeasuredInterface(@NotNull KtClassOrObject aClass) {
        return KotlinRows.isInterface(aClass);
    }

    /// The class row that counts the static state of a class: for a companion object, the class that declares it
    /// ([KotlinGraph#ownerOf]), since its properties are static fields of that class for Java. Any other class counts
    /// its own, and so does the companion object of an interface or an annotation class: they have no row in the class
    /// metrics, and their companion object keeps the fields.
    static @NotNull KtClassOrObject staticStateOwnerOf(@NotNull KtClassOrObject aClass) {
        final KtClassOrObject owner = KotlinGraph.ownerOf(aClass);
        return isMeasuredClass(owner) ? owner : aClass;
    }

    // As LineCounts.countLinesWithoutInnerClasses does for Java: counted per line and not by subtracting the lines of
    // each inner class, which takes a line shared by several of them away once for each (`class A { object B; object
    // C }` has one line), so it is never zero or negative for a class with code of its own
    private static int linesWithoutInnerClasses(KtClassOrObject aClass) {
        return LineCounts.countLinesOutside(aClass, KotlinRows.innerClassesWithRow(aClass));
    }

    // As SourceLinesOfCodeTypeCalculator does for Java
    static double sourceLinesWithoutInnerClasses(KtClassOrObject aClass) {
        final Set<KtClassOrObject> inner = Set.copyOf(KotlinRows.innerClassesWithRow(aClass));
        return linesWithoutInnerClasses(aClass) - LineCounts.countCommentOnlyLines(aClass, inner::contains);
    }

    /// The rows of the file in progress and their keys, computed once per file for every metric of the run. Only the
    /// file in progress is kept, as `CurrentFileCache` does for Java: asking about another file, or about the same file
    /// after PSI has changed ([FileInProgress]), drops them.
    static final class FileRows {

        static final RunInput<FileRows> INPUT = RunInput.of("KotlinFileRows", context -> new FileRows());

        private final FileInProgress inProgress = new FileInProgress();
        private @Nullable KtFile file = null;
        private @Nullable Map<KtDeclaration, String> methods = null;
        private @Nullable Map<KtClassOrObject, String> classes = null;
        private @Nullable List<KtClassOrObject> allClasses = null;
        private boolean fileClassKnown = false;
        private @Nullable String fileClass = null;

        private FileRows() {
        }

        /// The rows of the file, from the context of the run.
        static @NotNull FileRows of(@NotNull PsiFile file, @NotNull RunContext context) {
            final FileRows rows = context.get(INPUT);
            rows.enter((KtFile) file);
            return rows;
        }

        /// The method rows of the file and their keys, in document order.
        @NotNull Map<KtDeclaration, String> methods() {
            if (methods == null) {
                methods = KotlinKeys.ofMethods(file);
            }
            return methods;
        }

        /// The class rows of the file and their keys, nested ones first.
        @NotNull Map<KtClassOrObject, String> classes() {
            if (classes == null) {
                classes = KotlinKeys.ofClasses(file);
            }
            return classes;
        }

        /// The key of the file class row of the file ([KotlinKeys#ofFileClass]), or `null` if it has none
        /// ([KotlinRows#hasFileClassRow]).
        @Nullable String fileClass() {
            if (!fileClassKnown) {
                fileClass = KotlinRows.hasFileClassRow(file) ? KotlinKeys.ofFileClass(file) : null;
                fileClassKnown = true;
            }
            return fileClass;
        }

        /// Every class, object and interface of the file, wherever it is (`object` expressions and local classes
        /// included), in document order; enum entries are left out. Unlike [#classes()] it is not the rows: it is
        /// what the class counts walk the file for.
        @NotNull List<KtClassOrObject> allClasses() {
            if (allClasses == null) {
                final List<KtClassOrObject> found = new ArrayList<>();
                file.accept(new PsiRecursiveElementWalkingVisitor() {
                    @Override
                    public void visitElement(@NotNull PsiElement element) {
                        if (element instanceof KtClassOrObject aClass && !(aClass instanceof KtEnumEntry)) {
                            found.add(aClass);
                        }
                        super.visitElement(element);
                    }
                });
                allClasses = found;
            }
            return allClasses;
        }

        private void enter(KtFile file) {
            if (inProgress.enter(file)) {
                this.file = file;
                methods = null;
                classes = null;
                allClasses = null;
                fileClassKnown = false;
                fileClass = null;
            }
        }
    }

    /// The Halstead counts of the rows of the file in progress ([KotlinHalstead]), computed once per file and run for
    /// every metric that asks for them. Only the file in progress is kept, as [FileRows] does: asking about another
    /// file, or about the same file after PSI has changed, drops them.
    static final class FileHalstead {

        static final RunInput<FileHalstead> INPUT = RunInput.of("KotlinFileHalstead", context -> new FileHalstead());

        private final FileInProgress inProgress = new FileInProgress();
        private final Map<KtDeclaration, KotlinHalstead.Counts> methods = new HashMap<>();
        private final Map<KtClassOrObject, KotlinHalstead.Counts> classes = new HashMap<>();

        private FileHalstead() {
        }

        /// The counts of the file, from the context of the run.
        static @NotNull FileHalstead of(@NotNull PsiFile file, @NotNull RunContext context) {
            final FileHalstead halstead = context.get(INPUT);
            if (halstead.inProgress.enter(file)) {
                halstead.methods.clear();
                halstead.classes.clear();
            }
            return halstead;
        }

        /// Those of a method row of the file.
        @NotNull KotlinHalstead.Counts ofMethod(@NotNull KtDeclaration method) {
            return methods.computeIfAbsent(method, KotlinHalstead::ofMethod);
        }

        /// Those of a class row of the file.
        @NotNull KotlinHalstead.Counts ofClass(@NotNull KtClassOrObject aClass) {
            return classes.computeIfAbsent(aClass, KotlinHalstead::ofClass);
        }
    }

    /// What the code of the method rows of the file in progress uses ([KotlinMethodUses]), found once per file and
    /// run for the six metrics that read it. Only the file in progress is kept, as [FileHalstead] does.
    static final class FileUses {

        static final RunInput<FileUses> INPUT = RunInput.of("KotlinFileUses", context -> new FileUses());

        private final FileInProgress inProgress = new FileInProgress();
        private final Map<KtDeclaration, KotlinMethodUses> methods = new HashMap<>();

        private FileUses() {
        }

        /// The uses of the file, from the context of the run.
        static @NotNull FileUses of(@NotNull PsiFile file, @NotNull RunContext context) {
            final FileUses uses = context.get(INPUT);
            if (uses.inProgress.enter(file)) {
                uses.methods.clear();
            }
            return uses;
        }

        /// Those of a method row of the file.
        @NotNull KotlinMethodUses ofMethod(@NotNull KtDeclaration method) {
            return methods.computeIfAbsent(method, KotlinMethodUses::of);
        }
    }

    /// The cohesion of the classes of the file in progress ([KotlinCohesion]), found once per file and run for the four
    /// metrics that read it and for the rows of a class and of its companion object. Only the file in progress is
    /// kept, as [FileHalstead] does.
    static final class FileCohesion {

        static final RunInput<FileCohesion> INPUT = RunInput.of("KotlinFileCohesion", context -> new FileCohesion());

        private final FileInProgress inProgress = new FileInProgress();
        private final Map<KtClassOrObject, KotlinCohesion> classes = new HashMap<>();

        private FileCohesion() {
        }

        /// The cohesion of the file, from the context of the run.
        static @NotNull FileCohesion of(@NotNull PsiFile file, @NotNull RunContext context) {
            final FileCohesion cohesion = context.get(INPUT);
            if (cohesion.inProgress.enter(file)) {
                cohesion.classes.clear();
            }
            return cohesion;
        }

        /// That of a class of the file.
        @NotNull KotlinCohesion ofClass(@NotNull KtClassOrObject aClass) {
            return classes.computeIfAbsent(aClass, KotlinCohesion::of);
        }
    }

    /// The maintainability index and the NPath complexity of the method rows of the file in progress, computed once per
    /// file and run for the method metric and the class metrics that read them. Only the file in progress is kept,
    /// as [FileHalstead] does.
    static final class FileComplexity {

        static final RunInput<FileComplexity> INPUT =
                RunInput.of("KotlinFileComplexity", context -> new FileComplexity());

        private final FileInProgress inProgress = new FileInProgress();
        private final Map<KtDeclaration, Double> maintainability = new HashMap<>();
        private final Map<KtDeclaration, Long> paths = new HashMap<>();
        private @Nullable FileHalstead halstead = null;

        private FileComplexity() {
        }

        /// The values of the file, from the context of the run.
        static @NotNull FileComplexity of(@NotNull PsiFile file, @NotNull RunContext context) {
            final FileComplexity complexity = context.get(INPUT);
            if (complexity.inProgress.enter(file)) {
                complexity.maintainability.clear();
                complexity.paths.clear();
            }
            complexity.halstead = FileHalstead.of(file, context);
            return complexity;
        }

        /// The maintainability index of a method row of the file, as `MaintainabilityIndex.ofMethod` for Java: from
        /// its Halstead volume ([FileHalstead]), its cyclomatic complexity with every decision and its lines, as
        /// `method.halstead-volume`, `method.cc` and `method.loc` give them.
        double maintainability(@NotNull KtDeclaration method) {
            return maintainability.computeIfAbsent(method, m -> MaintainabilityIndex.of(
                    halstead.ofMethod(m).volume(), KotlinCyclomaticComplexity.calculate(m), KotlinCode.of(m).lines()));
        }

        /// The NPath complexity of a method row of the file ([KotlinNPathComplexity]).
        double paths(@NotNull KtDeclaration method) {
            return paths.computeIfAbsent(method, KotlinNPathComplexity::calculate);
        }
    }

    /// The reduction criteria of `method.ev` and `method.iv`: whether a decision of [KotlinCyclomaticComplexity]
    /// reduces, so that it does not count. The twins of `EssentialCyclomaticComplexityCalculator` and
    /// `DesignComplexityCalculator`. Nothing is resolved; the walks use no recursion.
    static final class Reductions {

        private Reductions() {
        }

        /// For `ev`: the decision has no early exit inside, by the rule of the design ("Saltos y lambdas"). Outside a
        /// lambda every `return` (labelled or not), `throw`, `break` and `continue` is a jump (a `break` of Kotlin
        /// always leaves a loop, since a `when` has none). Inside a lambda, measured from the decision, an unlabelled
        /// `return` is a jump (it leaves the function, from an inline lambda), and so are a `break` and a `continue` of
        /// a loop outside the lambda and a `return` with the label of the function or of a lambda around the decision;
        /// not a `break` nor a `continue` of a loop of the lambda, a `return` with the label of a lambda inside the
        /// decision ([KotlinControlFlow#leaves]), nor a `throw`. Local and anonymous functions, classes and object
        /// expressions are another function: nothing in them is a jump of the decision.
        static boolean isEssentialReducible(@NotNull PsiElement decision) {
            return !jumps(decision);
        }

        /// For `iv`: the branch of the decision calls nothing, a call being what is written as one ("Llamada (iv)" of
        /// the design): a call expression (`f(...)`, `f { }`, of a function or a constructor, an array creation
        /// included), a named infix call (`a to b`), a callable reference or an object expression; not an operator
        /// (`a + b`, `map[k]`, `a in b`) nor a property access, even if a function runs underneath.
        /// The condition is not part of the branch: the branch of a `?:` is its right operand, the left one being its
        /// condition; the operands of a chain of `&&` or `||` after the first are the branch of the chain; and the
        /// branch of a `when` entry is its expression. The conditions of the decisions inside a branch are part of it,
        /// in a `when` entry as in an `if`.
        static boolean isDesignReducible(@NotNull PsiElement decision) {
            return switch (decision) {
                case KtIfExpression expression -> !calls(expression.getThen()) && !calls(expression.getElse());
                case KtLoopExpression loop -> !calls(loop.getBody());
                case KtCatchClause clause -> !calls(clause.getCatchBody());
                case KtWhenEntry entry -> !calls(entry.getExpression());
                case KtBinaryExpression elvis when KotlinCyclomaticComplexity.isElvis(elvis) ->
                        !calls(elvis.getRight());
                case KtBinaryExpression chain -> {
                    for (final KtBinaryExpression link : KotlinCyclomaticComplexity.chainOf(chain)) {
                        if (calls(link.getRight())) {
                            yield false;
                        }
                    }
                    yield true;
                }
                default -> true;
            };
        }

        private static boolean jumps(PsiElement decision) {
            final boolean[] found = {false};
            decision.accept(new PsiRecursiveElementWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    final boolean jump = switch (element) {
                        case KtReturnExpression ret -> KotlinControlFlow.leaves(ret, decision);
                        case KtThrowExpression ignored -> !inLambda(element, decision);
                        case KtBreakExpression breakLoop -> leavesTheLambdas(breakLoop, decision);
                        case KtContinueExpression continueLoop -> leavesTheLambdas(continueLoop, decision);
                        default -> false;
                    };
                    if (jump) {
                        found[0] = true;
                        stopWalking();
                    } else if (!(element instanceof KtNamedFunction || element instanceof KtClassOrObject)) {
                        super.visitElement(element);
                    }
                }
            });
            return found[0];
        }

        // Whether the loop of a `break` or a `continue` is not one of a lambda inside the decision
        private static boolean leavesTheLambdas(KtExpressionWithLabel jump, PsiElement decision) {
            final KtLoopExpression loop = KotlinControlFlow.loopOf(jump);
            return loop == null || !PsiTreeUtil.isAncestor(decision, loop, true) || !inLambda(loop, decision);
        }

        // Whether a lambda lies between the decision and the element inside it (no function or class can: the walk
        // does not enter them)
        private static boolean inLambda(PsiElement element, PsiElement decision) {
            for (PsiElement parent = element.getParent(); parent != null && parent != decision;
                 parent = parent.getParent()) {
                if (parent instanceof KtLambdaExpression) {
                    return true;
                }
            }
            return false;
        }

        private static boolean calls(@Nullable PsiElement branch) {
            if (branch == null) {
                return false;
            }
            final boolean[] found = {false};
            branch.accept(new PsiRecursiveElementWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    if (element instanceof KtCallExpression || element instanceof KtCallableReferenceExpression
                            || element instanceof KtObjectLiteralExpression || isInfixCall(element)) {
                        found[0] = true;
                        stopWalking();
                    } else {
                        super.visitElement(element);
                    }
                }
            });
            return found[0];
        }

        // A named infix call, `a to b`: a binary expression whose operation is a name, not an operator
        private static boolean isInfixCall(PsiElement element) {
            return element instanceof KtBinaryExpression binary && binary.getOperationToken() == KtTokens.IDENTIFIER;
        }
    }
}
