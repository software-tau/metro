package stau.metro.scope;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFileSystemItem;
import com.intellij.psi.PsiPackage;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/// The identity of a scope, as a text that does not depend on the language of the IDE. The name that
/// [AnalysisScope#getDisplayName()] gives is translated by the platform, so it is fit to be shown but not to tell
/// whether two runs measured the same scope: the same scope has a different name in another language, and two
/// directories of different modules can have the same one.
///
/// The key is made of the kind of scope and what picks it, and it is written in snapshot files, so it is a format:
/// it never changes for a scope once released.
///
/// | Scope | Key |
/// |---|---|
/// | the project | `project` |
/// | a module | `module:` and its name |
/// | several modules | `modules:` and their names, sorted |
/// | a directory | `directory:` and its path relative to the project |
/// | a file | `file:` and its path relative to the project |
/// | a package | `package:` and its qualified name |
/// | files | `files:` and a digest of their sorted paths, relative to the project |
/// | the uncommitted files | `uncommitted` |
/// | files changed since a reference | `changed:`, the reference, `:` and the key of the scope it is within |
/// | a named scope | `custom:` and its name |
///
/// The name of a named scope is the one its user gave it, except for the scopes the IDE comes with, whose name is
/// translated: their key follows the language, and a comparison involving it is no better than one by name. A
/// path outside the project is its URL. The paths are those of the virtual file system, with `/` as the separator.
///
/// A scope that leaves out the test sources (**Include test sources** unchecked in the dialog of the scope) has
/// [#WITHOUT_TESTS] after its key, as `project;no-tests`, and so does the scope a scope of changed files is within,
/// as `changed:main:module:app;no-tests`: its runs measure other files than those of the same scope with the test
/// sources. The scope that includes them, which is what the dialog does unless told otherwise and what the CI
/// command always does, has no suffix, so its key is the one it had before the suffix existed.
public final class ScopeKey {

    /// What the key of a scope that leaves out the test sources ends with.
    private static final @NonNls String WITHOUT_TESTS = ";no-tests";

    // The key of the whole project, with its test sources
    private static final @NonNls String PROJECT = "project";

    // What the key of a scope of the files changed since a reference starts with
    private static final @NonNls String CHANGED = "changed:";

    // AnalysisScope.PACKAGE is protected
    private static final int PACKAGE = 5;

    private ScopeKey() {
    }

    /// The key of the scope, or `null` when its kind has no stable key (an invalid scope, a kind this version does
    /// not know): the scopes are then told apart by their name. Asked in a read action.
    public static @Nullable String of(@NotNull AnalysisScope scope) {
        return ReadAction.computeBlocking(() -> keyOf(scope));
    }

    /// Whether the key is that of a scope of the files changed since a reference ([ChangedFilesScope]).
    public static boolean isChangedFiles(@Nullable String key) {
        return key != null && key.startsWith(CHANGED);
    }

    /// Whether the key is that of the whole project with its test sources, as the CI command measures it without
    /// `--scope`: not a module, a directory, the changed files or the project without its test sources.
    public static boolean isWholeProject(@Nullable String key) {
        return PROJECT.equals(key);
    }

    /// The key of the scope within which the files of a scope of changed files changed, from its key
    /// (`changed:<reference>:<key within>`, a reference of Git having no `:`); `null` for the key of another scope.
    public static @Nullable String withinOf(@Nullable String key) {
        if (!isChangedFiles(key)) {
            return null;
        }
        final int end = key.indexOf(':', CHANGED.length());
        return end < 0 ? null : key.substring(end + 1);
    }

    /// The reference since which the files of a scope of changed files changed, from its key
    /// (`changed:<reference>:<key within>`, a reference of Git having no `:`); `null` for the key of another scope.
    public static @Nullable String referenceOf(@Nullable String key) {
        if (!isChangedFiles(key)) {
            return null;
        }
        final int end = key.indexOf(':', CHANGED.length());
        return end < 0 ? key.substring(CHANGED.length()) : key.substring(CHANGED.length(), end);
    }

    @SuppressWarnings("HardCodedStringLiteral")
    private static @Nullable String keyOf(AnalysisScope scope) {
        if (scope instanceof ChangedFilesScope changed) {
            final AnalysisScope within = changed.getWithin();
            final String inner = within == null ? PROJECT : keyOf(within);
            return inner == null ? null : CHANGED + changed.getReference() + ":" + inner;
        }
        final String key = kindKeyOf(scope);
        return key == null || scope.isIncludeTestSource() ? key : key + WITHOUT_TESTS;
    }

    @SuppressWarnings("HardCodedStringLiteral")
    private static @Nullable String kindKeyOf(AnalysisScope scope) {
        final Module module = scope.getModule();
        return switch (scope.getScopeType()) {
            case AnalysisScope.PROJECT -> PROJECT;
            case AnalysisScope.MODULE -> module == null ? null : "module:" + module.getName();
            case AnalysisScope.MODULES -> "modules:" + String.join(",",
                    scope.getModules().stream().map(Module::getName).sorted().toList());
            case AnalysisScope.DIRECTORY -> pathKey("directory:", scope.getProject(), scope.getElement());
            case AnalysisScope.FILE -> pathKey("file:", scope.getProject(), scope.getElement());
            case AnalysisScope.VIRTUAL_FILES -> filesKey(scope.getProject(), scope.getFiles());
            case AnalysisScope.UNCOMMITTED_FILES -> "uncommitted";
            case AnalysisScope.CUSTOM -> "custom:" + scope.toSearchScope().getDisplayName();
            // the platform makes a package scope of a PsiPackage (see JavaAnalysisScope)
            case PACKAGE -> scope.getElement() instanceof PsiPackage pack ? "package:" + pack.getQualifiedName() : null;
            default -> null;
        };
    }

    private static @Nullable String pathKey(@NonNls String prefix, Project project, @Nullable PsiElement element) {
        final VirtualFile file = element instanceof PsiFileSystemItem item ? item.getVirtualFile() : null;
        return file == null ? null : prefix + pathOf(project, file);
    }

    // Not the paths themselves, which can be thousands: the same files give the same digest
    @SuppressWarnings("HardCodedStringLiteral")
    private static String filesKey(Project project, Set<VirtualFile> files) {
        final List<String> paths = files.stream().map(file -> pathOf(project, file)).sorted().toList();
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String path : paths) {
                digest.update(path.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '\n');
            }
            return "files:" + HexFormat.of().formatHex(digest.digest(), 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is in every Java platform", e);
        }
    }

    // Relative to the directory of the project, so that the same scope in another checkout of it has the same key
    private static String pathOf(Project project, VirtualFile file) {
        final VirtualFile base = ProjectUtil.guessProjectDir(project);
        final String relative = base == null ? null : VfsUtilCore.getRelativePath(file, base, '/');
        return relative != null ? relative : file.getUrl();
    }
}
