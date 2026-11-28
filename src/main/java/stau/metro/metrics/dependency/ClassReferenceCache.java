package stau.metro.metrics.dependency;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassOwner;
import com.intellij.psi.PsiDocCommentBase;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiImportStatementBase;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.TestOnly;
import stau.metro.core.LanguageSupport;
import stau.metro.core.RunInput;
import stau.metro.metrics.psi.ElementLocation;
import stau.metro.metrics.psi.TestSources;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/// Remembers, for the classes a run asks about, where they are used from, for the Encapsulation ratio of packages
/// and modules: whether a file of another package or of another module refers to the class. Only references outside
/// the tests count (for the package question, only those from code), and not those in documentation comments or
/// imports, which name the class without using it: a Java import, or one of another language that a registered
/// [LanguageSupport] tells by [LanguageSupport#namesWithoutUsing] (a Kotlin `import`). The references are searched
/// in the use scope of the class, not only in the analysed scope.
///
/// A question starts a `ReferencesSearch` that stops at the first reference that settles it; the answers it knows
/// are kept for the whole run (as smart pointers, not PSI), so each class is searched at most once for each
/// question. The searches run inside the read action of the computation, in the thread of the run, and check the
/// cancellation of the run's indicator; the platform may hand the references to the processor from other threads, and
/// the cache is written so that this is safe. The cache as a whole is not thread-safe.
public class ClassReferenceCache {

    /// The cache of the run; the package and module calculators share it. Creating it takes no read action; they get
    /// it lazily with `context.get(ClassReferenceCache.INPUT)`.
    public static final RunInput<ClassReferenceCache> INPUT =
            RunInput.of("ClassReferenceCache", context -> new ClassReferenceCache());

    // Where the class is used from, as far as Encapsulation ratio needs to know; null while unknown
    private static final class Usage {
        private Boolean outsideItsPackage;
        private Boolean outsideItsModule;
    }

    private final Map<SmartPsiElementPointer<PsiClass>, Usage> usages = new HashMap<>(256);
    // the platform may hand the references to the processor from several threads
    private final AtomicInteger referencesProcessed = new AtomicInteger();

    /// Whether a Java or Kotlin file of another package, outside the tests, refers to the class.
    public boolean isUsedOutsideItsPackage(PsiClass aClass) {
        final Usage usage = usageOf(aClass);
        if (usage.outsideItsPackage == null) {
            search(aClass, usage, true);
        }
        return usage.outsideItsPackage;
    }

    /// Whether a file of another module (of any type), outside the tests, refers to the class.
    public boolean isUsedOutsideItsModule(PsiClass aClass) {
        final Usage usage = usageOf(aClass);
        if (usage.outsideItsModule == null) {
            search(aClass, usage, false);
        }
        return usage.outsideItsModule;
    }

    private Usage usageOf(PsiClass aClass) {
        final SmartPointerManager manager = SmartPointerManager.getInstance(aClass.getProject());
        return usages.computeIfAbsent(manager.createSmartPsiElementPointer(aClass), pointer -> new Usage());
    }

    // One ReferencesSearch, which stops as soon as the answer asked for is true. Javadoc, KDoc and import references
    // name the class without using it, so they do not count
    private void search(PsiClass aClass, Usage usage, boolean forPackage) {
        final String packageName = ElementLocation.packageNameOf(aClass);
        final String moduleName = ElementLocation.moduleNameOf(aClass);
        final AtomicBoolean outsidePackage = new AtomicBoolean();
        final AtomicBoolean outsideModule = new AtomicBoolean();
        final boolean complete = ReferencesSearch.search(aClass, aClass.getUseScope(), false).forEach(reference -> {
            ProgressManager.checkCanceled();
            referencesProcessed.incrementAndGet();
            final PsiElement element = reference.getElement();
            final PsiFile file = element.getContainingFile();
            if (file == null || TestSources.isTest(file) || PsiTreeUtil.getParentOfType(element,
                    PsiDocCommentBase.class, PsiImportStatementBase.class) != null) {
                return true;
            }
            for (final LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
                if (support.namesWithoutUsing(element)) {
                    return true; // an import of another language (Kotlin...), which is no PsiImportStatementBase
                }
            }
            // Java and Kotlin code alike (KtFile is a PsiClassOwner); XML and other non-code files count only for modules
            if (file instanceof PsiClassOwner owner && !packageName.equals(owner.getPackageName())) {
                outsidePackage.set(true);
            }
            if (!moduleName.equals(ElementLocation.moduleNameOf(file))) {
                outsideModule.set(true);
            }
            return !(forPackage ? outsidePackage : outsideModule).get();
        });
        // a search that went through every reference knows both answers; one that stopped, those it found true
        if (complete || outsidePackage.get()) {
            usage.outsideItsPackage = outsidePackage.get();
        }
        if (complete || outsideModule.get()) {
            usage.outsideItsModule = outsideModule.get();
        }
    }

    @TestOnly
    int referencesProcessed() {
        return referencesProcessed.get();
    }
}
