package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnonymousInitializer;
import org.jetbrains.kotlin.psi.KtBackingField;
import org.jetbrains.kotlin.psi.KtBlockExpression;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtDelegatedSuperTypeEntry;
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtPrimaryConstructor;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtScript;
import org.jetbrains.kotlin.psi.KtScriptInitializer;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry;
import org.jetbrains.kotlin.psi.KtSuperTypeListEntry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/// The declarations of a Kotlin file that have a row, by the rules of the design ("Qué tiene fila") and of the plan
/// of the initialization code (`docs/plans/2026-12-04-kotlin-initializers.md`). Only the tree is read: nothing is
/// resolved.
///
/// - A **class row** for each class, object, companion object, interface and annotation class declared in the file or
///   in the body of another class with a row. A local class, an `object : X {}` expression, an enum entry and what is
///   declared inside them have no class row. Which of them get a value is the measure's choice (an annotation class
///   is in the list, as an `@interface` is for Java, and no measure of this batch gives it a value).
/// - A **method row** for:
///   - each named function, secondary constructor and property accessor with a body declared in the file, in the
///     body of a class with a row or in the body of one of its enum entries;
///   - the initialization of each class or object with a class row that is neither an interface nor an annotation
///     class, when its primary constructor is written or it has initialization code ([#initializationOf]): the
///     `<init>` row, whose declaration is the class itself ([#hasInitRow]). Its code is that of [KotlinCode];
///   - each member of the kinds above ([#isMemberMethod]) of an object expression or a local class that lies outside
///     the code of every other method row, as Java gives a row to every method that is not inside another one: in
///     the initialization code of a class with a row, in the initializer or the delegate of a top-level property, or
///     in the arguments or the initialization code of an enum entry.
///
///   What is declared inside a function, an accessor or a secondary constructor (local functions, lambdas, anonymous
///   functions and objects, local classes) belongs to that row.
/// - A **file class row** ([#hasFileClassRow]) for a file with a top-level function or property: the class that Java
///   sees for them (`p.UtilsKt`), whose declaration is the file itself. Its methods are the method rows of the file
///   that no class row holds ([#fileClassMethodsOf]).
///
/// A script (`.kts`) is a file whose top-level declarations are those of its body ([#declarationsOf]): its functions,
/// properties and classes, and its statements, which are the code of the class that Java sees for the script
/// (`Build_gradle`), as the top-level functions and properties are; so a script with any of them has the file class
/// row, and its classes are nested in that class (see `docs/plans/2026-12-04-kotlin-multiplatform.md`).
///
/// The walk goes through the declarations of the file and of the class bodies, and through their initialization code
/// to find the object expressions and local classes, never into the code of a function; it uses a stack, and walking
/// visitors for the initialization code, instead of recursion. A class declared in the body of an enum entry is like
/// one inside a Java constant body, which has no qualified name: neither it nor its functions have a row. Nor has a
/// class or object without a name (half-written code), unless it is a companion object, nor what is declared inside
/// it.
final class KotlinRows {

    private KotlinRows() {
    }

    /// The method rows of a file, in document order, and the object expressions and local classes whose members are
    /// some of them ([Unnamed]), for their keys.
    record MethodRows(@NotNull List<KtDeclaration> methods, @NotNull Map<KtClassOrObject, Unnamed> unnamed) {
    }

    /// An object expression or a local class that lies outside the code of the method rows: the class with a row,
    /// the enum entry or the file whose code holds it, and its position among the object expressions and local
    /// classes of that code, from 1, in document order (one sequence, nested ones included).
    record Unnamed(@NotNull PsiElement container, int number) {
    }

    /// The declarations with a method row, in document order: functions, secondary constructors, accessors with a
    /// body, the `<init>` rows (each the class itself) and the members of the object expressions and local classes
    /// outside the code of the others.
    static @NotNull List<KtDeclaration> methods(@NotNull KtFile file) {
        return methodRows(file).methods();
    }

    /// The method rows of the file ([#methods]) and the object expressions and local classes that hold some of them.
    static @NotNull MethodRows methodRows(@NotNull KtFile file) {
        final List<KtDeclaration> methods = new ArrayList<>();
        final Map<KtClassOrObject, Unnamed> unnamed = new HashMap<>();
        // the declarations of the file, of the classes with a row and of their enum entries, the innermost on top
        final Deque<Container> stack = new ArrayDeque<>();
        stack.push(new Container(file, declarationsOf(file).iterator(), false));
        while (!stack.isEmpty()) {
            final Container container = stack.peek();
            if (!container.declarations.hasNext()) {
                stack.pop();
                continue;
            }
            final KtDeclaration declaration = container.declarations.next();
            if (declaration instanceof KtClassOrObject aClass) {
                if (!container.inEntry && hasRow(aClass)) {
                    final Container inner = new Container(aClass, aClass.getDeclarations().iterator(),
                            aClass instanceof KtEnumEntry);
                    addHeaderRows(aClass, inner, methods, unnamed);
                    stack.push(inner);
                }
            } else {
                addRows(declaration, container, methods, unnamed);
            }
        }
        return new MethodRows(methods, unnamed);
    }

    /// The classes, objects and interfaces with a qualified name, nested ones first; enum entries are left out.
    static @NotNull List<KtClassOrObject> classes(@NotNull KtFile file) {
        final List<KtClassOrObject> classes = new ArrayList<>();
        // a class is added when its iterator is popped, after the classes nested in it
        final Deque<Iterator<KtDeclaration>> stack = new ArrayDeque<>();
        final Deque<KtClassOrObject> owners = new ArrayDeque<>();
        stack.push(declarationsOf(file).iterator());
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

    /// The declarations with a method row whose code is that of the class, in document order: those it declares
    /// ([#declaredMethodsOf]) and the members of the object expressions and local classes of its initialization code.
    /// What `class.wmc` and the like add up. Those of its enum entries and of its nested classes are left out.
    static @NotNull List<KtDeclaration> methodsOf(@NotNull KtClassOrObject aClass) {
        final List<KtDeclaration> methods = new ArrayList<>();
        final Map<KtClassOrObject, Unnamed> unnamed = new HashMap<>();
        final Container container = new Container(aClass, aClass.getDeclarations().iterator(), false);
        addHeaderRows(aClass, container, methods, unnamed);
        while (container.declarations.hasNext()) {
            final KtDeclaration declaration = container.declarations.next();
            if (!(declaration instanceof KtClassOrObject)) {
                addRows(declaration, container, methods, unnamed);
            }
        }
        return methods;
    }

    /// The method rows that the class declares, in document order: its `<init>` row, if it has one, and its functions,
    /// secondary constructors and accessors with a body; not the members of its object expressions and local
    /// classes, of its enum entries or of its nested classes.
    static @NotNull List<KtDeclaration> declaredMethodsOf(@NotNull KtClassOrObject aClass) {
        final List<KtDeclaration> methods = new ArrayList<>();
        if (hasInitRow(aClass)) {
            methods.add(aClass);
        }
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            addMethodRows(declaration, methods);
        }
        return methods;
    }

    /// Whether the file has a file class row: it declares a top-level function or property, so that Java sees a class
    /// for them (`p.UtilsKt`, or the name of `@file:JvmName`); a script, also a statement. The same test gives the
    /// file class its node of the dependency graph ([KotlinGraph#nodes]).
    static boolean hasFileClassRow(@NotNull KtFile file) {
        return !topLevelCode(file).isEmpty();
    }

    /// The top-level functions and properties of the file, and the destructuring declarations (`val (a, b) = f()`)
    /// and statements of a script, in document order: the code of its file class.
    static @NotNull List<KtDeclaration> topLevelCode(@NotNull KtFile file) {
        final List<KtDeclaration> code = new ArrayList<>();
        for (final KtDeclaration declaration : declarationsOf(file)) {
            if (declaration instanceof KtNamedFunction || declaration instanceof KtProperty
                    || declaration instanceof KtDestructuringDeclaration
                    || declaration instanceof KtScriptInitializer) {
                code.add(declaration);
            }
        }
        return code;
    }

    /// The top-level declarations of the file, in document order: those of the file, or, for a script, those of its
    /// body, the statements included (each a `KtScriptInitializer`).
    static @NotNull List<KtDeclaration> declarationsOf(@NotNull KtFile file) {
        final KtScript script = file.getScript();
        return script == null ? file.getDeclarations() : script.getDeclarations();
    }

    /// Whether the element holds the top-level declarations of a file: the file, or the body of a script.
    static boolean isTopLevelContainer(@Nullable PsiElement element) {
        return element instanceof KtFile
                || element instanceof KtBlockExpression && element.getParent() instanceof KtScript;
    }

    /// The declarations with a method row whose code is that of the file class, in document order: those it declares
    /// ([#declaredFileClassMethodsOf]) and the members of the object expressions and local classes of the
    /// initializers and delegates of the top-level properties. What the `class.wmc` of the file class and the like add
    /// up, as [#methodsOf] for a class.
    static @NotNull List<KtDeclaration> fileClassMethodsOf(@NotNull KtFile file) {
        final List<KtDeclaration> methods = new ArrayList<>();
        final Map<KtClassOrObject, Unnamed> unnamed = new HashMap<>();
        final Container container = new Container(file, declarationsOf(file).iterator(), false);
        while (container.declarations.hasNext()) {
            final KtDeclaration declaration = container.declarations.next();
            if (!(declaration instanceof KtClassOrObject)) {
                addRows(declaration, container, methods, unnamed);
            }
        }
        return methods;
    }

    /// The method rows that the file class declares, in document order: the top-level functions and the accessors
    /// with a body of the top-level properties.
    static @NotNull List<KtDeclaration> declaredFileClassMethodsOf(@NotNull KtFile file) {
        final List<KtDeclaration> methods = new ArrayList<>();
        for (final KtDeclaration declaration : topLevelCode(file)) {
            addMethodRows(declaration, methods);
        }
        return methods;
    }

    /// Whether the class has an `<init>` row: it is neither an interface, an annotation class nor an enum entry, and
    /// its primary constructor is written or it has initialization code ([#initializationOf]). Whether the class
    /// has a class row is for the caller to know.
    static boolean hasInitRow(@NotNull KtClassOrObject aClass) {
        return !(aClass instanceof KtEnumEntry) && !isInterface(aClass) && !isAnnotation(aClass)
                && !initializationOf(aClass).isEmpty();
    }

    /// Whether the declaration of a method row is that of an `<init>` row: the class itself.
    static boolean isInitRow(@NotNull PsiElement method) {
        return method instanceof KtClassOrObject;
    }

    /// The pieces of the initialization code of the class, in document order: its primary constructor if written,
    /// the supertype calls with arguments and the delegations (`I by d`) of its header, its `init` blocks and the
    /// properties of its body with an initializer, a delegate or an explicit backing field with an initializer
    /// ([#fieldInitializerOf]) that are not `const`.
    static @NotNull List<KtElement> initializationOf(@NotNull KtClassOrObject aClass) {
        final List<KtElement> pieces = new ArrayList<>();
        final KtPrimaryConstructor primary = aClass.getPrimaryConstructor();
        if (primary != null) {
            pieces.add(primary);
        }
        for (final KtSuperTypeListEntry entry : aClass.getSuperTypeListEntries()) {
            if (entry instanceof KtSuperTypeCallEntry call && !call.getValueArguments().isEmpty()
                    || entry instanceof KtDelegatedSuperTypeEntry) {
                pieces.add(entry);
            }
        }
        for (final KtDeclaration declaration : aClass.getDeclarations()) {
            if (declaration instanceof KtAnonymousInitializer || declaration instanceof KtProperty property
                    && (property.hasInitializer() || property.hasDelegate() || fieldInitializerOf(property) != null)
                    && !property.hasModifier(KtTokens.CONST_KEYWORD)) {
                pieces.add(declaration);
            }
        }
        return pieces;
    }

    /// The initializer of the explicit backing field of the property (`val city: State` with `field = Mutable()`), or
    /// `null` if it has none.
    static @Nullable KtExpression fieldInitializerOf(@NotNull KtProperty property) {
        final KtBackingField field = property.getFieldDeclaration();
        return field == null ? null : field.getInitializer();
    }

    /// Whether the element is a member that is a method of the kind of the rows ([#isMethodKind]) of the body of a
    /// class: a named function or an accessor with a body of a property of a class body, or a secondary constructor.
    /// Inside the initialization code of a class, these are the members of its object expressions and local classes,
    /// which have rows of their own.
    static boolean isMemberMethod(@NotNull PsiElement element) {
        if (!isMethodKind(element)) {
            return false;
        }
        return switch (element) {
            case KtNamedFunction function -> function.getParent() instanceof KtClassBody;
            case KtPropertyAccessor accessor -> accessor.getParent() instanceof KtProperty property
                    && property.getParent() instanceof KtClassBody;
            default -> true;
        };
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
    /// of methods takes every one that is not inside a function, never what is declared inside one).
    static boolean isMethodKind(@NotNull PsiElement element) {
        return switch (element) {
            // a function without a name is only in code still being written
            case KtNamedFunction function -> function.getName() != null;
            case KtSecondaryConstructor ignored -> true;
            case KtPropertyAccessor accessor -> accessor.hasBody();
            default -> false;
        };
    }

    // The declarations of the file, of a class with a row or of an enum entry being walked, and the object
    // expressions and local classes of their code numbered so far
    private static final class Container {

        private final PsiElement element;
        private final Iterator<KtDeclaration> declarations;
        // that of an enum entry, whose nested classes have no row
        private final boolean inEntry;
        private int unnamed = 0;

        Container(PsiElement element, Iterator<KtDeclaration> declarations, boolean inEntry) {
            this.element = element;
            this.declarations = declarations;
            this.inEntry = inEntry;
        }
    }

    // What the header of a class with a row or of an enum entry adds: the `<init>` row of a class, and the members of
    // the object expressions and local classes of its primary constructor and supertype list (of the arguments of an
    // entry)
    private static void addHeaderRows(KtClassOrObject aClass, Container container, List<KtDeclaration> methods,
                                      Map<KtClassOrObject, Unnamed> unnamed) {
        if (aClass instanceof KtEnumEntry entry) {
            addUnnamedRows(entry.getInitializerList(), container, methods, unnamed);
            return;
        }
        if (hasInitRow(aClass)) {
            methods.add(aClass);
        }
        addUnnamedRows(aClass.getPrimaryConstructor(), container, methods, unnamed);
        addUnnamedRows(aClass.getSuperTypeList(), container, methods, unnamed);
    }

    // What a declaration of the file, of a class body or of an enum entry body adds: itself, if it is a method; the
    // accessors with a body of a property; and the members of the object expressions and local classes of the
    // initializer (of a property, of its explicit backing field or of a destructuring declaration), the delegate or the
    // init block, which come before the accessors
    private static void addRows(KtDeclaration declaration, Container container, List<KtDeclaration> methods,
                                Map<KtClassOrObject, Unnamed> unnamed) {
        if (declaration instanceof KtProperty property) {
            addUnnamedRows(property.getInitializer(), container, methods, unnamed);
            addUnnamedRows(property.getDelegate(), container, methods, unnamed);
            addUnnamedRows(fieldInitializerOf(property), container, methods, unnamed);
        } else if (declaration instanceof KtDestructuringDeclaration destructuring) {
            addUnnamedRows(destructuring.getInitializer(), container, methods, unnamed);
        } else if (declaration instanceof KtAnonymousInitializer initializer) {
            addUnnamedRows(initializer.getBody(), container, methods, unnamed);
        }
        addMethodRows(declaration, methods);
    }

    // The members of the object expressions and local classes in the code, outside the members themselves, each
    // object expression and local class numbered in its container
    private static void addUnnamedRows(@Nullable PsiElement code, Container container, List<KtDeclaration> methods,
                                       Map<KtClassOrObject, Unnamed> unnamed) {
        if (code == null) {
            return;
        }
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (isMemberMethod(element)) {
                    methods.add((KtDeclaration) element);
                    return;
                }
                if (element instanceof KtClassOrObject aClass) {
                    unnamed.put(aClass, new Unnamed(container.element, ++container.unnamed));
                }
                super.visitElement(element);
            }
        });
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
