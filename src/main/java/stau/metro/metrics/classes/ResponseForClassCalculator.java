package stau.metro.metrics.classes;

import com.intellij.lang.java.JavaLanguage;
import com.intellij.psi.*;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.ClassMeasure;
import stau.metro.core.Measurement;
import stau.metro.core.RunContext;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.ClassTraits;
import stau.metro.metrics.psi.ForeignData;
import stau.metro.metrics.psi.JavaWalkingVisitor;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/// The methods written in the class plus the distinct methods its own code calls (not that of nested, anonymous or
/// local classes; the arguments of the constructor of an anonymous class are code of the class). The overloads that
/// Java sees of one Kotlin function (`@JvmOverloads`) are one method, as they have one row.
class ResponseForClassCalculator implements ClassMeasure {

    @Override
    public void measure(@NotNull PsiClass aClass, @NotNull RunContext context, @NotNull Measurement out) {
        if (!ClassTraits.isMeasuredClass(aClass)) {
            return;
        }
        final Set<Object> response = new HashSet<>(Arrays.asList(ClassMembers.declaredMethods(aClass)));
        aClass.accept(new Visitor(aClass, response));
        out.value(response.size());
    }

    private static class Visitor extends JavaWalkingVisitor {

        private final PsiClass root;
        private final Set<Object> response;

        Visitor(final PsiClass root, final Set<Object> response) {
            this.root = root;
            this.response = response;
        }

        @Override
        public void visitClass(@NotNull PsiClass aClass) {
            if (aClass == root || aClass instanceof PsiAnonymousClass) {
                super.visitClass(aClass);
            }
        }

        // the members of an anonymous class, which is entered for the arguments of its constructor, are left out

        @Override
        public void visitField(@NotNull PsiField field) {
            if (!(field.getParent() instanceof PsiAnonymousClass)) {
                super.visitField(field);
            }
        }

        @Override
        public void visitMethod(@NotNull PsiMethod method) {
            if (!(method.getParent() instanceof PsiAnonymousClass)) {
                super.visitMethod(method);
            }
        }

        @Override
        public void visitClassInitializer(@NotNull PsiClassInitializer initializer) {
            if (!(initializer.getParent() instanceof PsiAnonymousClass)) {
                super.visitClassInitializer(initializer);
            }
        }

        @Override
        public void visitMethodCallExpression(@NotNull PsiMethodCallExpression expression) {
            super.visitMethodCallExpression(expression);
            final PsiMethod method = expression.resolveMethod();
            if (method != null) {
                addCalled(method);
            }
        }

        /// An explicit constructor is the method called; a class with no constructor at all is called through itself (its
        /// implicit constructor; a call that matches none of several constructors counts nothing), also when the
        /// expression has a class body, unless it names an interface.
        @Override
        public void visitNewExpression(@NotNull PsiNewExpression expression) {
            super.visitNewExpression(expression);
            if (expression.isArrayCreation()) {
                return; // an array has no constructor, and its element type is not created
            }
            final PsiMethod constructor = expression.resolveConstructor();
            if (constructor != null) {
                addCalled(constructor);
                return;
            }
            final PsiJavaCodeReferenceElement reference = expression.getClassReference();
            if (reference != null && reference.resolve() instanceof PsiClass created && !created.isInterface()
                    && created.getConstructors().length == 0) {
                response.add(created);
            }
        }

        private void addCalled(PsiMethod method) {
            response.add(method.getLanguage().isKindOf(JavaLanguage.INSTANCE) ? method
                    : ForeignData.operationKey(method));
        }
    }
}
