package stau.metro.metrics.kotlin;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.fileClasses.JvmFileClassUtil;
import org.jetbrains.kotlin.psi.KtCallableDeclaration;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtContextParameterList;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtModifierList;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtScript;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtTypeReference;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

/// The keys of the Kotlin rows, written from the code of the file as the design says ("Clave de la fila"), so that
/// they do not depend on what the project resolves:
///
/// - a class: its qualified name (`p.C`, `p.C.Companion`);
/// - the file class row of a file ([KotlinRows#hasFileClassRow]): the qualified name of the class that Java sees for
///   its top-level functions and properties, `p.UtilsKt` for `p/Utils.kt`, or the name that `@file:JvmName` gives it
///   (`p.Strings`). The files of a `@file:JvmMultifileClass` share that name: each gives its own row, of its own
///   top-level declarations, and the run tells them apart as it does any two declarations with one key (see below);
/// - a method: its container, the class or `<package>.<file class>` (`p.KKt` for `p/K.kt`), then
///   `[receiver.]name(types)` for a function, `constructor(types)` for a secondary constructor,
///   `[receiver.]property.get()` or `.set()` for an accessor and `<init>(types)` for the `<init>` row of a class, with
///   the types of its primary constructor. The types are those written, with `vararg ` in front if the parameter has
///   it, and the whitespace rule of the design (see `typeText`). The container of a member of an object expression or
///   a local class ([KotlinRows.Unnamed]) is that of the code that holds it (the class, the enum entry or the file
///   class), `$` and its number, then the name of a local class: `p.C$1`, `p.C$2Local`.
///
/// For a method, `@file:JvmName`, `suspend`, `@JvmName`, `@JvmOverloads` and `@JvmStatic` change nothing: the
/// functions of `p/Utils.kt` are `p.UtilsKt.f()` even if its file class row is `p.Strings`, so that the files of a
/// multifile class keep their own keys. Names lose their backticks. Two method rows of a file with the same key get
/// `#2`, `#3`... in document order.
///
/// A script (`.kts`) has the keys of the class that Java sees for it, named after the file (`KtScript.getFqName()`:
/// `Build_gradle` for `build.gradle.kts`, `p.Tool` for `p/tool.kts`): its file class row is `p.Tool`, its functions
/// `p.Tool.f()` and its classes, nested in that class, `p.Tool.C`.
///
/// A key names no module or source root, so two files with the same package and name (`p/Extensions.kt` in two
/// modules, `p/Platform.kt` in two source sets) give their namesake declarations the same key. The run tells them
/// apart, as it does for Java: it files each under the key qualified with where it is declared
/// (`p.ExtensionsKt.f() [app]`), and the declarations without a namesake keep the key written here
/// ([stau.metro.run.RowKeys]).
final class KotlinKeys {

    private KotlinKeys() {
    }

    /// The qualified name of the class: its package and the names of the classes that contain it, and of the script
    /// whose body declares the outermost one, if any. A companion object without a name is `Companion`, an enum entry
    /// is named after the entry.
    static @NotNull String ofClass(@NotNull KtClassOrObject aClass) {
        final StringBuilder key = new StringBuilder(name(aClass));
        PsiElement parent = aClass.getParent();
        while (parent instanceof KtClassBody body && body.getParent() instanceof KtClassOrObject owner) {
            key.insert(0, name(owner) + '.');
            parent = owner.getParent();
        }
        if (parent != null && parent.getParent() instanceof KtScript script && KotlinRows.isTopLevelContainer(parent)) {
            return script.getFqName().asString() + '.' + key;
        }
        return qualified(aClass.getContainingKtFile(), key.toString());
    }

    /// The key of each class row of the file, nested classes first, interfaces and annotation classes included.
    static @NotNull Map<KtClassOrObject, String> ofClasses(@NotNull KtFile file) {
        final Map<KtClassOrObject, String> keys = new LinkedHashMap<>();
        for (final KtClassOrObject aClass : KotlinRows.classes(file)) {
            keys.put(aClass, ofClass(aClass));
        }
        return keys;
    }

    /// The key of the file class row of the file: the qualified name of its facade class, read from the file without
    /// resolving anything (`JvmFileClassUtil.getFileClassInfoNoResolve`), which applies `@file:JvmName` and
    /// `@file:JvmMultifileClass`; for a script, the name of its class.
    static @NotNull String ofFileClass(@NotNull KtFile file) {
        final KtScript script = file.getScript();
        if (script != null) {
            return script.getFqName().asString();
        }
        return JvmFileClassUtil.getFileClassInfoNoResolve(file).getFacadeClassFqName().asString();
    }

    /// The key of each method row of the file, in document order, with `#2`, `#3`... on a clash.
    static @NotNull Map<KtDeclaration, String> ofMethods(@NotNull KtFile file) {
        final Map<KtDeclaration, String> keys = new LinkedHashMap<>();
        final Map<String, Integer> seen = new HashMap<>();
        final KotlinRows.MethodRows rows = KotlinRows.methodRows(file);
        for (final KtDeclaration method : rows.methods()) {
            final String key = ofMethod(method, rows.unnamed());
            final int count = seen.merge(key, 1, Integer::sum);
            keys.put(method, count == 1 ? key : key + '#' + count);
        }
        return keys;
    }

    /// The text of a type, composed from its tokens (the leaves of its tree), not copied from the file, so that
    /// reformatting does not change it: no whitespace or comments, and exactly one space between two consecutive
    /// tokens only
    ///
    /// - between two words (`out T`);
    /// - after each comma, but a trailing comma (right before `)` or `>`) is dropped;
    /// - after each `:` (the named parameters of a function type, `(x: Int) -> Unit`);
    /// - on each side of `->` and `&`;
    /// - after each element of the modifier list of the type, whole with its arguments (`suspend`, `context(Ctx)`,
    ///   `@A`, `@Size(3)`).
    ///
    /// The tokens of a string literal, an annotation argument, are kept as they are. A word is an identifier, a
    /// keyword or a number, with Unicode letters, or a name in backticks.
    static String typeText(KtTypeReference type) {
        final StringBuilder text = new StringBuilder();
        type.accept(new PsiRecursiveElementWalkingVisitor() {
            private String previous = "";
            private PsiElement previousTemplate;
            private boolean afterModifier;

            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof PsiWhiteSpace || element instanceof PsiComment) {
                    return;
                }
                if (element.getFirstChild() != null) {
                    super.visitElement(element);
                    return;
                }
                final String token = element.getText();
                if (token.isEmpty()) {
                    return;
                }
                final PsiElement template = stringTemplateOf(element);
                if (template == null && token.equals(",") && closesAfterComma(element)) {
                    return;
                }
                if (!text.isEmpty() && (template == null || template != previousTemplate) && (afterModifier
                        || isWord(previous.charAt(previous.length() - 1)) && isWord(token.charAt(0))
                        || previous.equals(",") || previous.equals(":") || isSpaced(previous) || isSpaced(token))) {
                    text.append(' ');
                }
                text.append(token);
                previous = token;
                previousTemplate = template;
                afterModifier = endsModifier(element, type);
            }
        });
        return text.toString();
    }

    // The outermost string template that contains the leaf, if any: all its tokens go as they are
    private static PsiElement stringTemplateOf(PsiElement leaf) {
        PsiElement template = null;
        for (PsiElement element = leaf.getParent(); element != null; element = element.getParent()) {
            if (element instanceof KtStringTemplateExpression) {
                template = element;
            }
        }
        return template;
    }

    // Whether the comma is a trailing one: the next token, past whitespace and comments, closes the list
    private static boolean closesAfterComma(PsiElement comma) {
        PsiElement next = PsiTreeUtil.nextLeaf(comma);
        while (next instanceof PsiWhiteSpace || next instanceof PsiComment) {
            next = PsiTreeUtil.nextLeaf(next);
        }
        return next != null && (next.getText().equals(")") || next.getText().equals(">"));
    }

    private static boolean isSpaced(String token) {
        return token.equals("->") || token.equals("&");
    }

    private static boolean isWord(char aChar) {
        return Character.isUnicodeIdentifierPart(aChar) || aChar == '`';
    }

    // Whether the leaf is the last of an element of the modifier list of a type: a keyword, an annotation or the
    // `context(...)` list, which the parser puts in the function type instead of in its modifier list
    private static boolean endsModifier(PsiElement leaf, KtTypeReference type) {
        for (PsiElement element = leaf; element != null && element != type;
             element = element.getParent()) {
            if (PsiTreeUtil.lastChild(element) != leaf) {
                return false;
            }
            if (element.getParent() instanceof KtModifierList || element instanceof KtContextParameterList) {
                return true;
            }
        }
        return false;
    }

    private static String ofMethod(KtDeclaration method, Map<KtClassOrObject, KotlinRows.Unnamed> unnamed) {
        if (method instanceof KtClassOrObject aClass) {
            return ofClass(aClass) + ".<init>" + parameters(aClass.getPrimaryConstructorParameters());
        }
        if (method instanceof KtPropertyAccessor accessor) {
            final KtProperty property = accessor.getProperty();
            return containerOf(property, unnamed) + '.' + receiver(property) + name(property)
                    + (accessor.isGetter() ? ".get()" : ".set()");
        }
        final String name = method instanceof KtNamedFunction function ? receiver(function) + name(function)
                : "constructor";
        return containerOf(method, unnamed) + '.' + name
                + parameters(((KtCallableDeclaration) method).getValueParameters());
    }

    private static String parameters(List<KtParameter> parameters) {
        final StringJoiner text = new StringJoiner(", ", "(", ")");
        for (final KtParameter parameter : parameters) {
            final KtTypeReference type = parameter.getTypeReference();
            text.add((parameter.isVarArg() ? "vararg " : "") + (type == null ? "" : typeText(type)));
        }
        return text.toString();
    }

    // The key of the class whose body declares it, or the file class for a declaration of the file (of the body of a
    // script); for a member of an object expression or a local class, the key of the code that holds it with its
    // number
    private static String containerOf(KtDeclaration declaration, Map<KtClassOrObject, KotlinRows.Unnamed> unnamed) {
        if (declaration.getParent() instanceof KtClassBody body && body.getParent() instanceof KtClassOrObject owner) {
            final KotlinRows.Unnamed number = unnamed.get(owner);
            if (number == null) {
                return ofClass(owner);
            }
            final String container = number.container() instanceof KtClassOrObject aClass ? ofClass(aClass)
                    : fileClassKey(owner.getContainingKtFile());
            final String name = owner.getName();
            return container + '$' + number.number() + (name == null ? "" : name);
        }
        return fileClassKey(declaration.getContainingKtFile());
    }

    // That of the file class without `@file:JvmName`; the class of a script
    private static String fileClassKey(KtFile file) {
        final KtScript script = file.getScript();
        return script != null ? script.getFqName().asString() : qualified(file, fileClass(file));
    }

    // `p/my-utils.kt` gives `My_utilsKt`: without `.kt`, the first letter in upper case, every character that is not
    // valid in a Java identifier changed to `_`, and `Kt` at the end
    private static String fileClass(KtFile file) {
        final String name = StringUtil.trimEnd(file.getName(), ".kt");
        final StringBuilder fileClass = new StringBuilder(name.length() + 2);
        for (int i = 0; i < name.length(); i++) {
            final char aChar = name.charAt(i);
            fileClass.append(Character.isJavaIdentifierPart(aChar) ? aChar : '_');
        }
        return StringUtil.capitalize(fileClass.toString()) + "Kt";
    }

    private static String qualified(KtFile file, String name) {
        final String packageName = file.getPackageFqName().asString();
        return packageName.isEmpty() ? name : packageName + '.' + name;
    }

    private static String receiver(KtCallableDeclaration declaration) {
        final KtTypeReference receiver = declaration.getReceiverTypeReference();
        return receiver == null ? "" : typeText(receiver) + '.';
    }

    // getName() already drops the backticks
    private static String name(KtDeclaration declaration) {
        final String name = declaration.getName();
        if (name != null) {
            return name;
        }
        return declaration instanceof KtObjectDeclaration object && object.isCompanion() ? "Companion" : "";
    }
}
