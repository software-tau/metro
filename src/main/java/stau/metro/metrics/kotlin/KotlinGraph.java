package stau.metro.metrics.kotlin;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.psi.CommonClassNames;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.InheritanceUtil;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.ExceptionUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.asJava.KotlinAsJavaSupport;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtTypeAlias;
import org.jetbrains.kotlin.psi.KtTypeParameter;
import org.jetbrains.kotlin.psi.KtTypeReference;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The classes of a Kotlin file in the dependency graph: the `PsiClass` that Java sees for each class with a row
/// ([KotlinRows#classes], annotation classes included) and for the file class, if the file has top-level functions or
/// properties (see "El grafo en Kotlin" of the design). They come from the platform only: `KtFile.getClasses()` and
/// `getInnerClasses()`, matched with their declaration by `getNavigationElement()`.
///
/// A companion object has its own `PsiClass`, which Java sees as a nested class and which keeps the size of the
/// companion; but in the dependency graph it is part of its class ([#ownerOf], [#dependencyNodeOf]), as the static
/// members of a Java class are, so that the two form no cycle and a member of the companion is of the class, whether
/// Kotlin or Java code uses it.
final class KotlinGraph {

    private static final Logger LOG = Logger.getInstance(KotlinGraph.class);

    private KotlinGraph() {
    }

    /// The nodes of the file by declaration (the `KtFile` itself for the file class), from `KtFile.getClasses()`
    /// and `getInnerClasses()`, matched by `getNavigationElement()`; in the order of that walk. Kept until the PSI
    /// changes.
    static @NotNull Map<PsiElement, PsiClass> nodes(@NotNull KtFile file) {
        return CachedValuesManager.getCachedValue(file, () -> CachedValueProvider.Result.create(
                Collections.unmodifiableMap(computeNodes(file)), PsiModificationTracker.MODIFICATION_COUNT));
    }

    /// The `PsiClass` that Java sees for each class of the file that has no row and so no node, in document order: the
    /// object expressions, the local classes, the enum entries with a body and what is declared inside them. Java asks
    /// the compiler for the function that contains one, which can overflow the stack on an expression of thousands of
    /// operands: that class is then left out, with a warning, and the rest of the file counts. Kept until the PSI
    /// changes.
    static @NotNull List<PsiClass> unnamedClasses(@NotNull KtFile file) {
        return List.copyOf(unnamed(file).values());
    }

    // The classes of unnamedClasses by declaration
    private static Map<PsiElement, PsiClass> unnamed(KtFile file) {
        return CachedValuesManager.getCachedValue(file, () -> CachedValueProvider.Result.create(
                Collections.unmodifiableMap(computeUnnamedClasses(file)),
                PsiModificationTracker.MODIFICATION_COUNT));
    }

    /// The class that Java sees for a class of a source file, with a node or without it ([#unnamedClasses]), or for the
    /// file, its file class; `null` without one.
    static @Nullable PsiClass classOf(@NotNull KtElement declaration) {
        final PsiClass node = nodes(declaration.getContainingKtFile()).get(declaration);
        return node != null ? node : unnamed(declaration.getContainingKtFile()).get(declaration);
    }

    /// The classes and interfaces that one of the [#unnamedClasses] extends, directly or not, as Java sees them. Java
    /// is asked, or the compiler if the class that Java sees leaves some supertype out ([#hasEverySupertype]).
    static @NotNull List<PsiClass> superclassesOf(@NotNull PsiClass unnamed) {
        if (!(unnamed.getNavigationElement() instanceof KtClassOrObject declaration)
                || hasEverySupertype(unnamed, declaration)) {
            final Set<PsiClass> superclasses = new LinkedHashSet<>();
            InheritanceUtil.getSuperClasses(unnamed, superclasses, true);
            return List.copyOf(superclasses);
        }
        final List<PsiClass> superclasses = new ArrayList<>();
        for (final PsiElement superclass : KotlinTypes.superclasses(declaration)) {
            if (superclass instanceof PsiClass java) {
                superclasses.add(java);
            } else if (superclass.getContainingFile() instanceof KtFile file && !file.isCompiled()
                    && KotlinFiles.hasJavaView(file)) {
                final PsiClass node = nodes(file).get(superclass);
                final PsiClass seen = node != null ? node : unnamed(file).get(superclass);
                if (seen != null) {
                    superclasses.add(seen);
                }
            }
        }
        return superclasses;
    }

    /// The class that Java sees for the class whose member the declaration is, or for the class itself, with a node
    /// ([#nodes]) or without a name ([#unnamedClasses]); `null` for a top-level declaration and for one of a compiled
    /// file or of a script.
    static @Nullable PsiClass classSeenOf(@NotNull KtDeclaration declaration) {
        final KtClassOrObject aClass = PsiTreeUtil.getParentOfType(declaration, KtClassOrObject.class, false);
        if (aClass == null || !(declaration.getContainingFile() instanceof KtFile file) || file.isCompiled()
                || file.isScript()) {
            return null;
        }
        final PsiClass node = nodes(file).get(aClass);
        return node != null ? node : unnamed(file).get(aClass);
    }

    /// Whether the class that Java sees of an object expression or of a local class has every supertype written in its
    /// declaration: that of an object expression has the first one only, and in both a local class that they extend is
    /// missing.
    static boolean hasEverySupertype(@NotNull PsiClass unnamed, @NotNull KtClassOrObject declaration) {
        int seen = 0;
        for (final PsiClass superclass : unnamed.getSupers()) {
            if (!CommonClassNames.JAVA_LANG_OBJECT.equals(superclass.getQualifiedName())) {
                seen++;
            }
        }
        return seen >= declaration.getSuperTypeListEntries().size();
    }

    /// The node whose code the Kotlin element is: that of the nearest enclosing class with a node (the element
    /// itself, if it is one), else the file class of its file; `null` for an element of a compiled file, of a script
    /// or of a file without that node.
    static @Nullable PsiClass nodeOf(@NotNull PsiElement element) {
        final PsiFile containingFile = element.getContainingFile();
        if (!(containingFile instanceof KtFile file) || file.isCompiled() || file.isScript()) {
            return null;
        }
        final Map<PsiElement, PsiClass> nodes = nodes(file);
        for (PsiElement parent = element; parent != null && parent != file; parent = parent.getParent()) {
            if (parent instanceof KtClassOrObject) {
                final PsiClass node = nodes.get(parent);
                if (node != null) {
                    return node;
                }
            }
        }
        return nodes.get(file);
    }

    /// The class whose part the declaration is in the dependency graph and in the cohesion: for a companion object,
    /// the class that declares it; for any other class, the class itself.
    static @NotNull KtClassOrObject ownerOf(@NotNull KtClassOrObject aClass) {
        if (aClass instanceof KtObjectDeclaration object && object.isCompanion()
                && PsiTreeUtil.getParentOfType(object, KtClassOrObject.class) instanceof KtClassOrObject owner) {
            return owner;
        }
        return aClass;
    }

    /// The node of the dependency graph that a class of a Kotlin source file is part of: for the `PsiClass` of a
    /// companion object, the node of its class ([#ownerOf]), if that class has one; for any other class, the class
    /// itself.
    static @NotNull PsiClass dependencyNodeOf(@NotNull PsiClass aClass) {
        if (aClass.getNavigationElement() instanceof KtObjectDeclaration object && object.isCompanion()
                && object.getContainingFile() instanceof KtFile file && !file.isCompiled() && !file.isScript()) {
            final PsiClass node = nodes(file).get(ownerOf(object));
            if (node != null) {
                return node;
            }
        }
        return aClass;
    }

    /// The method that Java sees for a function or a secondary constructor: the first method of its node whose
    /// `getNavigationElement()` is the declaration; for an `<init>` row (the class, [KotlinRows#isInitRow]), the
    /// first constructor of the node of the class whose `getNavigationElement()` is its primary constructor if
    /// written, else the class (the constructor nobody wrote). `null` for an accessor and for a declaration without
    /// one (a function that the light classes leave out, see [KotlinHiddenFunctions]; a function of an enum entry body
    /// or of an object expression; the `<init>` of a class with only secondary constructors).
    static @Nullable PsiMethod methodOf(@NotNull KtDeclaration method) {
        if (method instanceof KtPropertyAccessor) {
            return null;
        }
        final PsiClass node = nodeOf(method);
        if (node == null) {
            return null;
        }
        if (method instanceof KtClassOrObject aClass) {
            final PsiElement declaration = aClass.getPrimaryConstructor() != null
                    ? aClass.getPrimaryConstructor() : aClass;
            for (final PsiMethod candidate : node.getConstructors()) {
                if (candidate.getNavigationElement() == declaration) {
                    return candidate;
                }
            }
            return null;
        }
        for (final PsiMethod candidate : node.getMethods()) {
            if (candidate.getNavigationElement() == method) {
                return candidate;
            }
        }
        return null;
    }

    /// The method that Java sees for a method row: that of [#methodOf] for a function, a constructor or an `<init>` row;
    /// for an accessor with a body, the method of the node of its property whose `getNavigationElement()` is the
    /// property (or the accessor) and that returns `void` if and only if the accessor is the setter. `null` for a
    /// row without one (a member of a value class, a function of an enum entry body).
    static @Nullable PsiMethod rowMethodOf(@NotNull KtDeclaration method) {
        if (!(method instanceof KtPropertyAccessor accessor)) {
            return methodOf(method);
        }
        final PsiClass node = nodeOf(accessor);
        if (node == null) {
            return null;
        }
        final KtProperty property = accessor.getProperty();
        for (final PsiMethod candidate : node.getMethods()) {
            final PsiElement declaration = candidate.getNavigationElement();
            if ((declaration == property || declaration == accessor) && !candidate.isConstructor()
                    && PsiTypes.voidType().equals(candidate.getReturnType()) == accessor.isSetter()) {
                return candidate;
            }
        }
        return null;
    }

    /// The class of the graph that a target of a reference belongs to, by the table "Qué es una dependencia":
    /// a Java class is itself, a Java member its class, a Kotlin declaration its [#nodeOf]; a type alias gives
    /// those of the type it names; a package, a type parameter or a compiled target, none.
    static @NotNull List<PsiClass> classesOf(@NotNull PsiElement target) {
        return classesOf(target, new HashSet<>());
    }

    // `aliases` holds the type aliases being expanded, so that an alias that names itself ends
    private static List<PsiClass> classesOf(PsiElement target, Set<KtTypeAlias> aliases) {
        if (target instanceof PsiCompiledElement) {
            return List.of();
        }
        return switch (target) {
            case KtTypeAlias alias -> aliasClasses(alias, aliases);
            case KtTypeParameter ignored -> List.of();
            case KtElement kotlin -> single(nodeOf(kotlin));
            case PsiTypeParameter ignored -> List.of();
            case PsiClass aClass -> List.of(aClass);
            case PsiMember member -> single(member.getContainingClass());
            default -> List.of();
        };
    }

    private static List<PsiClass> single(@Nullable PsiClass aClass) {
        return (aClass == null || aClass instanceof PsiCompiledElement) ? List.of() : List.of(aClass);
    }

    // The classes of the targets of every reference of the type that the alias names, type arguments included
    private static List<PsiClass> aliasClasses(KtTypeAlias alias, Set<KtTypeAlias> aliases) {
        final KtTypeReference type = alias.getTypeReference();
        if (type == null || !aliases.add(alias)) {
            return List.of();
        }
        final Set<PsiClass> classes = new LinkedHashSet<>();
        type.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (KotlinTargets.canHaveReferences(element)) {
                    for (final PsiElement target : KotlinTargets.of(element)) {
                        classes.addAll(classesOf(target, aliases));
                    }
                }
                super.visitElement(element);
            }
        });
        aliases.remove(alias);
        return new ArrayList<>(classes);
    }

    private static Map<PsiElement, PsiClass> computeUnnamedClasses(KtFile file) {
        final Set<KtClassOrObject> rows = new HashSet<>(KotlinRows.classes(file));
        final Map<PsiElement, PsiClass> unnamed = new LinkedHashMap<>();
        file.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtClassOrObject aClass && !rows.contains(aClass)) {
                    final PsiClass seen = classSeenByJava(aClass);
                    if (seen != null) {
                        unnamed.put(aClass, seen);
                    }
                }
                super.visitElement(element);
            }
        });
        return unnamed;
    }

    // `null` for an enum entry without a body, and for a class whose members the compiler cannot give
    private static @Nullable PsiClass classSeenByJava(KtClassOrObject aClass) {
        try {
            final PsiClass seen = KotlinAsJavaSupport.getInstance(aClass.getProject()).getLightClass(aClass, null);
            if (seen != null) {
                seen.getMethods(); // the first question that needs the compiler: the class keeps the answer
            }
            return seen;
        } catch (RuntimeException | StackOverflowError e) {
            if (!ExceptionUtil.causedBy(e, StackOverflowError.class)) {
                throw e;
            }
            LOG.warn("A class without a name of " + aClass.getContainingKtFile().getVirtualFile()
                    + " is not counted: asking for its methods overflowed the stack");
            return null;
        }
    }

    private static Map<PsiElement, PsiClass> computeNodes(KtFile file) {
        final Set<KtClassOrObject> rows = new HashSet<>(KotlinRows.classes(file));
        final Map<PsiElement, PsiClass> nodes = new LinkedHashMap<>();
        final Deque<PsiClass> pending = new ArrayDeque<>(List.of(file.getClasses()));
        while (!pending.isEmpty()) {
            final PsiClass aClass = pending.removeFirst();
            final PsiElement declaration = aClass.getNavigationElement();
            if (declaration instanceof KtFile) {
                // the file class: of a multifile class, its declaration may be another of its files
                if (KotlinRows.hasFileClassRow(file)) {
                    nodes.putIfAbsent(file, aClass);
                }
            } else if (declaration instanceof KtClassOrObject row && rows.contains(row)) {
                nodes.putIfAbsent(row, aClass);
                pending.addAll(List.of(aClass.getInnerClasses()));
            }
        }
        return nodes;
    }
}
