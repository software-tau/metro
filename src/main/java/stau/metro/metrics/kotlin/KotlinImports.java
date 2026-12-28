package stau.metro.metrics.kotlin;

import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.name.Name;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/// The names that the imports of a Kotlin file change (`import kotlin.let as lett`), read from the tree. The metrics
/// that look for a declaration by its simple name, before resolving it or instead of it, ask here what the name written
/// may stand for, so that they find it under an alias too.
final class KotlinImports {

    private KotlinImports() {
    }

    /// The aliases that the imports of the file give, each with the simple names of what it stands for, in the order of
    /// the imports: a file may give the same alias to several declarations. Kept until the file changes.
    static @NotNull Map<String, Set<String>> aliases(@NotNull KtFile file) {
        return CachedValuesManager.getCachedValue(file,
                () -> CachedValueProvider.Result.create(computeAliases(file), file));
    }

    private static Map<String, Set<String>> computeAliases(KtFile file) {
        final Map<String, Set<String>> aliases = new HashMap<>();
        for (final KtImportDirective directive : file.getImportDirectives()) {
            final FqName imported = directive.getImportedFqName();
            final String alias = directive.getAliasName();
            if (imported != null && alias != null) {
                aliases.computeIfAbsent(alias, k -> new LinkedHashSet<>()).add(imported.shortName().asString());
            }
        }
        return aliases;
    }

    /// The simple names that the name may stand for: the name as it is written and, if it is an alias, those of what
    /// it stands for ([#aliases]).
    static @NotNull Set<String> namesOf(@NotNull KtSimpleNameExpression name) {
        return namesOf(name.getContainingKtFile(), name.getReferencedName());
    }

    /// Whether the annotation is written with the simple name, or with an alias of it.
    static boolean isNamed(@NotNull KtAnnotationEntry annotation, @NotNull String name) {
        final Name written = annotation.getShortName();
        return written != null && namesOf(annotation.getContainingKtFile(), written.asString()).contains(name);
    }

    private static Set<String> namesOf(KtFile file, String written) {
        final Set<String> imported = aliases(file).get(written);
        if (imported == null) {
            return Set.of(written);
        }
        final Set<String> names = new LinkedHashSet<>();
        names.add(written);
        names.addAll(imported);
        return names;
    }
}
