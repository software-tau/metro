package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtObjectLiteralExpression;
import org.jetbrains.kotlin.psi.KtPrimaryConstructor;
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry;
import org.jetbrains.kotlin.psi.KtSuperTypeListEntry;
import stau.metro.core.ClassResponse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/// What is written as a call in Kotlin code, by the table "Qué es una llamada" of the design. [#isCall] and
/// [#inMethod] read the tree only; [#messagesOf] and [#responseOf] resolve through [KotlinTargets]. The walks use no
/// recursion.
final class KotlinCalls {

    private KotlinCalls() {
    }

    /// Whether the element is a call: a `KtCallExpression`; a binary expression whose operation is a named infix
    /// function; a `this(...)` or `super(...)` written in a secondary constructor (not the implicit one); or the
    /// supertype constructor call of a class header that has arguments. Never one inside an annotation, nor the
    /// arguments of an enum entry (`A(1)`), which in Java is an enum constant and neither a call nor a `new`.
    static boolean isCall(@NotNull PsiElement element) {
        final boolean call = switch (element) {
            case KtCallExpression ignored -> true;
            case KtBinaryExpression binary -> binary.getOperationToken() == KtTokens.IDENTIFIER;
            case KtConstructorDelegationCall delegation -> !delegation.isImplicit();
            case KtSuperTypeCallEntry entry -> !entry.getValueArguments().isEmpty() && !isOfEnumEntry(entry);
            default -> false;
        };
        return call && PsiTreeUtil.getParentOfType(element, KtAnnotationEntry.class) == null;
    }

    /// `method.method-calls`: the calls of the code of the method row ([KotlinCode]), lambdas, local functions and
    /// object expressions included; an object expression is one call and its supertype constructor call is not
    /// another.
    static int inMethod(@NotNull KtDeclaration method) {
        final int[] count = {0};
        final KotlinCode code = KotlinCode.of(method);
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element)) {
                    return;
                }
                if (element instanceof KtObjectLiteralExpression) {
                    count[0]++;
                } else if (isCall(element) && !isOfObjectExpression(element)) {
                    count[0]++;
                }
                super.visitElement(element);
            }
        });
        return count[0];
    }

    /// `class.mpc`: the calls of the code of the class that do not create an object. The code is that of "Código
    /// de cada clase" of the design: with its local classes, object expressions and enum entries, without its
    /// nested classes with a row. `this(...)`, `super(...)` and a supertype call with arguments count.
    ///
    /// As `MessagePassingCouplingClassCalculator` does for Java, which counts the method calls and not the `new`: a
    /// call expression whose name is a constructor or a class does not count, one that does not resolve does (Java
    /// counts every call written). An object expression is a `new` and does not count, nor its supertype call.
    static int messagesOf(@NotNull KtClassOrObject aClass) {
        return messagesOf(aClass, Set.copyOf(KotlinRows.innerClassesWithRow(aClass)), KotlinTargets::createsObject);
    }

    /// `class.mpc` of the file class row ([KotlinRows#hasFileClassRow]): the calls of its code, the top-level functions
    /// and properties, by the rules of [#messagesOf(KtClassOrObject)]: with the local classes and object expressions
    /// of that code, without the classes of the file. In a function whose names the compiler cannot resolve
    /// ([KotlinQuestions]) every call counts, as one that does not resolve, so that the classes of the file, which
    /// share the metric with this row, keep their values.
    static int messagesOf(@NotNull KtFile file) {
        int messages = 0;
        for (final KtDeclaration code : KotlinRows.topLevelCode(file)) {
            final KotlinQuestions compiler = new KotlinQuestions(code);
            messages += messagesOf(code, Set.of(), call -> compiler.ask(() -> KotlinTargets.createsObject(call), false));
        }
        return messages;
    }

    // The calls of the code that do not create an object, without those of the nested classes
    private static int messagesOf(PsiElement code, Set<KtClassOrObject> nested, Predicate<PsiElement> createsObject) {
        final int[] count = {0};
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtClassOrObject inner && nested.contains(inner)) {
                    return;
                }
                if (isCall(element) && !isOfObjectExpression(element)
                        && !(element instanceof KtCallExpression && createsObject.test(element))) {
                    count[0]++;
                }
                super.visitElement(element);
            }
        });
        return count[0];
    }

    /// `class.rfc`: the method rows that the class declares ([KotlinRows#declaredMethodsOf]), its `<init>` row taken
    /// as its primary constructor if written and as the class otherwise, and the distinct targets
    /// ([KotlinTargets#called]) of the calls of its own code: not that of its local classes, object expressions,
    /// enum entry bodies or nested classes; that of its lambdas, local functions and enum entry arguments, yes.
    ///
    /// As `ResponseForClassCalculator` does for Java, which enters the class itself only: any target that resolves
    /// counts, also one of a library; a call that does not resolve adds nothing; the call of a class without a
    /// written constructor adds the class. An object expression is the `new A(1) { }` of Java: the supertype call of
    /// its header adds the constructor of its base, or the base if it has no written constructor, with arguments or
    /// not; an interface it implements (no call) adds nothing. An interface is never in the response: a SAM
    /// constructor (`Runnable { }`) is a call, but it adds nothing, as a lambda of Java.
    static int responseOf(@NotNull KtClassOrObject aClass) {
        return targetsOf(aClass).size();
    }

    private static Map<Object, List<PsiElement>> targetsOf(KtClassOrObject aClass) {
        final Map<Object, List<PsiElement>> response = new LinkedHashMap<>();
        for (final KtDeclaration method : KotlinRows.declaredMethodsOf(aClass)) {
            response.put(targetOf(method), new ArrayList<>());
        }
        addResponse(response, aClass, aClass);
        return response;
    }

    // What a call of the method resolves to, so that it is not counted twice
    private static PsiElement targetOf(KtDeclaration method) {
        final KtPrimaryConstructor primary = method instanceof KtClassOrObject aClass && KotlinRows.isInitRow(method)
                ? aClass.getPrimaryConstructor() : null;
        return primary != null ? primary : method;
    }

    /// `class.rfc` of the file class row ([KotlinRows#hasFileClassRow]): its method rows
    /// ([KotlinRows#declaredFileClassMethodsOf]) and the distinct targets of the calls of its code, the top-level
    /// functions and properties, by the rules of [#responseOf(KtClassOrObject)]: not the code of the classes of the
    /// file, nor that of the local classes and object expressions of the top-level code.
    static int responseOf(@NotNull KtFile file) {
        return targetsOf(file).size();
    }

    private static Map<Object, List<PsiElement>> targetsOf(KtFile file) {
        final Map<Object, List<PsiElement>> response = new LinkedHashMap<>();
        KotlinRows.declaredFileClassMethodsOf(file).forEach(method -> response.put(method, new ArrayList<>()));
        for (final KtDeclaration code : KotlinRows.topLevelCode(file)) {
            addResponse(response, code, null);
        }
        return response;
    }

    /// What `class.rfc` counts for the declaration of a class row, or for the file for its file class row
    /// ([#responseOf]), by the same walk.
    static @NotNull ClassResponse response(@NotNull KtElement row) {
        final List<KtDeclaration> declared = row instanceof KtClassOrObject aClass
                ? KotlinRows.declaredMethodsOf(aClass) : KotlinRows.declaredFileClassMethodsOf((KtFile) row);
        final Map<Object, List<PsiElement>> response = row instanceof KtClassOrObject aClass
                ? targetsOf(aClass) : targetsOf((KtFile) row);
        declared.forEach(method -> response.remove(targetOf(method)));
        return new ClassResponse(List.copyOf(declared), response.entrySet().stream()
                .map(entry -> KotlinCalledNames.called(entry.getKey() instanceof KotlinTargets.Called generated
                        ? generated : new KotlinTargets.Called((PsiElement) entry.getKey(), null), entry.getValue()))
                .toList());
    }

    // Adds the targets of the calls of the code to the response, each one with its calls; `aClass`, the class whose
    // code it is, if any, is walked and its enum entries' arguments too, but no other class
    private static void addResponse(Map<Object, List<PsiElement>> response, PsiElement code,
                                    @Nullable KtClassOrObject aClass) {
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtObjectLiteralExpression object) {
                    // the `new A(1) { }` of Java: only the supertype call of its header, with arguments or not, and
                    // the calls in those arguments and in what it delegates to
                    for (final KtSuperTypeListEntry entry : object.getObjectDeclaration().getSuperTypeListEntries()) {
                        if (entry instanceof KtSuperTypeCallEntry call) {
                            addTargets(response, call);
                        }
                        for (final PsiElement part : entry.getChildren()) {
                            addResponse(response, part, null);
                        }
                    }
                    return;
                }
                if (element instanceof KtClassBody && element.getParent() instanceof KtEnumEntry entry
                        && entry != aClass) {
                    return;   // the body of an enum entry is not code of the enum; its arguments are, as in Java
                }
                if (element != aClass && element instanceof KtClassOrObject && !(element instanceof KtEnumEntry)) {
                    return;
                }
                if (isCall(element)) {
                    addTargets(response, element);
                }
                super.visitElement(element);
            }
        });
    }

    // The targets that are not an interface, as Java never adds one (that of a SAM constructor, `Runnable { }`)
    private static void addTargets(Map<Object, List<PsiElement>> response, PsiElement call) {
        for (final KotlinTargets.Called target : KotlinTargets.called(call)) {
            if (target.generated() != null) {
                response.computeIfAbsent(target, added -> new ArrayList<>()).add(call);
            } else if (!(target.declaration() instanceof PsiClass psiClass && psiClass.isInterface()
                    || target.declaration() instanceof KtClass ktClass && ktClass.isInterface())) {
                response.computeIfAbsent(target.declaration(), added -> new ArrayList<>()).add(call);
            }
        }
    }

    // The supertype call of an enum entry, under its initializer list
    private static boolean isOfEnumEntry(KtSuperTypeCallEntry call) {
        return call.getParent() != null && call.getParent().getParent() instanceof KtEnumEntry;
    }

    // The supertype call of the header of an object expression: the expression counts for it
    static boolean isOfObjectExpression(PsiElement call) {
        return call instanceof KtSuperTypeCallEntry && call.getParent() != null
                && call.getParent().getParent() != null
                && call.getParent().getParent().getParent() instanceof KtObjectLiteralExpression;
    }
}
