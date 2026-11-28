package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtPrimaryConstructor;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtTypeAlias;
import stau.metro.testutil.MetricTestCase;

import java.util.List;

/// What [KotlinTargets] gives for the references and the calls of a Kotlin function that uses Kotlin and Java.
public class KotlinTargetsTest extends MetricTestCase {

    private static final String KOTLIN = """
            package p
            import q.JavaTarget
            typealias Alias = Target
            class Target(val v: Int) {
                operator fun plus(o: Target) = Target(v + o.v)
                operator fun invoke() = 1
                companion object { fun make() = Target(1) }
            }
            object Obj { operator fun invoke() = 1 }
            fun top() {}
            fun user(t: Target, j: JavaTarget, a: Alias, block: () -> Unit) {
                Target(1); t + t; t(); Target.make(); top(); j.name; JavaTarget.stat(); JavaTarget(); missing(); "text"; Obj()
            }
            """;

    private KtNamedFunction user;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.addFileToProject("q/JavaTarget.java",
                "package q; public class JavaTarget { public String getName() { return \"\"; } "
                        + "public static void stat() {} }");
        final KtFile file = (KtFile) myFixture.addFileToProject("p/K.kt", KOTLIN);
        user = PsiTreeUtil.findChildrenOfType(file, KtNamedFunction.class).stream()
                .filter(function -> "user".equals(function.getName())).findFirst().orElseThrow();
    }

    // The first element of the type with the text in the body of `user`
    private <T extends PsiElement> T inBody(Class<T> type, String text) {
        return PsiTreeUtil.findChildrenOfType(user.getBodyExpression(), type).stream()
                .filter(element -> element.getText().equals(text)).findFirst().orElseThrow();
    }

    private KtExpression calleeOf(String call) {
        return inBody(KtCallExpression.class, call).getCalleeExpression();
    }

    private static PsiElement single(List<PsiElement> targets) {
        assertEquals(targets.toString(), 1, targets.size());
        return targets.getFirst();
    }

    public void testTheNameOfAConstructorCallIsThePrimaryConstructor() {
        final PsiElement target = single(KotlinTargets.of(calleeOf("Target(1)")));
        assertTrue(target.toString(), target instanceof KtPrimaryConstructor constructor
                && "Target".equals(constructor.getContainingClassOrObject().getName()));
    }

    public void testAnOperatorIsItsFunction() {
        final PsiElement target = single(KotlinTargets.of(
                inBody(KtBinaryExpression.class, "t + t").getOperationReference()));
        assertTrue(target.toString(), target instanceof KtNamedFunction function && "plus".equals(function.getName()));
    }

    public void testTheCallOfAVariableIsItsInvoke() {
        final PsiElement target = single(KotlinTargets.of(inBody(KtCallExpression.class, "t()")));
        assertTrue(target.toString(), target instanceof KtNamedFunction function
                && "invoke".equals(function.getName()));
    }

    public void testTheClassBeforeAFunctionOfItsCompanionIsTheCompanion() {
        final PsiElement target = single(KotlinTargets.of(
                inBody(KtDotQualifiedExpression.class, "Target.make()").getReceiverExpression()));
        assertTrue(target.toString(), target instanceof KtObjectDeclaration object && object.isCompanion()
                && "Companion".equals(object.getName()));
    }

    public void testATopLevelFunction() {
        final PsiElement target = single(KotlinTargets.of(inBody(KtNameReferenceExpression.class, "top")));
        assertTrue(target.toString(), target instanceof KtNamedFunction function && "top".equals(function.getName()));
    }

    public void testTheSyntheticPropertyOfAJavaGetterIsTheGetter() {
        final PsiElement target = single(KotlinTargets.of(inBody(KtNameReferenceExpression.class, "name")));
        assertTrue(target.toString(), target instanceof PsiMethod method && "getName".equals(method.getName()));
    }

    public void testAJavaClassWithoutAConstructorIsTheClass() {
        final PsiElement target = single(KotlinTargets.of(calleeOf("JavaTarget()")));
        assertTrue(target.toString(), target instanceof PsiClass aClass
                && "q.JavaTarget".equals(aClass.getQualifiedName()));
    }

    public void testATypeAlias() {
        final PsiElement target = single(KotlinTargets.of(PsiTreeUtil.findChildOfType(
                user.getValueParameters().get(2).getTypeReference(), KtNameReferenceExpression.class)));
        assertTrue(target.toString(), target instanceof KtTypeAlias alias && "Alias".equals(alias.getName()));
    }

    public void testANameThatDoesNotResolveHasNoTargets() {
        assertEquals(List.of(), KotlinTargets.of(inBody(KtNameReferenceExpression.class, "missing")));
    }

    public void testTheReferencesOfTheTextOfAStringAreLeftOut() {
        assertEquals(List.of(), KotlinTargets.of(inBody(KtStringTemplateExpression.class, "\"text\"")));
    }

    public void testWhatAConstructorCallCalls() {
        final KtCallExpression call = inBody(KtCallExpression.class, "Target(1)");
        assertTrue(single(KotlinTargets.called(call)) instanceof KtPrimaryConstructor);
        assertTrue(KotlinTargets.createsObject(call));
    }

    public void testWhatAFunctionCallCalls() {
        final KtCallExpression call = inBody(KtCallExpression.class, "top()");
        final PsiElement target = single(KotlinTargets.called(call));
        assertTrue(target.toString(), target instanceof KtNamedFunction function && "top".equals(function.getName()));
        assertFalse(KotlinTargets.createsObject(call));
    }

    public void testWhatTheCallOfAJavaClassWithoutAConstructorCalls() {
        final KtCallExpression call = inBody(KtCallExpression.class, "JavaTarget()");
        assertTrue(single(KotlinTargets.called(call)) instanceof PsiClass);
        assertTrue(KotlinTargets.createsObject(call));
    }

    public void testTheCallOfAnObjectIsItsInvokeAndCreatesNothing() {
        final KtCallExpression call = inBody(KtCallExpression.class, "Obj()");
        final PsiElement target = single(KotlinTargets.called(call));
        assertTrue(target.toString(), target instanceof KtNamedFunction function
                && "invoke".equals(function.getName()));
        assertFalse(KotlinTargets.createsObject(call));
    }

    public void testACallThatDoesNotResolveCallsNothing() {
        final KtCallExpression call = inBody(KtCallExpression.class, "missing()");
        assertEquals(List.of(), KotlinTargets.called(call));
        assertFalse(KotlinTargets.createsObject(call));
    }
}
