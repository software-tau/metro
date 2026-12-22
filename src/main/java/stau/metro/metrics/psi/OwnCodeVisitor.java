package stau.metro.metrics.psi;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;

/// Visits the code that belongs to the row of a class: the class it starts on (with `aClass.accept`), and the
/// anonymous and local classes inside it, but not its named nested classes. A subclass that overrides `visitClass`
/// calls `super`.
///
/// A nested class is a named one when it is not [ClassTraits#isUnnamed]. The class the visitor starts on is the first
/// one it visits and is always entered. The code of a named nested class, at any depth, is never visited, so it counts
/// only for the row of that class; the code of the anonymous and local classes that lie inside the class counts for it
/// (and, if they are inside a named nested class, for that one). A nested annotation type is a named class without a
/// row ([ClassTraits#hasRow]), so its code counts for no class.
///
/// The walk is a [JavaWalkingVisitor], so a deep tree does not overflow the stack; a subclass that overrides a `visit`
/// method runs what follows `super` before the children of the element, not after them.
///
/// An instance is for one traversal, of one class: create a new one for each class. It keeps the class it started
/// on, so it is not thread-safe. It runs on the thread and inside the read action of the caller of `accept`, checks
/// for cancellation as it walks and does not catch anything: what the subclass throws reaches the caller.
public abstract class OwnCodeVisitor extends JavaWalkingVisitor {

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
