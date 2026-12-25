package stau.metro.metrics.kotlin;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.analysis.api.resolution.KaCall;
import org.jetbrains.kotlin.analysis.api.resolution.KaCallInfo;
import org.jetbrains.kotlin.analysis.api.resolution.KaCallInfoKt;
import org.jetbrains.kotlin.analysis.api.resolution.KaCallableMemberCall;
import org.jetbrains.kotlin.analysis.api.resolution.KaCompoundVariableAccessCall;
import org.jetbrains.kotlin.analysis.api.resolution.KaImplicitReceiverValue;
import org.jetbrains.kotlin.analysis.api.resolution.KaPartiallyAppliedSymbol;
import org.jetbrains.kotlin.analysis.api.resolution.KaReceiverValue;
import org.jetbrains.kotlin.analysis.api.resolution.KaSmartCastedReceiverValue;
import org.jetbrains.kotlin.analysis.api.session.AnalyzeKt;
import org.jetbrains.kotlin.analysis.api.symbols.KaReceiverParameterSymbol;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtTypeReference;

/// The compiler's answer to [KotlinTypes#takesTheReceiverOf], which is the only one to call it. In a class of its own
/// because the virtual machine loads some of the types it names when it links the class: if a version of the Kotlin
/// plugin lacks one, only this answer is lost, and the rest of [KotlinTypes] works.
final class KotlinReceivers {

    private KotlinReceivers() {
    }

    /// Whether the name, written without a receiver, takes the receiver of the extension whose receiver type is
    /// `extension`; `null` when the compiler does not tell ([KotlinTypes#takesTheReceiverOf]).
    static @Nullable Boolean takesTheReceiverOf(@NotNull KtNameReferenceExpression name,
                                                @NotNull KtTypeReference extension) {
        return AnalyzeKt.analyze(name, session -> {
            KaCallInfo info = session.resolveToCall(name);
            if (info == null && name.getParent() instanceof KtCallExpression call) {
                info = session.resolveToCall(call);
            }
            if (info == null) {
                return null;
            }
            Boolean takes = null;
            for (final KaCall call : KaCallInfoKt.getCalls(info)) {
                final KaCall access = call instanceof KaCompoundVariableAccessCall compound ? compound.getVariableCall()
                        : call;
                if (access instanceof KaCallableMemberCall<?, ?> member) {
                    final KaPartiallyAppliedSymbol<?, ?> applied = member.getPartiallyAppliedSymbol();
                    if (isOfTheExtension(applied.getDispatchReceiver(), extension)
                            || isOfTheExtension(applied.getExtensionReceiver(), extension)) {
                        return true;
                    }
                    takes = false;
                }
            }
            return takes;
        });
    }

    // Whether the receiver of a call is, smart cast or not, the implicit one that the extension declares
    private static boolean isOfTheExtension(@Nullable KaReceiverValue receiver, KtTypeReference extension) {
        KaReceiverValue value = receiver;
        while (value instanceof KaSmartCastedReceiverValue smartCast) {
            value = smartCast.getOriginal();
        }
        return value instanceof KaImplicitReceiverValue implicit
                && implicit.getSymbol() instanceof KaReceiverParameterSymbol parameter
                && extension.equals(parameter.getPsi());
    }
}
