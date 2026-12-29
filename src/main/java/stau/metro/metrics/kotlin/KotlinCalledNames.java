package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtCallableDeclaration;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstructor;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtTypeReference;
import stau.metro.core.ClassResponse.Called;
import stau.metro.metrics.psi.CalledNames;

import java.util.List;
import java.util.StringJoiner;

/// How the functions that some Kotlin code calls are named: `total(List<Item>)` of `shop.Cart`, and, for one that is in
/// no class, of the class of its file, as its row, or of its package if it is compiled, whose file says nothing to the
/// reader. Those of Java, as Java names them ([CalledNames]).
final class KotlinCalledNames {

    private KotlinCalledNames() {
    }

    /// @param target what is called: a declaration of Kotlin or of Java, or a function that the compiler generates
    /// @param calls  where it is called
    static @NotNull Called called(@NotNull KotlinTargets.Called target, @NotNull List<PsiElement> calls) {
        final PsiElement declaration = target.declaration();
        if (target.generated() != null) {
            final String owner = declaration instanceof KtClassOrObject aClass ? KotlinKeys.ofClass(aClass)
                    : declaration instanceof PsiMember aClass ? CalledNames.called(aClass, calls).owner() : "";
            return new Called(owner, false, target.generated() + "()", calls);
        }
        if (declaration instanceof PsiMember java) {
            return CalledNames.called(java, calls);
        }
        if (!(declaration instanceof KtDeclaration kotlin)) {
            final String name = declaration instanceof PsiNamedElement named ? named.getName() : null;
            return new Called("", true, (name == null ? "" : name) + "()", calls);
        }
        final KtClassOrObject owner = kotlin instanceof KtClassOrObject aClass ? aClass : namedClassOf(kotlin);
        if (owner != null) {
            return new Called(KotlinKeys.ofClass(owner), false, nameOf(kotlin), calls);
        }
        final KtFile file = kotlin.getContainingKtFile();
        return file.isCompiled() ? new Called(file.getPackageFqName().asString(), true, nameOf(kotlin), calls)
                : new Called(KotlinKeys.ofFileClass(file), false, nameOf(kotlin), calls);
    }

    // The class that the reader knows its code by: a local function is of the class around it, as a member of an object
    // expression is
    private static @Nullable KtClassOrObject namedClassOf(KtDeclaration declaration) {
        KtClassOrObject aClass = PsiTreeUtil.getParentOfType(declaration, KtClassOrObject.class);
        while (aClass != null && aClass.getFqName() == null) {
            aClass = PsiTreeUtil.getParentOfType(aClass, KtClassOrObject.class);
        }
        return aClass;
    }

    // `Cart(Int)` for a constructor, or for a class without one written; `String.shout()` for an extension
    private static String nameOf(KtDeclaration declaration) {
        if (declaration instanceof KtClassOrObject aClass) {
            return aClass.getName() + "()";
        }
        final KtCallableDeclaration callable = declaration instanceof KtCallableDeclaration of ? of : null;
        final String name = declaration instanceof KtConstructor<?> constructor
                ? constructor.getContainingClassOrObject().getName() : declaration.getName();
        final String receiver = callable == null || callable.getReceiverTypeReference() == null ? ""
                : typeOf(callable.getReceiverTypeReference()) + '.';
        final StringJoiner text = new StringJoiner(", ", receiver + (name == null ? "" : name) + '(', ")");
        if (callable != null) {
            for (final KtParameter parameter : callable.getValueParameters()) {
                text.add((parameter.isVarArg() ? "vararg " : "")
                        + (parameter.getTypeReference() == null ? "" : typeOf(parameter.getTypeReference())));
            }
        }
        return text.toString();
    }

    // As the keys of the methods have it; for compiled code, from its stubs, so that it is not decompiled for a name
    private static String typeOf(KtTypeReference type) {
        if (!type.getContainingKtFile().isCompiled()) {
            return KotlinKeys.typeText(type);
        }
        final String text = type.getShortTypeText();
        return text == null ? "" : text;
    }
}
