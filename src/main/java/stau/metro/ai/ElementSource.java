package stau.metro.ai;

import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.export.PsiSourceLocator;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// The code of an element and where it is, for the prompt.
///
/// @param path      the file, relative to the project, or its name alone if it is outside: never an absolute path
/// @param startLine the first line of the element, from 1, with the comment that documents it
/// @param endLine   the last one
/// @param language  the language of the code, as a Markdown fence names it: `java`, `kotlin`
/// @param code      the code without the indentation of the element, and without the lines that name an author
/// @param codeEnd   the last line that the code has: before the end when the element is longer than a prompt should be
/// @param cut       whether the code is not all of the element
record ElementSource(@NonNls @NotNull String path, int startLine, int endLine, @NonNls @NotNull String language,
                     @NonNls @NotNull String code, int codeEnd, boolean cut) {

    /// How many characters of code a prompt has at most, cut at the end of a line: about 700 lines, which is more than
    /// what an assistant refactors well at once and fits in the message of any of them.
    static final int MAX_CODE = 30_000;

    // The tag of a documentation comment with the name of a person, up to the end of the line or of the comment
    private static final Pattern AUTHOR = Pattern.compile("^(\\s*(?:/\\*\\*|\\*|///)?\\s*)@author\\b.*?(\\*/|$)");
    // What is left of a line of the comment that had nothing else
    private static final Pattern EMPTY_COMMENT = Pattern.compile("\\s*(?:\\*|///|/\\*\\*\\s*\\*/)?\\s*");

    /// The code of a declaration, or of what a light element stands for. In a read action.
    ///
    /// @return `null` if it is in no file
    static @Nullable ElementSource of(@NotNull PsiElement element) {
        final PsiElement declaration = element.getNavigationElement();
        final PsiFile file = declaration.getContainingFile();
        final TextRange range = declaration.getTextRange();
        final VirtualFile virtualFile = file == null ? null : file.getOriginalFile().getVirtualFile();
        if (virtualFile == null || range == null || range.isEmpty()) {
            return null;
        }
        final VirtualFile root = PsiSourceLocator.directoryOf(file.getProject());
        final String path = root == null ? null : VfsUtilCore.getRelativePath(virtualFile, root, '/');
        return of(path == null ? virtualFile.getName() : path,
                file.getLanguage().getID().toLowerCase(Locale.ROOT), file.getText(), range);
    }

    /// @param text  the whole file, with its lines ended by `\n`
    /// @param range the element in it
    static @NotNull ElementSource of(@NotNull String path, @NotNull String language, @NotNull String text,
                                     @NotNull TextRange range) {
        final int startLine = lineOf(text, range.getStartOffset());
        final String[] lines = range.substring(text).stripTrailing().split("\n", -1);
        final String indent = indentOf(text, range.getStartOffset());
        final StringBuilder code = new StringBuilder();
        int taken = 0;
        while (taken < lines.length && code.length() + lines[taken].length() < MAX_CODE) {
            append(code, withoutIndent(lines[taken], indent));
            taken++;
        }
        final boolean cut = taken < lines.length;
        if (taken == 0) {
            // a line longer than the limit, as of generated code
            code.append(lines[0], 0, MAX_CODE).append('\n');
            taken = 1;
        }
        return new ElementSource(path, startLine, startLine + lines.length - 1, language, code.toString(),
                startLine + taken - 1, cut);
    }

    private static void append(StringBuilder code, String line) {
        final Matcher author = AUTHOR.matcher(line);
        if (!author.find()) {
            code.append(line).append('\n');
            return;
        }
        final String rest = author.replaceFirst("$1$2");
        if (!EMPTY_COMMENT.matcher(rest).matches()) {
            code.append(rest.stripTrailing()).append('\n');
        }
    }

    private static int lineOf(String text, int offset) {
        return StringUtil.countNewLines(text.substring(0, offset)) + 1;
    }

    // What is before the element in its line, if it is only white space
    private static String indentOf(String text, int offset) {
        final String before = text.substring(text.lastIndexOf('\n', offset - 1) + 1, offset);
        return before.isBlank() ? before : "";
    }

    private static String withoutIndent(String line, String indent) {
        if (line.startsWith(indent)) {
            return line.substring(indent.length());
        }
        return line.isBlank() ? "" : line;
    }
}
