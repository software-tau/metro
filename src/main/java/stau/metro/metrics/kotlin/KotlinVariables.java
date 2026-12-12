package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.kdoc.psi.api.KDoc;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry;
import org.jetbrains.kotlin.psi.KtFunctionLiteral;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtValueArgumentName;
import stau.metro.metrics.psi.ForeignData;

import java.util.HashSet;
import java.util.Set;

/// `method.noav` of the Kotlin rows, the twin of `NumAccessedVariablesCalculator`: the distinct variables that the
/// code of a method row ([KotlinCode]) names, lambdas, local functions and object expressions included. Resolves
/// every name with [KotlinTargets]; the walk uses no recursion.
///
/// A variable is a parameter (of a function, a lambda, a `catch`, a `for` loop or a primary constructor), the
/// implicit `it` of a lambda (which resolves to the lambda), a local `val` or `var`, an entry of a destructuring
/// declaration, or an attribute by the rules of `method.atfd` ([KotlinForeignData#isKotlinAttribute], and a field
/// or an accessor of one for Java), own or foreign ([KotlinForeignData#placeOf]): not one of the standard library
/// that is not own. A `const val`, a Java constant and a computed property are not variables. The name of a named
/// argument and what is inside a type, an annotation or KDoc are never uses.
///
/// Without the classes that Java sees (a script, a file of another platform) no attribute is own, but the foreign
/// ones and those of the code measured count all the same, so the metric has a value for every row.
final class KotlinVariables {

    private KotlinVariables() {
    }

    /// `method.noav`: the number of distinct variables that the code of the method row names.
    static int accessed(@NotNull KtDeclaration method) {
        final KotlinCode code = KotlinCode.of(method);
        final PsiClass measured = KotlinForeignData.measuredClassOf(method);
        final Set<PsiElement> variables = new HashSet<>();
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element) || element instanceof KtTypeReference || element instanceof KtAnnotationEntry
                        || element instanceof KDoc || element instanceof KtValueArgumentName) {
                    return;
                }
                if (element instanceof KtNameReferenceExpression name) {
                    for (final PsiElement target : KotlinTargets.of(name)) {
                        final PsiElement variable = variableOf(target, name, measured);
                        if (variable != null) {
                            variables.add(variable);
                        }
                    }
                }
                super.visitElement(element);
            }
        });
        return variables.size();
    }

    // What stands for the variable that the target of the name is, if it is one; `null` otherwise
    private static @Nullable PsiElement variableOf(PsiElement target, KtNameReferenceExpression name,
                                                   @Nullable PsiClass measured) {
        return switch (target) {
            case KtParameter parameter -> parameter;
            case KtProperty property when property.isLocal() -> property;
            case KtProperty property -> KotlinForeignData.isKotlinAttribute(property)
                    && isOfTheDesign(KotlinForeignData.placeOf(property, measured)) ? property : null;
            case KtDestructuringDeclarationEntry entry -> entry;
            case KtFunctionLiteral lambda -> "it".equals(name.getReferencedName()) ? lambda : null;
            case PsiField field -> javaAttribute(field, measured);
            case PsiMethod method -> javaAttribute(method, measured);
            default -> null;
        };
    }

    // The key of the attribute of Java that the target is, if it is one and not of the standard library
    private static @Nullable PsiElement javaAttribute(PsiElement target, @Nullable PsiClass measured) {
        final ForeignData.Attribute attribute = ForeignData.attributeOf(target);
        return attribute != null && isOfTheDesign(KotlinForeignData.placeOf(attribute.owner(), measured))
                ? attribute.key() : null;
    }

    private static boolean isOfTheDesign(KotlinForeignData.Place place) {
        return place.kind() != KotlinForeignData.Place.Kind.NEITHER;
    }
}
