package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtLambdaArgument;
import org.jetbrains.kotlin.psi.KtLambdaExpression;
import org.jetbrains.kotlin.psi.KtPsiUtil;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtValueArgument;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The tests of Kotest and Spek specs, which are lambdas passed to a DSL and not methods
/// (`docs/plans/2026-12-04-kotest-spek.md`).
///
/// A class or object is a **spec** when one of its superclasses, as Java sees them through its node
/// ([KotlinGraph#nodes]), is one of the styles of [#STYLES]; the nearest of them gives the style, so a base class of
/// the project in between does not hide it. Only the spec is resolved: the calls of the DSL are told, inside a spec, by
/// the names of the leaves of its style ([Style]), so that the counts do not depend on the scope classes of a given
/// version of Kotest.
///
/// The tests of a spec are the leaves of the DSL written in its initialization code ([KotlinRows#initializationOf]:
/// the arguments of its supertype call, its `init` blocks and its property initializers). The containers
/// (`context`, `describe`, `"name" - { }`...) are walked as any other code, so a leaf counts wherever it is written,
/// and once, also in a loop or another lambda (data-driven tests). The assertions of a spec are those of the code of
/// its leaves ([KotlinTests#assertionsIn]). Object expressions and local classes are not walked. A test creates no
/// method row: its counts are those of the class.
final class KotlinSpecs {

    /// The leaves of the DSL of a style: the names of the calls `name("...") { }` that are a test, and whether a
    /// string followed by a lambda (`"name" { }`) is one. The disabled variants, with an `x` before the name (`xtest`,
    /// `xit`, `xThen`), are tests too, as a JUnit test annotated `@Disabled` is.
    record Style(@NotNull Set<String> leaves, boolean stringLeaf) {

        boolean isLeafName(@NotNull String name) {
            return leaves.contains(name)
                    || name.length() > 1 && name.charAt(0) == 'x' && leaves.contains(name.substring(1));
        }
    }

    private static final String KOTEST = "io.kotest.core.spec.style.";

    /// The styles by the qualified name of their class: those of Kotest and Spek 2, whose specification and gherkin
    /// styles share the class. In Spek's gherkin style each step of a scenario is a test, as Spek reports it.
    static final Map<String, Style> STYLES = Map.of(
            KOTEST + "StringSpec", new Style(Set.of(), true),
            KOTEST + "FunSpec", new Style(Set.of("test"), false),
            KOTEST + "DescribeSpec", new Style(Set.of("it"), false),
            KOTEST + "BehaviorSpec", new Style(Set.of("then", "Then"), false),
            KOTEST + "ShouldSpec", new Style(Set.of("should"), false),
            KOTEST + "FreeSpec", new Style(Set.of(), true),
            KOTEST + "WordSpec", new Style(Set.of(), true),
            KOTEST + "FeatureSpec", new Style(Set.of("scenario"), false),
            KOTEST + "ExpectSpec", new Style(Set.of("expect"), false),
            "org.spekframework.spek2.Spek", new Style(Set.of("it", "test", "Given", "When", "Then", "And"), false));

    private static final String CONFIG = "config";

    /// The tests and the assertions of a spec.
    record Counts(int tests, int assertions) {
        static final Counts NONE = new Counts(0, 0);
    }

    private KotlinSpecs() {
    }

    /// The style of the class, if it is a spec: that of the nearest of its superclasses that is one of [#STYLES];
    /// `null` for any other class and for a class without a node (a local class, an object expression).
    static @Nullable Style styleOf(@NotNull KtClassOrObject aClass) {
        if (aClass.getSuperTypeListEntries().isEmpty()) {
            return null;
        }
        final PsiClass node = KotlinGraph.nodes(aClass.getContainingKtFile()).get(aClass);
        if (node == null || node.isInterface() || node.isAnnotationType() || node.isEnum()) {
            return null;
        }
        final Set<PsiClass> visited = new HashSet<>();
        visited.add(node);
        for (PsiClass current = node.getSuperClass(); current != null && visited.add(current);
             current = current.getSuperClass()) {
            final Style style = STYLES.get(current.getQualifiedName());
            if (style != null) {
                return style;
            }
        }
        return null;
    }

    /// The tests and assertions of the class if it is a spec ([#styleOf]), [Counts#NONE] otherwise.
    static @NotNull Counts of(@NotNull KtClassOrObject aClass) {
        final Style style = styleOf(aClass);
        if (style == null) {
            return Counts.NONE;
        }
        final int[] counts = {0, 0};
        for (final KtElement piece : KotlinRows.initializationOf(aClass)) {
            piece.accept(new PsiRecursiveElementWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    if (element instanceof KtClassOrObject) {
                        // a local class or an object expression: not code of the spec
                        return;
                    }
                    if (element instanceof KtCallExpression call) {
                        final KtLambdaExpression leaf = leafBody(call, style);
                        if (leaf != null) {
                            counts[0]++;
                            counts[1] += KotlinTests.assertionsIn(leaf);
                            return;
                        }
                    }
                    super.visitElement(element);
                }
            });
        }
        return new Counts(counts[0], counts[1]);
    }

    /// The lambda of the call if it is a leaf of the style: a call of a leaf name, a string followed by a lambda in
    /// a style where that is a test, or `.config(...)` on one of these heads (`test("a").config(enabled = false) { }`,
    /// `"a".config(...) { }`); the lambda is the last argument.
    private static @Nullable KtLambdaExpression leafBody(KtCallExpression call, Style style) {
        final KtLambdaExpression body = lastLambda(call);
        return body != null && isLeaf(call, style) ? body : null;
    }

    private static boolean isLeaf(KtCallExpression call, Style style) {
        return switch (call.getCalleeExpression()) {
            case KtStringTemplateExpression string -> style.stringLeaf();
            case KtSimpleNameExpression callee when CONFIG.equals(callee.getReferencedName())
                    && call.getParent() instanceof KtQualifiedExpression qualified
                    && qualified.getSelectorExpression() == call -> isLeafHead(qualified.getReceiverExpression(), style);
            case KtSimpleNameExpression callee -> style.isLeafName(callee.getReferencedName());
            case null, default -> false;
        };
    }

    // What `.config(...)` is called on: a string, or a call of a leaf name without its lambda
    private static boolean isLeafHead(KtExpression head, Style style) {
        return switch (head) {
            case KtStringTemplateExpression string -> style.stringLeaf();
            case KtCallExpression call when call.getCalleeExpression() instanceof KtSimpleNameExpression callee ->
                    style.isLeafName(callee.getReferencedName());
            default -> false;
        };
    }

    private static @Nullable KtLambdaExpression lastLambda(KtCallExpression call) {
        final List<KtLambdaArgument> lambdas = call.getLambdaArguments();
        if (!lambdas.isEmpty()) {
            return lambdas.getLast().getLambdaExpression();
        }
        final List<KtValueArgument> arguments = call.getValueArguments();
        if (arguments.isEmpty()) {
            return null;
        }
        final KtExpression last = arguments.getLast().getArgumentExpression();
        return last != null && KtPsiUtil.safeDeparenthesize(last) instanceof KtLambdaExpression lambda ? lambda : null;
    }
}
