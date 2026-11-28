package stau.metro.metrics.aggregate;

import com.intellij.psi.PsiClass;
import stau.metro.core.RunContext;

/// Which classes a class count includes. The context gives access to the inputs the run shares, such as the
/// inheritors (`InheritorMap.INPUT`).
@FunctionalInterface
public interface ClassKind {

    boolean test(PsiClass aClass, RunContext context);
}
