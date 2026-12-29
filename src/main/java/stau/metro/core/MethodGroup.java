package stau.metro.core;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/// Methods of a class that are linked to each other, one by one: two of them access the same attribute, or one calls the
/// other. No method of another group is linked to any of them, so the groups are what LCOM4 counts.
///
/// @param members in the order of the code; one or more
public record MethodGroup(@NotNull List<Member> members) {

    /// A method, with what links it to others.
    ///
    /// @param attributes the attributes of the class that its code accesses
    /// @param calls      the methods of the class that its code calls
    public record Member(@NotNull PsiElement method, @NotNull List<PsiElement> attributes,
                         @NotNull List<PsiElement> calls) {
    }
}
