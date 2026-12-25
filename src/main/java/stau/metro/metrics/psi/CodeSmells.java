package stau.metro.metrics.psi;

import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.CommonClassNames;
import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.JavaTokenType;
import com.intellij.psi.PsiCaseLabelElementList;
import com.intellij.psi.PsiCatchSection;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiCodeBlock;
import com.intellij.psi.PsiDeconstructionPattern;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEmptyStatement;
import com.intellij.psi.PsiExpression;
import com.intellij.psi.PsiExpressionList;
import com.intellij.psi.PsiExpressionStatement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiInstanceOfExpression;
import com.intellij.psi.PsiLocalVariable;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiMethodReferenceExpression;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiNewExpression;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParenthesizedExpression;
import com.intellij.psi.PsiPattern;
import com.intellij.psi.PsiPatternVariable;
import com.intellij.psi.PsiPolyadicExpression;
import com.intellij.psi.PsiReferenceExpression;
import com.intellij.psi.PsiStatement;
import com.intellij.psi.PsiSwitchBlock;
import com.intellij.psi.PsiThrowStatement;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeCastExpression;
import com.intellij.psi.PsiTypeElement;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiTypeTestPattern;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;
import stau.metro.core.RunContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The type tests and the `catch` blocks of the code of a method or of a class, for `method.type-dispatch`,
/// `method.empty-catches`, `method.log-only-catches`, `method.rethrows-without-cause` and their class twins
/// (`docs/plans/2026-12-12-java-design-metrics.md`). The code is that of the other code counts: the method with its
/// lambdas, anonymous and local classes; the class with its methods, initializers, field initializers and its
/// anonymous and local classes, without its nested classes with a row ([OwnCodeVisitor]). The four counts are worked
/// out in one walk per method or class and run ([#ofMethod], [#ofClass]).
///
/// - **Type dispatch**: each `instanceof` (with or without a pattern) and each pattern of a `case` label, unless its
///   type is in a sealed hierarchy of the project ([#isInSealedHierarchy]) or the test is in `equals(Object)`.
/// - **Empty catch**: a `catch` block without statements: only comments or empty statements.
/// - **Log-only catch**: a `catch` block whose only statement is a call of a logging method ([#LOGGING_METHODS]) on a
///   logger ([#LOGGERS]), or of `printStackTrace` on the caught exception.
/// - **Rethrow without cause**: a `throw` of a call (`new` or a method call, without parentheses and casts) inside a
///   `catch` block that does not receive the caught exception ([#passesCause]).
///
/// @param typeDispatch         the type tests that are manual type dispatch
/// @param emptyCatches         the empty `catch` blocks
/// @param logOnlyCatches       the `catch` blocks that only log
/// @param rethrowsWithoutCause the throws of a new exception that loses the caught one
public record CodeSmells(int typeDispatch, int emptyCatches, int logOnlyCatches, int rethrowsWithoutCause) {

    /// The names of a logger, as fields or variables are usually named: the receiver of a logging call.
    public static final Set<String> LOGGERS = Set.of("LOG", "LOGGER", "log", "logger");

    /// The logging methods of SLF4J, Log4j, Commons Logging, `java.util.logging` and the IntelliJ `Logger`.
    public static final Set<String> LOGGING_METHODS = Set.of("trace", "debug", "info", "warn", "warning", "error",
            "fatal", "severe", "fine", "finer", "finest", "config", "log");

    /// The counts of the code of the method, worked out once per method and run for its four metrics and kept while
    /// its file is in progress ([CurrentFileCache]).
    public static @NotNull CodeSmells ofMethod(@NotNull PsiMethod method, @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).methodValue(method, CodeSmells.class, CodeSmells::walk);
    }

    /// The counts of the code of the class itself, worked out once per class and run for its four metrics.
    public static @NotNull CodeSmells ofClass(@NotNull PsiClass aClass, @NotNull RunContext context) {
        return context.get(CurrentFileCache.INPUT).classValue(aClass, CodeSmells.class, CodeSmells::walk);
    }

    /// Whether `method` is `equals(Object)`: an instance method of that name with one parameter of type `Object`.
    public static boolean isEquals(@NotNull PsiMethod method) {
        if (!"equals".equals(method.getName()) || method.hasModifierProperty(PsiModifier.STATIC)) {
            return false;
        }
        final PsiParameter[] parameters = method.getParameterList().getParameters();
        return parameters.length == 1 && parameters[0].getType().equalsToText(CommonClassNames.JAVA_LANG_OBJECT);
    }

    /// Whether the class is sealed and written in the project, or a subtype of one at any depth: a class or interface
    /// of the project whose declaration has the modifier `sealed` (a Kotlin sealed class too, as Java sees it). A
    /// class of a library is never one; the supertypes of a class of a library are not looked at, since a library
    /// cannot extend a class of the project.
    public static boolean isInSealedHierarchy(@NotNull PsiClass aClass) {
        final ProjectFileIndex index = ProjectFileIndex.getInstance(aClass.getProject());
        final Set<PsiClass> seen = new HashSet<>();
        final Deque<PsiClass> pending = new ArrayDeque<>();
        pending.push(aClass);
        while (!pending.isEmpty()) {
            final PsiClass each = pending.pop();
            if (!seen.add(each) || !isInProject(each, index)) {
                continue;
            }
            if (isSealed(each)) {
                return true;
            }
            for (final PsiClass superClass : each.getSupers()) {
                pending.push(superClass);
            }
        }
        return false;
    }

    // sealed in Java, or by the answer of a registered support for a class of its language that Java does not see as
    // sealed (a Kotlin sealed class)
    private static boolean isSealed(PsiClass aClass) {
        if (aClass.hasModifierProperty(PsiModifier.SEALED)) {
            return true;
        }
        for (final LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
            final Boolean answer = support.isSealed(aClass);
            if (answer != null) {
                return answer;
            }
        }
        return false;
    }

    // a class whose source is in a source root of the project; a class of a library, compiled or with its sources
    // attached, is not
    private static boolean isInProject(PsiClass aClass, ProjectFileIndex index) {
        final PsiElement source = aClass.getNavigationElement();
        final PsiFile file = source == null ? null : source.getContainingFile();
        final VirtualFile virtualFile = file == null ? null : file.getVirtualFile();
        return virtualFile != null && !ClassTraits.isCompiled(source) && index.isInSourceContent(virtualFile);
    }

    private static CodeSmells walk(PsiElement root) {
        final Walk walk = new Walk();
        // started from a method, every class inside it is anonymous or local, and the visitor enters them all
        root.accept(walk);
        return new CodeSmells(walk.typeDispatch, walk.emptyCatches, walk.logOnlyCatches, walk.rethrowsWithoutCause);
    }

    private static final class Walk extends OwnCodeVisitor {

        private final Map<PsiClass, Boolean> sealed = new HashMap<>();
        private int typeDispatch;
        private int emptyCatches;
        private int logOnlyCatches;
        private int rethrowsWithoutCause;

        @Override
        public void visitInstanceOfExpression(@NotNull PsiInstanceOfExpression expression) {
            super.visitInstanceOfExpression(expression);
            final PsiPattern pattern = expression.getPattern();
            countTest(expression, pattern != null ? typeElementOf(pattern) : expression.getCheckType());
        }

        @Override
        public void visitTypeTestPattern(@NotNull PsiTypeTestPattern pattern) {
            super.visitTypeTestPattern(pattern);
            if (isCaseLabel(pattern)) {
                countTest(pattern, pattern.getCheckType());
            }
        }

        @Override
        public void visitDeconstructionPattern(@NotNull PsiDeconstructionPattern pattern) {
            super.visitDeconstructionPattern(pattern);
            if (isCaseLabel(pattern)) {
                countTest(pattern, pattern.getTypeElement());
            }
        }

        @Override
        public void visitCatchSection(@NotNull PsiCatchSection section) {
            super.visitCatchSection(section);
            final PsiCodeBlock block = section.getCatchBlock();
            if (block == null) {
                return;
            }
            final List<PsiStatement> statements = new ArrayList<>();
            for (final PsiStatement statement : block.getStatements()) {
                if (!(statement instanceof PsiEmptyStatement)) {
                    statements.add(statement);
                }
            }
            if (statements.isEmpty()) {
                emptyCatches++;
            } else if (statements.size() == 1 && isLogging(statements.getFirst(), section.getParameter())) {
                logOnlyCatches++;
            }
        }

        @Override
        public void visitThrowStatement(@NotNull PsiThrowStatement statement) {
            super.visitThrowStatement(statement);
            final PsiExpression thrown = strip(statement.getException());
            if (!(thrown instanceof PsiNewExpression || thrown instanceof PsiMethodCallExpression)) {
                return;
            }
            final Set<PsiParameter> caught = caughtAround(statement);
            if (!caught.isEmpty() && !passesCause(thrown, caught)) {
                rethrowsWithoutCause++;
            }
        }

        // a type test counts unless it is in equals(Object) or its type is in a sealed hierarchy of the project
        private void countTest(PsiElement test, @Nullable PsiTypeElement typeElement) {
            final PsiMethod method = PsiTreeUtil.getParentOfType(test, PsiMethod.class, true, PsiClass.class);
            if (method != null && isEquals(method)) {
                return;
            }
            final PsiType type = typeElement == null ? null : typeElement.getType();
            final PsiClass tested = type instanceof PsiClassType classType ? classType.resolve() : null;
            // a type parameter is tested as written, whatever its bounds
            if (tested == null || tested instanceof PsiTypeParameter
                    || !sealed.computeIfAbsent(tested, CodeSmells::isInSealedHierarchy)) {
                typeDispatch++;
            }
        }
    }

    // the type that a pattern tests, for an instanceof with a pattern
    private static @Nullable PsiTypeElement typeElementOf(PsiPattern pattern) {
        return switch (pattern) {
            case PsiTypeTestPattern test -> test.getCheckType();
            case PsiDeconstructionPattern deconstruction -> deconstruction.getTypeElement();
            default -> null;
        };
    }

    // a pattern of a case label (its guard, `when`, is a part of the label apart); not one nested in a record pattern
    // or in an instanceof
    private static boolean isCaseLabel(PsiPattern pattern) {
        return pattern.getParent() instanceof PsiCaseLabelElementList;
    }

    // a call of a logging method on a logger, or of printStackTrace on the caught exception
    private static boolean isLogging(PsiStatement statement, @Nullable PsiParameter caught) {
        if (!(statement instanceof PsiExpressionStatement expression)
                || !(strip(expression.getExpression()) instanceof PsiMethodCallExpression call)) {
            return false;
        }
        final String name = call.getMethodExpression().getReferenceName();
        final PsiExpression qualifier = strip(call.getMethodExpression().getQualifierExpression());
        if (!(qualifier instanceof PsiReferenceExpression receiver)) {
            return false;
        }
        if ("printStackTrace".equals(name)) {
            return caught != null && receiver.isReferenceTo(caught);
        }
        return LOGGING_METHODS.contains(name) && LOGGERS.contains(receiver.getReferenceName());
    }

    // the parameters of the catch blocks that hold the throw, up to the class, method or local class around it
    private static Set<PsiParameter> caughtAround(PsiThrowStatement statement) {
        final Set<PsiParameter> caught = new HashSet<>();
        for (PsiElement element = statement.getParent(); element != null; element = element.getParent()) {
            if (element instanceof PsiClass || element instanceof PsiMethod || element instanceof PsiFile) {
                break;
            }
            if (element instanceof PsiCodeBlock && element.getParent() instanceof PsiCatchSection section
                    && section.getParameter() != null) {
                caught.add(section.getParameter());
            }
        }
        return caught;
    }

    /// Whether the thrown call receives a caught exception: a name in it, at any depth, is the parameter of a catch
    /// block around it, a local variable initialized with such a name (not followed through a reassignment) or the
    /// variable of a pattern whose operand or switch selector has such a name, and it does not stand only for the
    /// message of the exception ([#onlyMessage]). `e`, `e.getCause()`, `e.getCause() != null ? e.getCause() : e`
    /// and `wrap(e)` pass it; `e.getMessage()`, `"failed: " + e` and `String.valueOf(e)` do not.
    private static boolean passesCause(PsiExpression thrown, Set<PsiParameter> caught) {
        return refersToCaught(thrown, caught, true);
    }

    // Whether a name in the expression, not one that stands only for a message, is a caught exception, or, if the
    // expression is the thrown call, a local variable initialized with one
    private static boolean refersToCaught(PsiExpression expression, Set<PsiParameter> caught, boolean thrown) {
        final boolean[] refers = {false};
        expression.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitReferenceExpression(@NotNull PsiReferenceExpression reference) {
                if (reference.getQualifierExpression() == null && !(reference instanceof PsiMethodReferenceExpression)
                        && isCaughtOrLocalOf(reference.resolve(), caught, thrown)
                        && !onlyMessage(reference, expression, thrown)) {
                    refers[0] = true;
                    stopWalking();
                    return;
                }
                super.visitReferenceExpression(reference);
            }
        });
        return refers[0];
    }

    private static boolean isCaughtOrLocalOf(@Nullable PsiElement target, Set<PsiParameter> caught,
                                             boolean throughLocals) {
        if (target instanceof PsiParameter parameter && caught.contains(parameter)) {
            return true;
        }
        if (!throughLocals) {
            return false;
        }
        if (target instanceof PsiPatternVariable pattern) {
            // the variable of a pattern of an instanceof, or of a case label, whose operand is the exception
            final PsiExpression operand = switch (PsiTreeUtil.getParentOfType(pattern, PsiInstanceOfExpression.class,
                    PsiSwitchBlock.class)) {
                case PsiInstanceOfExpression test -> test.getOperand();
                case PsiSwitchBlock block -> block.getExpression();
                case null, default -> null;
            };
            return operand != null && refersToCaught(operand, caught, false);
        }
        return target instanceof PsiLocalVariable local && local.getInitializer() != null
                && refersToCaught(local.getInitializer(), caught, false);
    }

    /// Whether the name of an exception stands only for its message: it, or an expression around it up to `root`
    /// (`wrap(e)`), is the qualifier of `getMessage()`, `getLocalizedMessage()` or `toString()` or an operand of `+`
    /// (string concatenation), or it is inside an argument of a method named `valueOf`, `format` or `formatted` on any
    /// receiver that does not give an exception (`new X(Errors.format(e))` passes the cause). `root` is one of them too
    /// (`String text = String.valueOf(e)`) unless it is the thrown call.
    private static boolean onlyMessage(PsiReferenceExpression reference, PsiExpression root, boolean rootIsThrown) {
        for (PsiElement element = reference; element != null && element != root; element = element.getParent()) {
            if (isMadeText(element, rootIsThrown ? root : null)) {
                return true;
            }
        }
        return false;
    }

    // Whether the parent of the element takes the message of it, concatenates it or, if it is the arguments of a call
    // but the thrown one, makes text of them
    private static boolean isMadeText(PsiElement element, @Nullable PsiExpression thrown) {
        final PsiElement parent = element.getParent();
        if (element instanceof PsiExpressionList) {
            return parent instanceof PsiMethodCallExpression call && call != thrown
                    && FORMATTERS.contains(call.getMethodExpression().getReferenceName())
                    && !InheritanceUtil.isInheritor(call.getType(), CommonClassNames.JAVA_LANG_THROWABLE);
        }
        return parent instanceof PsiReferenceExpression method && method.getQualifierExpression() == element
                && method.getParent() instanceof PsiMethodCallExpression && MESSAGES.contains(method.getReferenceName())
                || parent instanceof PsiPolyadicExpression sum && sum.getOperationTokenType() == JavaTokenType.PLUS;
    }

    // The methods that give the message of an exception, and those that make text of their arguments
    private static final Set<String> MESSAGES = Set.of("getMessage", "getLocalizedMessage", "toString");
    private static final Set<String> FORMATTERS = Set.of("valueOf", "format", "formatted");

    // the expression without parentheses and casts
    private static @Nullable PsiExpression strip(@Nullable PsiExpression expression) {
        PsiExpression stripped = expression;
        while (true) {
            if (stripped instanceof PsiParenthesizedExpression parenthesized) {
                stripped = parenthesized.getExpression();
            } else if (stripped instanceof PsiTypeCastExpression cast) {
                stripped = cast.getOperand();
            } else {
                return stripped;
            }
        }
    }
}
