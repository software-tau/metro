package stau.metro.run;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// The module and the package that a class, an interface or a method is declared in, as the run read them from its file.
/// The key of a row does not tell them: `com.acme.Order.Line` may be a class of the package `com.acme.Order` or one
/// inside another, and the same class may be in two modules.
///
/// @param module      the name of the module; `null` if the file belongs to none
/// @param packageName the qualified name of the package; empty for the default package
public record ElementPlace(@Nullable String module, @NotNull String packageName) {
}
