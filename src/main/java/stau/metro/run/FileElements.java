package stau.metro.run;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.LanguageSupport;

import java.util.ArrayList;
import java.util.List;

/// The methods and classes of one file that the [stau.metro.core.MethodMeasure]s and
/// [stau.metro.core.ClassMeasure]s of a run get, enumerated once per file, on the first call to [#methods] or
/// [#classes], and shared by every metric of the file.
///
/// Only a Java file ([PsiJavaFile]) has elements; any other file has none, as the Java computations
/// skip it. A file of another language may have a [#support] that gives its rows instead. The rules are:
///
/// - [#methods]: every method that is not inside another method, in document order. That takes in abstract,
///   interface and annotation methods, constructors and compact constructors, and the methods of anonymous and local
///   classes outside any method (in a field initializer, an initializer block, an enum constant body, a lambda in
///   one of them). A method inside a method is left out: its code belongs to the outer method.
/// - [#classes]: every class with a qualified name, nested classes before the class that contains them, otherwise in
///   document order. Anonymous and local classes, type parameters and the classes inside them have no qualified
///   name, and the results of a run have no row for them.
///
/// Used on the thread of the run, inside the read action of the traversal and under its progress indicator; not
/// thread-safe. It holds PSI of the file, so it lives for that file only: the runner makes one per file and drops
/// it with the file. The lists are unmodifiable and never `null`. If the enumeration throws (it is cancelled, say), the
/// exception reaches the caller and nothing is kept: the next call enumerates again.
public final class FileElements {

    private final PsiFile file;
    private List<PsiMethod> methods = null;
    private List<PsiClass> classes = null;
    private boolean supportKnown = false;
    private @Nullable LanguageSupport support = null;

    private FileElements(PsiFile file) {
        this.file = file;
    }

    /// The elements of the file, not yet enumerated: this does not touch the PSI.
    ///
    /// @param file the file of the run to enumerate; `methods` and `classes` need it valid and a read action
    public static @NotNull FileElements of(@NotNull PsiFile file) {
        return new FileElements(file);
    }

    /// The methods of the file that are not inside another method, in document order.
    public @NotNull List<PsiMethod> methods() {
        enumerate();
        return methods;
    }

    /// The classes of the file that have a qualified name, nested ones first.
    public @NotNull List<PsiClass> classes() {
        enumerate();
        return classes;
    }

    /// The [LanguageSupport] that handles the file, asked once per file; `null` for a Java file (without asking any
    /// support) and for a file that no support handles.
    public @Nullable LanguageSupport support() {
        if (!supportKnown) {
            support = LanguageSupport.forFile(file);
            supportKnown = true;
        }
        return support;
    }

    private void enumerate() {
        if (methods != null) {
            return;
        }
        if (!(file instanceof PsiJavaFile)) {
            methods = List.of();
            classes = List.of();
            return;
        }
        final List<PsiMethod> foundMethods = new ArrayList<>();
        final List<PsiClass> foundClasses = new ArrayList<>();
        // A walk without recursion: a field initializer may hold a chain of thousands of calls
        file.accept(new JavaRecursiveElementWalkingVisitor() {
            @Override
            public void visitMethod(@NotNull PsiMethod method) {
                // Not into the body: a method declared there is part of this one, and a class declared there is
                // local or anonymous, so it has no qualified name
                foundMethods.add(method);
            }

            // After the classes inside it
            @Override
            protected void elementFinished(@NotNull PsiElement element) {
                if (element instanceof PsiClass aClass && aClass.getQualifiedName() != null) {
                    foundClasses.add(aClass);
                }
            }
        });
        classes = List.copyOf(foundClasses);
        methods = List.copyOf(foundMethods);
    }
}
