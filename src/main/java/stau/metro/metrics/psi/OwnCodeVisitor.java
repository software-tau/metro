package stau.metro.metrics.psi;

import com.intellij.psi.JavaRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;

/// Visits the code that belongs to the row of a class: the class it starts on (with `aClass.accept`), and the
/// anonymous and local classes inside it, but not its nested classes with a row of their own. A subclass that
/// overrides `visitClass` calls `super`.
///
/// A class has a row of its own when it is not [ClassTraits#isUnnamed]. The class the visitor starts
/// on is the first one it visits and is always entered. The code of a nested class with a row of its own, at any
/// depth, is never visited, so it counts only for that class; the code of the anonymous and local classes that lie
/// inside the class counts for it (and, if they are inside a nested class with a row, for that one).
///
/// The walk uses no recursion, so a deep tree does not overflow the stack; a subclass that overrides a `visit` method
/// runs what follows `super` before the children of the element, not after them.
///
/// An instance is for one traversal, of one class: create a new one for each class. It keeps the class it started
/// on, so it is not thread-safe. It runs on the thread and inside the read action of the caller of `accept`, does
/// not check for cancellation and does not catch anything: what the subclass throws reaches the caller.
public abstract class OwnCodeVisitor extends JavaRecursiveElementWalkingVisitor {

    private boolean started = false;

    @Override
    public void visitClass(@NotNull PsiClass aClass) {
        if (started && !ClassTraits.isUnnamed(aClass)) {
            return;
        }
        started = true;
        super.visitClass(aClass);
    }
}
