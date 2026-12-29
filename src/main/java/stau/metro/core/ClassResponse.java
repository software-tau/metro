package stau.metro.core;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/// What the response for a class counts: the methods that the class declares and the others that its code calls, each one
/// once.
///
/// @param declared the declarations of the methods, or of what counts as one (the class, for its initialization)
/// @param called   those that the class does not declare, in the order of their first call
public record ClassResponse(@NotNull List<PsiElement> declared, @NotNull List<Called> called) {

    /// A method that the code of the class calls.
    ///
    /// @param owner     the qualified name of its class, or of its package for a function that is in no class
    /// @param ofPackage whether the owner is a package
    /// @param name      its name with the types of its parameters: `add(int, Object)`
    /// @param calls     where it is called, in the order of the walk; one or more
    public record Called(@NotNull String owner, boolean ofPackage, @NotNull String name,
                         @NotNull List<PsiElement> calls) {
    }

    /// The value of the metric.
    public int size() {
        return declared.size() + called.size();
    }
}
