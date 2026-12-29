package stau.metro.metrics.dependency;

import com.intellij.psi.*;
import com.intellij.psi.util.PsiUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.JavaWalkingVisitor;

import java.util.ArrayDeque;
import java.util.Deque;

/// Collects the classes of a Java file and the classes they depend on into a [DependencyMap].
///
/// The dependents are the classes with a qualified name, those that have a row ([ClassTraits#isUnnamed]): what an
/// anonymous or a local class uses counts for the class that holds it, and so does what a class declared inside one
/// of them uses, since it has no row either. A class depends on every other source class that its code names or uses:
///
/// - the types it declares: supertypes, the types of its fields, parameters, local and pattern variables, the return
///   types and the exceptions thrown by its methods, the bounds of its type parameters, the explicit type arguments
///   of a call or a method reference (`Range.<Cut<C>>all()`), each with its type arguments and array components,
///   every alternative of a multi-catch and every bound of an intersection;
/// - the classes its code uses: of a `new`, of the method a call or a method reference resolves to, of the field a
///   reference resolves to, of a class literal, an `instanceof`, a cast, an annotation or a record pattern, of the
///   qualifier of `Outer.this` or `Outer.super`, and the functional interface of a lambda or a method reference.
///
/// Compiled classes, type parameters, anonymous and local classes, the classes inside them, the class of arrays (that
/// of `array.length`, `array.clone()` and `int[]::new`) and the class itself are no dependencies
/// ([DependencyMap#addUse]). Imports and documentation comments name classes without using them, and add nothing.
///
/// One collector visits one file (or element); it runs inside the read action of the build of the map. The walk is a
/// [JavaWalkingVisitor], so a deep tree (a chain of thousands of calls) does not overflow the stack.
final class DependencyCollector extends JavaWalkingVisitor {

    private final DependencyMap map;
    // The dependent classes being visited, innermost first; the first is the dependent of what is found
    private final Deque<PsiClass> namedClasses = new ArrayDeque<>();

    DependencyCollector(DependencyMap map) {
        this.map = map;
    }

    @Override
    public void visitClass(@NotNull PsiClass aClass) {
        if (aClass instanceof PsiTypeParameter typeParameter) {
            addReferences(typeParameter.getExtendsList());
            super.visitClass(aClass);
            return;
        }
        if (aClass instanceof PsiAnonymousClass anonymousClass) {
            addType(anonymousClass.getBaseClassType(), anonymousClass.getBaseClassReference());
            super.visitClass(aClass);
            return;
        }
        // the class is the dependent until the walk leaves it (elementFinished)
        if (!ClassTraits.isUnnamed(aClass)) {
            map.addNamedClass(aClass);
            namedClasses.push(aClass);
        }
        addReferences(aClass.getExtendsList());
        addReferences(aClass.getImplementsList());
        addReferences(aClass.getPermitsList());
        super.visitClass(aClass);
    }

    @Override
    protected void elementFinished(@NotNull PsiElement element) {
        if (element == namedClasses.peek()) {
            namedClasses.pop();
        }
    }

    @Override
    public void visitMethodCallExpression(@NotNull PsiMethodCallExpression expression) {
        addMemberClass(expression.resolveMethod(), expression.getMethodExpression());
        super.visitMethodCallExpression(expression);
    }

    @Override
    public void visitReferenceExpression(@NotNull PsiReferenceExpression expression) {
        addTypes(expression.getTypeParameters(), expression);
        // the method of a call was resolved with the call
        if (!(expression.getParent() instanceof PsiMethodCallExpression call
                && call.getMethodExpression() == expression)) {
            switch (expression.resolve()) {
                case PsiClass aClass -> addClass(aClass, expression);
                case PsiField field -> addMemberClass(field, expression);
                case null, default -> {
                }
            }
        }
        super.visitReferenceExpression(expression);
    }

    // the type arguments of a qualifier (`Outer<Item>.Inner`), which the type that the reference names does not have
    @Override
    public void visitReferenceElement(@NotNull PsiJavaCodeReferenceElement reference) {
        if (reference.getParent() instanceof PsiJavaCodeReferenceElement) {
            addTypes(reference.getTypeParameters(), reference);
        }
        super.visitReferenceElement(reference);
    }

    @Override
    public void visitThisExpression(@NotNull PsiThisExpression expression) {
        addQualifier(expression);
        super.visitThisExpression(expression);
    }

    @Override
    public void visitSuperExpression(@NotNull PsiSuperExpression expression) {
        addQualifier(expression);
        super.visitSuperExpression(expression);
    }

    // `Outer.this` and `Outer.super` name a class
    private void addQualifier(PsiQualifiedExpression expression) {
        if (expression.getQualifier() != null && expression.getQualifier().resolve() instanceof PsiClass aClass) {
            addClass(aClass, expression);
        }
    }

    @Override
    public void visitMethod(@NotNull PsiMethod method) {
        addTypeElement(method.getReturnTypeElement());
        addReferences(method.getThrowsList());
        super.visitMethod(method);
    }

    @Override
    public void visitNewExpression(@NotNull PsiNewExpression expression) {
        // the class of an anonymous class is visited with it
        if (expression.getAnonymousClass() == null) {
            addType(expression.getType(), expression);
        }
        super.visitNewExpression(expression);
    }

    @Override
    public void visitVariable(@NotNull PsiVariable variable) {
        addTypeElement(variable.getTypeElement());
        super.visitVariable(variable);
    }

    @Override
    public void visitClassObjectAccessExpression(@NotNull PsiClassObjectAccessExpression exp) {
        addTypeElement(exp.getOperand());
        super.visitClassObjectAccessExpression(exp);
    }

    @Override
    public void visitInstanceOfExpression(@NotNull PsiInstanceOfExpression exp) {
        // a pattern adds its type with its variable or as a record pattern
        addTypeElement(exp.getCheckType());
        super.visitInstanceOfExpression(exp);
    }

    @Override
    public void visitTypeCastExpression(@NotNull PsiTypeCastExpression exp) {
        addTypeElement(exp.getCastType());
        super.visitTypeCastExpression(exp);
    }

    @Override
    public void visitAnnotation(@NotNull PsiAnnotation annotation) {
        final PsiJavaCodeReferenceElement reference = annotation.getNameReferenceElement();
        if (reference != null && reference.resolve() instanceof PsiClass annotationType) {
            addClass(annotationType, annotation);
        }
        super.visitAnnotation(annotation);
    }

    @Override
    public void visitDeconstructionPattern(@NotNull PsiDeconstructionPattern pattern) {
        addTypeElement(pattern.getTypeElement());
        super.visitDeconstructionPattern(pattern);
    }

    @Override
    public void visitMethodReferenceExpression(@NotNull PsiMethodReferenceExpression expression) {
        addType(expression.getFunctionalInterfaceType(), expression);
        // the type of `Item[]::new` and of `List<Item>::new`; a class that the qualifier only names is a reference
        addTypeElement(expression.getQualifierType());
        // `int[]::new` resolves to the class of arrays itself, and the platform makes up a class around it too
        if (expression.resolve() instanceof PsiMember member && !PsiUtil.isArrayClass(member)) {
            addMemberClass(member, expression);
        }
        super.visitMethodReferenceExpression(expression);
    }

    @Override
    public void visitLambdaExpression(@NotNull PsiLambdaExpression expression) {
        addType(expression.getFunctionalInterfaceType(), expression);
        super.visitLambdaExpression(expression);
    }

    private void addMemberClass(PsiMember member, PsiElement place) {
        if (member != null) {
            addClass(member.getContainingClass(), place);
        }
    }

    private void addTypeElement(PsiTypeElement typeElement) {
        // an inferred type (var, an implicit lambda parameter) is named nowhere in the code
        if (typeElement != null && !typeElement.isInferredType()) {
            addType(typeElement.getType(), typeElement);
        }
    }

    // The types that an extends, implements, permits or throws names, each where it is named
    private void addReferences(PsiReferenceList list) {
        if (list == null) {
            return;
        }
        final PsiClassType[] types = list.getReferencedTypes();
        final PsiJavaCodeReferenceElement[] references = list.getReferenceElements();
        for (int i = 0; i < types.length; i++) {
            addType(types[i], i < references.length ? references[i] : list);
        }
    }

    private void addTypes(PsiType[] types, PsiElement place) {
        for (final PsiType type : types) {
            addType(type, place);
        }
    }

    // The classes of the type: with its type arguments and array components, every alternative of a disjunction,
    // every bound of an intersection or a wildcard
    private void addType(PsiType type, PsiElement place) {
        switch (type) {
            case PsiArrayType arrayType -> addType(arrayType.getDeepComponentType(), place);
            case PsiDisjunctionType disjunction ->
                    disjunction.getDisjunctions().forEach(alternative -> addType(alternative, place));
            case PsiIntersectionType intersection -> addTypes(intersection.getConjuncts(), place);
            case PsiWildcardType wildcard -> addType(wildcard.getBound(), place);
            case PsiClassType classType -> {
                addClass(classType.resolve(), place);
                addTypes(classType.getParameters(), place);
            }
            case null, default -> {
            }
        }
    }

    private void addClass(PsiClass dependency, PsiElement place) {
        final PsiClass dependent = namedClasses.peek();
        if (dependent != null && dependency != null) {
            map.addUse(dependent, dependency, place);
        }
    }
}
