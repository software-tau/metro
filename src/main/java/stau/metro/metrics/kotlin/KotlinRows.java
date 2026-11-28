package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;

/// The declarations of a Kotlin file that have a row, by the rules of the design ("Qué tiene fila"). Only the tree is
/// read: nothing is resolved.
///
/// - A **class row** for each class, object, companion object, interface and annotation class declared in the file or
///   in the body of another class with a row. A local class, an `object : X {}` expression, an enum entry and what is
///   declared inside them have no class row. Which of them get a value is the measure's choice (an annotation class
///   is in the list, as an `@interface` is for Java, and no measure of this batch gives it a value).
/// - A **method row** for each named function, secondary constructor and property accessor with a body declared in
///   the file, in the body of a class with a row or in the body of one of its enum entries. What is declared inside a
///   function (local functions, lambdas, anonymous functions and objects) belongs to that function.
///
/// The walk goes through the declarations of the file and of the class bodies only, never into the code of a
/// function or of an initializer, so it never meets a local class or an object expression; it uses a stack instead of
/// recursion. A class declared in the body of an enum entry is like one inside a Java constant body, which has no
/// qualified name: neither it nor its functions have a row. Nor has a class or object without a name (half-written
/// code), unless it is a companion object, nor what is declared inside it.
final class KotlinRows {

    private KotlinRows() {
    }

    /// The declarations with a method row, in document order: functions, secondary constructors, accessors with a body.
    static @NotNull List<KtDeclaration> methods(@NotNull KtFile file) {
        final List<KtDeclaration> methods = new ArrayList<>();
        // the declarations of the file, of the classes with a row and of their enum entries, the innermost on top
        final Deque<Iterator<KtDeclaration>> stack = new ArrayDeque<>();
        // for each iterator, whether it is that of an enum entry, whose nested classes have no row
        final Deque<Boolean> inEntry = new ArrayDeque<>();
        stack.push(file.getDeclarations().iterator());
        inEntry.push(false);
        while (!stack.isEmpty()) {
            final Iterator<KtDeclaration> declarations = stack.peek();
            if (!declarations.hasNext()) {
                stack.pop();
                inEntry.pop();
                continue;
            }
            final KtDeclaration declaration = declarations.next();
            if (declaration instanceof KtClassOrObject aClass) {
                if (!inEntry.peek() && hasRow(aClass)) {
                    stack.push(aClass.getDeclarations().iterator());
                    inEntry.push(aClass instanceof KtEnumEntry);
                }
            } else {
                addMethodRows(declaration, methods);
            }
        }
        return methods;
    }

    /// The classes, objects and interfaces with a qualified name, nested ones first; enum entries are left out.
    static @NotNull List<KtClassOrObject> classes(@NotNull KtFile file) {
        final List<KtClassOrObject> classes = new ArrayList<>();
        // a class is added when its iterator is popped, after the classes nested in it
        final Deque<Iterator<KtDeclaration>> stack = new ArrayDeque<>();
        final Deque<KtClassOrObject> owners = new ArrayDeque<>();
        stack.push(file.getDeclarations().iterator());
        while (!stack.isEmpty()) {
            final Iterator<KtDeclaration> declarations = stack.peek();
            if (!declarations.hasNext()) {
                stack.pop();
                if (!owners.isEmpty() && stack.size() == owners.size()) {
                    classes.add(owners.pop());
                }
                continue;
            }
            if (declarations.next() instanceof KtClassOrObject aClass && !(aClass instanceof KtEnumEntry)
                    && hasRow(aClass)) {
                owners.push(aClass);
                stack.push(aClass.getDeclarations().iterator());
            }
        }
        return classes;
    }

    /// The declarations with a method row that belong to the class: what `class.wmc` and the like add up. Those of
    /// its enum entries and of its nested classes are left out.
    static @NotNull List<KtDeclaration> methodsOf(@NotNull KtClassOrObject aClass) {
        final List<KtDeclaration> methods = new ArrayList<>();
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            addMethodRows(declaration, methods);
        }
        return methods;
    }

    // A class without a name (half-written code) has no row, nor do its functions; a companion object without one is
    // `Companion`
    private static boolean hasRow(KtClassOrObject aClass) {
        return aClass.getName() != null || aClass instanceof KtObjectDeclaration object && object.isCompanion();
    }

    /// Whether the declaration is an interface (`interface` or `fun interface`), not an annotation class.
    static boolean isInterface(@NotNull KtClassOrObject aClass) {
        return aClass instanceof KtClass kClass && kClass.isInterface();
    }

    /// Whether the declaration is an annotation class.
    static boolean isAnnotation(@NotNull KtClassOrObject aClass) {
        return aClass instanceof KtClass kClass && kClass.isAnnotation();
    }

    /// The classes declared in the body of the class: nested classes, interfaces and objects, the companion included;
    /// not the enum entries. A nameless one (half-written code) is here too, as the design counts it; see
    /// [#innerClassesWithRow] for those that the class leaves out of its lines.
    static @NotNull List<KtClassOrObject> innerClasses(@NotNull KtClassOrObject aClass) {
        final List<KtClassOrObject> inner = new ArrayList<>();
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtClassOrObject nested && !(nested instanceof KtEnumEntry)) {
                inner.add(nested);
            }
        }
        return inner;
    }

    /// The classes declared in the body of the class that have a row of their own: those whose lines the class leaves
    /// out, as `PsiClass#getInnerClasses` gives the named member classes for Java. A nested class without a name
    /// (half-written code) has no row and is part of the class that contains it, as an anonymous or a local class is in
    /// Java: its lines and its statements stay in it.
    static @NotNull List<KtClassOrObject> innerClassesWithRow(@NotNull KtClassOrObject aClass) {
        final List<KtClassOrObject> inner = innerClasses(aClass);
        inner.removeIf(nested -> !hasRow(nested));
        return inner;
    }

    /// Whether the element is of the kind that is a method: a named function, a secondary constructor or an accessor
    /// with a body. Where it is declared is another matter (a method row is in a file or a class with a row; the count
    /// of methods also takes those of local classes and object expressions, never a local function).
    static boolean isMethodKind(@NotNull PsiElement element) {
        return switch (element) {
            // a function without a name is only in code still being written
            case KtNamedFunction function -> function.getName() != null;
            case KtSecondaryConstructor ignored -> true;
            case KtPropertyAccessor accessor -> accessor.hasBody();
            default -> false;
        };
    }

    private static void addMethodRows(KtDeclaration declaration, List<KtDeclaration> methods) {
        if (declaration instanceof KtProperty property) {
            for (final KtPropertyAccessor accessor : property.getAccessors()) {
                if (isMethodKind(accessor)) {
                    methods.add(accessor);
                }
            }
        } else if (isMethodKind(declaration)) {
            methods.add(declaration);
        }
    }
}
