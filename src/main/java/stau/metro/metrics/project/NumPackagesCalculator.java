package stau.metro.metrics.project;

import com.intellij.psi.PsiClassOwner;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.StagedSet;
import stau.metro.metrics.VisitingAccumulator;

/// The number of distinct packages that hold at least one class, by the package the Java and Kotlin files declare. A
/// file of another language than Java says whether it declares a class through its support
/// ([LanguageSupport#declaresClasses]), also when Java does not see its classes, as in the common module of a Kotlin
/// multiplatform project. A file of a language without a support, such as a Groovy `build.gradle`, is not measured and
/// does not count, although it declares classes too.
class NumPackagesCalculator extends VisitingAccumulator {

    private final StagedSet<String> packages = staging.set();

    public NumPackagesCalculator(Metric metric) {
        super(metric);
    }

    // Everything is read here, so that no visitor walks the files
    @Override
    protected boolean acceptsFile(@NotNull PsiFile file) {
        if (file instanceof PsiClassOwner owner && declaresClasses(owner)) {
            packages.add(owner.getPackageName());
        }
        return false;
    }

    private static boolean declaresClasses(PsiClassOwner file) {
        if (file instanceof PsiJavaFile) {
            return file.getClasses().length > 0;
        }
        final LanguageSupport support = LanguageSupport.forFile(file);
        return support != null && support.declaresClasses(file);
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        sink.record(metric, context.getProject(), packages.size());
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiElementVisitor() {
        };
    }
}
