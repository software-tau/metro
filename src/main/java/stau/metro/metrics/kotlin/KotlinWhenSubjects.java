package stau.metro.metrics.kotlin;

import com.intellij.openapi.diagnostic.ControlFlowException;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.idea.KotlinFileType;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtPsiUtil;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtWhenCondition;
import org.jetbrains.kotlin.psi.KtWhenConditionIsPattern;
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import org.jetbrains.kotlin.psi.KtWhenExpression;
import stau.metro.core.LanguageSupport;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.SmartReadAction;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

/// The `when` expressions of the Kotlin files of a run, counted by the sealed or enum class that their subject is of:
/// what `class.when-over-type` and `interface.when-over-type` give, by the definitions of the plan
/// (`docs/plans/2026-12-12-kotlin-when-over-type.md`) and of the help. A `when` counts for the class T when it has a
/// subject whose type is T, a sealed class or interface or an enum class of Kotlin or Java ([#isSealedOrEnum]), and
/// one of its entries names a case: an `is` or `!is` condition, or a condition that names an object or an enum entry.
/// An `else` does not matter.
///
/// The tree tells the candidates ([#isCandidate]), a `when` with a subject and an entry that may name a case, and only
/// those are resolved: the type of the subject is the compiler's answer ([KotlinTypes#subjectClass]), and the names of
/// the conditions are resolved ([KotlinTargets]) only when no `is` condition goes through a sealed type.
///
/// It is built once per run as the input [#INPUT], which the metrics declare, so that the runner builds it before
/// the traversal and outside any read action, as [KotlinExtensionReceivers]: one smart-mode read action per Kotlin
/// file that the run measures (of [RunContext#getTraversedFiles]), whose counted `when` are added only once its read
/// action completes, since a write action may interrupt it and run it again. So a run over part of the project counts
/// the `when` of the files it measures only. A file on which the compiler fails counts nothing and the failure is
/// logged, while the other files keep their counts, so that the input is always built, once per run for both
/// metrics, and its counts are then a lower bound. Then it is only queried, inside the read action of a computation.
/// Not thread-safe.
final class KotlinWhenSubjects {

    private static final Logger LOG = Logger.getInstance(KotlinWhenSubjects.class);

    /// The counts of the run, shared by the metrics that declare it.
    static final RunInput<KotlinWhenSubjects> INPUT = RunInput.of("KotlinWhenSubjects", KotlinWhenSubjects::build);

    // by the Kotlin class or the Java class
    private final Map<PsiElement, Integer> whens = new HashMap<>();

    private KotlinWhenSubjects() {
    }

    /// The `when` expressions of the run over the class: a Kotlin `KtClassOrObject` or a Java `PsiClass`.
    int whensOver(@NotNull PsiElement aClass) {
        return whens.getOrDefault(aClass, 0);
    }

    /// Whether the class is one of those the metric gives a value: a sealed class or interface or an enum class,
    /// Kotlin (`KtClass`) or Java (`PsiClass`).
    static boolean isSealedOrEnum(@NotNull PsiElement aClass) {
        if (aClass instanceof KtClass kotlin) {
            return kotlin.isEnum() || kotlin.hasModifier(KtTokens.SEALED_KEYWORD);
        }
        return aClass instanceof PsiClass java && (java.isEnum() || java.hasModifierProperty(PsiModifier.SEALED));
    }

    private static KotlinWhenSubjects build(RunContext context) {
        final KotlinWhenSubjects subjects = new KotlinWhenSubjects();
        final Project project = context.getProject();
        final PsiManager psiManager = PsiManager.getInstance(project);
        final ProgressIndicator indicator = ProgressManager.getInstance().getProgressIndicator();
        int failures = 0;
        for (final VirtualFile virtualFile : context.getTraversedFiles()) {
            ProgressManager.checkCanceled();
            // by the type of the file, before any read action: a project without Kotlin pays nothing
            if (virtualFile.getFileType() == KotlinFileType.INSTANCE) {
                if (indicator != null) {
                    indicator.setText(MetroBundle.message("finding.when.expressions.progress.string",
                            virtualFile.getName()));
                }
                final FileSubjects file = SmartReadAction.compute(project,
                        () -> fileSubjects(virtualFile.isValid() ? psiManager.findFile(virtualFile) : null));
                if (file.failure() != null) {
                    logFailure(virtualFile, file.failure(), ++failures);
                }
                for (final PsiElement subject : file.subjects()) {
                    subjects.whens.merge(subject, 1, Integer::sum);
                }
            }
        }
        if (failures > 1) {
            LOG.warn("Counting the when expressions over each type failed on " + failures
                    + " files; only the first failure was logged with its stack trace");
        }
        return subjects;
    }

    // What one attempt at a file found: its counted `when`, or nothing and the failure of the file
    private record FileSubjects(@NotNull List<PsiElement> subjects, @Nullable Throwable failure) {
    }

    // One attempt at a file, in its read action. The compiler can fail on one file, or overflow the stack on an
    // expression of thousands of levels in the function of a candidate: that file then counts nothing, and the others
    // keep their counts, as a file that fails in the dependency map. A cancellation, or a write that interrupts the
    // read action, is thrown on, and the attempt is made again or the run stops.
    private static FileSubjects fileSubjects(@Nullable PsiFile file) {
        try {
            return new FileSubjects(subjectsOf(file), null);
        } catch (RuntimeException | StackOverflowError e) {
            if (e instanceof ControlFlowException || e instanceof CancellationException) {
                throw e;
            }
            // a failure while the read action is being cancelled is most likely the cancellation
            ProgressManager.checkCanceled();
            return new FileSubjects(List.of(), e);
        }
    }

    // the first failure has its stack trace in the error; the rest only go to debug
    private static void logFailure(VirtualFile virtualFile, Throwable failure, int failures) {
        final String message = "Counting the when expressions over each type failed on " + virtualFile.getPath();
        if (failures == 1) {
            LOG.error(message, failure);
        } else {
            LOG.debug(message, failure);
        }
    }

    /// The class of each counted `when` of a Kotlin file that the run measures, once per `when`.
    static @NotNull List<PsiElement> subjectsOf(@Nullable PsiFile file) {
        if (!(file instanceof KtFile) || !(LanguageSupport.forFile(file) instanceof KotlinLanguageSupport)) {
            return List.of();
        }
        final List<PsiElement> found = new ArrayList<>();
        file.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtWhenExpression expression && isCandidate(expression)) {
                    final PsiElement subject = KotlinTypes.subjectClass(expression);
                    if (subject != null && isSealedOrEnum(subject) && goesThroughCases(expression, subject)) {
                        found.add(subject);
                    }
                }
                super.visitElement(element);
            }
        });
        return found;
    }

    /// Whether the tree lets the `when` go through the cases of a type: it has a subject and an entry with an `is`
    /// condition or with a condition that is a name, simple or qualified (`Loading`, `Color.RED`). Nothing is resolved.
    private static boolean isCandidate(KtWhenExpression expression) {
        if (expression.getSubjectExpression() == null && expression.getSubjectVariable() == null) {
            return false;
        }
        for (final KtWhenEntry entry : expression.getEntries()) {
            for (final KtWhenCondition condition : entry.getConditions()) {
                if (condition instanceof KtWhenConditionIsPattern || nameOf(condition) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    // Whether an entry of the `when` names a case of its subject's type: an `is` condition for a sealed type, or a
    // condition that names an object or an enum entry
    private static boolean goesThroughCases(KtWhenExpression expression, PsiElement subject) {
        final boolean sealed = !(subject instanceof KtClass kotlin ? kotlin.isEnum()
                : subject instanceof PsiClass java && java.isEnum());
        final List<KtNameReferenceExpression> names = new ArrayList<>();
        for (final KtWhenEntry entry : expression.getEntries()) {
            for (final KtWhenCondition condition : entry.getConditions()) {
                if (condition instanceof KtWhenConditionIsPattern) {
                    if (sealed) {
                        return true;
                    }
                } else {
                    final KtNameReferenceExpression name = nameOf(condition);
                    if (name != null) {
                        names.add(name);
                    }
                }
            }
        }
        for (final KtNameReferenceExpression name : names) {
            for (final PsiElement target : KotlinTargets.of(name)) {
                if (target instanceof KtEnumEntry || target instanceof PsiEnumConstant
                        || target instanceof KtObjectDeclaration object && !object.isCompanion()) {
                    return true;
                }
            }
        }
        return false;
    }

    // The name that the condition is, simple or the last of a qualified name (`Color.RED`); null for any other, such as
    // one without its expression in code being written (`when (color) { -> 1 }`)
    private static @Nullable KtNameReferenceExpression nameOf(KtWhenCondition condition) {
        if (!(condition instanceof KtWhenConditionWithExpression withExpression)
                || withExpression.getExpression() == null) {
            return null;
        }
        KtExpression value = KtPsiUtil.safeDeparenthesize(withExpression.getExpression());
        if (value instanceof KtQualifiedExpression qualified) {
            value = qualified.getSelectorExpression();
        }
        return value instanceof KtNameReferenceExpression name ? name : null;
    }
}
