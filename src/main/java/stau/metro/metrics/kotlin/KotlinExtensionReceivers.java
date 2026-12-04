package stau.metro.metrics.kotlin;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.idea.KotlinFileType;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtNullableType;
import org.jetbrains.kotlin.psi.KtTypeElement;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtUserType;
import stau.metro.core.LanguageSupport;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.run.SmartReadAction;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The extension functions of the Kotlin files of a run, counted by the class or interface their receiver type
/// resolves to: what `class.extensions-received` and `interface.extensions-received` give. An extension function is a
/// method row with a receiver type ([KotlinIdioms#isExtension]); its receiver counts if it is a class type, nullable or
/// not (`C`, `C?`, `C<T>`), that resolves to a Kotlin class or object of the sources or to a Java class. A type
/// parameter, a function type or a type alias counts for nothing.
///
/// It is built once per run as the input [#INPUT], which the metrics declare, so that the runner builds it before
/// the traversal and outside any read action: one smart-mode read action per Kotlin file that the run measures (of
/// [RunContext#getTraversedFiles], which the language support handles), which resolves the receiver of each extension
/// function of the file and nothing else. A read action may run again when a write action interrupts it, so the
/// receivers of a file are added only once its read action completes. Then it is only queried, inside the read action
/// of a computation. Not thread-safe.
final class KotlinExtensionReceivers {

    /// The receivers of the run, shared by the metrics that declare it.
    static final RunInput<KotlinExtensionReceivers> INPUT =
            RunInput.of("KotlinExtensionReceivers", KotlinExtensionReceivers::build);

    // by the Kotlin class or object, or by the Java class
    private final Map<PsiElement, Integer> extensions = new HashMap<>();

    private KotlinExtensionReceivers() {
    }

    /// The extension functions of the run whose receiver is the class: a Kotlin `KtClassOrObject` or a Java
    /// `PsiClass`.
    int extensionsOf(@NotNull PsiElement aClass) {
        return extensions.getOrDefault(aClass, 0);
    }

    private static KotlinExtensionReceivers build(RunContext context) {
        final KotlinExtensionReceivers receivers = new KotlinExtensionReceivers();
        final Project project = context.getProject();
        final PsiManager psiManager = PsiManager.getInstance(project);
        for (final VirtualFile virtualFile : context.getTraversedFiles()) {
            ProgressManager.checkCanceled();
            // by the type of the file, before any read action: a project without Kotlin pays nothing
            if (virtualFile.getFileType() == KotlinFileType.INSTANCE) {
                final List<PsiElement> found = SmartReadAction.compute(project,
                        () -> receiversOf(virtualFile.isValid() ? psiManager.findFile(virtualFile) : null));
                for (final PsiElement receiver : found) {
                    receivers.extensions.merge(receiver, 1, Integer::sum);
                }
            }
        }
        return receivers;
    }

    // The receiver classes of the extension functions of a Kotlin file that the run measures, one per function
    private static List<PsiElement> receiversOf(@Nullable PsiFile file) {
        if (!(file instanceof KtFile ktFile) || !(LanguageSupport.forFile(file) instanceof KotlinLanguageSupport)) {
            return List.of();
        }
        final List<PsiElement> found = new ArrayList<>();
        for (final KtDeclaration method : KotlinRows.methods(ktFile)) {
            if (KotlinIdioms.isExtension(method)) {
                final PsiElement receiver = receiverClass(((KtNamedFunction) method).getReceiverTypeReference());
                if (receiver != null) {
                    found.add(receiver);
                }
            }
        }
        return found;
    }

    // The Kotlin class or the Java class that the receiver type names, or null
    private static @Nullable PsiElement receiverClass(@Nullable KtTypeReference receiver) {
        KtTypeElement type = receiver == null ? null : receiver.getTypeElement();
        while (type instanceof KtNullableType nullable) {
            type = nullable.getInnerType();
        }
        if (!(type instanceof KtUserType user) || user.getReferenceExpression() == null) {
            return null;
        }
        for (final PsiElement target : KotlinTargets.of(user.getReferenceExpression())) {
            if (target instanceof KtClassOrObject) {
                return target;
            }
            if (target instanceof PsiClass aClass) {
                // a class of the Kotlin sources that Java sees is the Kotlin declaration
                return aClass.getNavigationElement() instanceof KtClassOrObject kotlin ? kotlin : aClass;
            }
        }
        return null;
    }
}
