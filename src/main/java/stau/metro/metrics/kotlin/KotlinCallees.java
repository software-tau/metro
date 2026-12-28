package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.analysis.api.KaSession;
import org.jetbrains.kotlin.analysis.api.resolution.KaCall;
import org.jetbrains.kotlin.analysis.api.resolution.KaCallInfo;
import org.jetbrains.kotlin.analysis.api.resolution.KaCallInfoKt;
import org.jetbrains.kotlin.analysis.api.resolution.KaCallKt;
import org.jetbrains.kotlin.analysis.api.resolution.KaCompoundArrayAccessCall;
import org.jetbrains.kotlin.analysis.api.resolution.KaFunctionCall;
import org.jetbrains.kotlin.analysis.api.session.AnalyzeKt;
import org.jetbrains.kotlin.analysis.api.symbols.KaConstructorSymbol;
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbol;
import org.jetbrains.kotlin.analysis.api.types.KaClassType;
import org.jetbrains.kotlin.idea.references.KtReference;
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;
import org.jetbrains.kotlin.psi.KtTypeAlias;

/// What the compiler knows of a call and its references do not tell. [KotlinTypes] is the only one to ask. In a class
/// of its own because the virtual machine loads some of the types it names when it links the class, as for
/// [KotlinReceivers].
final class KotlinCallees {

    private KotlinCallees() {
    }

    /// The constructor that a call written with the name of a type alias, or a reference to it (`::Alias`), calls
    /// ([KotlinTypes#aliasedConstructor]).
    static @Nullable PsiElement aliasedConstructor(@NotNull KtElement call) {
        return AnalyzeKt.analyze(call, session -> {
            final KaConstructorSymbol constructor = call instanceof KtCallableReferenceExpression reference
                    ? referredConstructor(session, reference) : createdConstructor(session, call);
            if (constructor == null) {
                return null;
            }
            final PsiElement declaration = session.getFakeOverrideOriginal(constructor).getPsi();
            if (!(declaration instanceof KtTypeAlias)) {
                return declaration;
            }
            // the constructor that the compiler gives to the alias has the parameters of that of the class
            if (!constructor.getValueParameters().isEmpty()) {
                return switch (constructor.getValueParameters().getFirst().getPsi()) {
                    case KtParameter parameter -> parameter.getOwnerFunction();
                    case PsiParameter parameter -> parameter.getDeclarationScope();
                    case null, default -> null;
                };
            }
            return constructor.getReturnType() instanceof KaClassType type
                    ? withoutParameters(type.getSymbol().getPsi()) : null;
        });
    }

    private static @Nullable KaConstructorSymbol createdConstructor(KaSession session, KtElement call) {
        final KaCallInfo info = session.resolveToCall(call);
        final KaFunctionCall<KaConstructorSymbol> created = info == null ? null
                : KaCallInfoKt.successfulConstructorCallOrNull(info);
        return created == null ? null : KaCallKt.getSymbol(created);
    }

    private static @Nullable KaConstructorSymbol referredConstructor(KaSession session,
                                                                     KtCallableReferenceExpression call) {
        for (final PsiReference reference : call.getCallableReference().getReferences()) {
            if (reference instanceof KtReference kotlin) {
                for (final KaSymbol symbol : session.resolveToSymbols(kotlin)) {
                    if (symbol instanceof KaConstructorSymbol constructor) {
                        return constructor;
                    }
                }
            }
        }
        return null;
    }

    // The constructor without parameters of the class, or the class if it does not write one
    private static @Nullable PsiElement withoutParameters(@Nullable PsiElement aClass) {
        if (aClass instanceof KtClassOrObject kotlin) {
            if (kotlin.getPrimaryConstructor() != null && kotlin.getPrimaryConstructorParameters().isEmpty()) {
                return kotlin.getPrimaryConstructor();
            }
            for (final KtSecondaryConstructor constructor : kotlin.getSecondaryConstructors()) {
                if (constructor.getValueParameters().isEmpty()) {
                    return constructor;
                }
            }
        } else if (aClass instanceof PsiClass java) {
            for (final PsiMethod constructor : java.getConstructors()) {
                if (constructor.getParameterList().isEmpty()) {
                    return constructor;
                }
            }
        }
        return aClass;
    }

    /// The function that writes the element in a compound assignment or an increment ([KotlinTypes#compoundSetter]).
    static @Nullable PsiElement compoundSetter(@NotNull KtExpression operation) {
        return AnalyzeKt.analyze(operation, session -> {
            final KaCallInfo info = session.resolveToCall(operation);
            if (info != null) {
                for (final KaCall call : KaCallInfoKt.getCalls(info)) {
                    if (call instanceof KaCompoundArrayAccessCall compound) {
                        return session.getFakeOverrideOriginal(KaCallKt.getSymbol(compound.getSetterCall())).getPsi();
                    }
                }
            }
            return null;
        });
    }
}
