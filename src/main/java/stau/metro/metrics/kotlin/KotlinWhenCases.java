package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiEnumConstant;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.search.searches.DirectClassInheritorsSearch;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCallableDeclaration;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstantExpression;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNullableType;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPsiUtil;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtSuperTypeListEntry;
import org.jetbrains.kotlin.psi.KtTypeAlias;
import org.jetbrains.kotlin.psi.KtTypeElement;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtUserType;
import org.jetbrains.kotlin.psi.KtWhenCondition;
import org.jetbrains.kotlin.psi.KtWhenConditionIsPattern;
import org.jetbrains.kotlin.psi.KtWhenConditionWithExpression;
import org.jetbrains.kotlin.psi.KtWhenEntry;
import org.jetbrains.kotlin.psi.KtWhenExpression;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// Whether the entries of a `when` with a subject cover every value of it, decided from the tree and the names that
/// the entries resolve to ([KotlinTargets]), without the Analysis API: the answer of [KotlinTypes#isExhaustive] when
/// the compiler's one is not available.
///
/// An entry with a guard covers nothing. The other entries cover the constants `true`, `false` and `null` that they
/// name, the enum entries and objects that they name, and the classes of their `is` conditions (not of `!is`). The
/// subject's type is its written type: that of the subject variable, or of the property, parameter or function that
/// the subject names. A nullable type needs `null` covered. A class is covered when it is named, when it is an enum
/// whose entries are all named, or when it is sealed and each of its direct subclasses is covered; `Boolean` is covered
/// by `true` and `false`. When the subject has no written type, the `when` is exhaustive if `true` and `false` are
/// both covered, or if the enum of a named entry, or a sealed supertype of a covered class, is covered.
///
/// It sees no smart cast: a subject written as `Any` that a check before the `when` narrows to a sealed type is not
/// covered by the subclasses of that type.
final class KotlinWhenCases {

    private KotlinWhenCases() {
    }

    /// Whether the `when` has an `else`, or a subject whose every value its entries cover.
    static boolean coverEveryValue(@NotNull KtWhenExpression expression) {
        final KtProperty variable = expression.getSubjectVariable();
        final KtExpression subject = expression.getSubjectExpression();
        if (variable == null && subject == null) {
            return false;
        }
        final Cases cases = new Cases();
        for (final KtWhenEntry entry : expression.getEntries()) {
            if (entry.isElse()) {
                return true;
            }
            if (entry.getGuard() == null) {
                for (final KtWhenCondition condition : entry.getConditions()) {
                    cases.add(condition);
                }
            }
        }
        final KtTypeReference type = variable != null && variable.getTypeReference() != null
                ? variable.getTypeReference()
                : writtenTypeOf(variable != null ? variable.getInitializer() : subject);
        if (type != null) {
            final KtTypeElement element = type.getTypeElement();
            if (element instanceof KtNullableType && !cases.nullValue) {
                return false;
            }
            if (isBoolean(type)) {
                return cases.trueValue && cases.falseValue;
            }
            for (final PsiElement aClass : classesOf(type)) {
                if (cases.cover(aClass)) {
                    return true;
                }
            }
            return false;
        }
        if (cases.trueValue && cases.falseValue) {
            return true;
        }
        for (final PsiElement candidate : cases.candidates()) {
            if (cases.cover(candidate)) {
                return true;
            }
        }
        return false;
    }

    /// The class of the type of the subject of the `when`, by the rule of the cases: the class of its written type (that
    /// of the subject variable, or of the property, parameter or function that the subject names), or, without one,
    /// the enum of an enum entry that the entries name, or else the nearest sealed supertype shared by every class that
    /// they name; `null` without a subject or when none is found. The answer of [KotlinTypes#subjectClass] when the
    /// compiler's one is not available; it sees no smart cast.
    static @Nullable PsiElement subjectClass(@NotNull KtWhenExpression expression) {
        final KtProperty variable = expression.getSubjectVariable();
        final KtExpression subject = expression.getSubjectExpression();
        if (variable == null && subject == null) {
            return null;
        }
        final KtTypeReference type = variable != null && variable.getTypeReference() != null
                ? variable.getTypeReference()
                : writtenTypeOf(variable != null ? variable.getInitializer() : subject);
        if (type != null) {
            final List<PsiElement> classes = classesOf(type);
            return classes.isEmpty() ? null : classes.getFirst();
        }
        final Cases cases = new Cases();
        for (final KtWhenEntry entry : expression.getEntries()) {
            for (final KtWhenCondition condition : entry.getConditions()) {
                cases.add(condition);
            }
        }
        return cases.subject();
    }

    // The written type of what the expression names: a property, a parameter or a function; `null` if none, or if there
    // is no expression yet (`when (val c) { }`)
    private static @Nullable KtTypeReference writtenTypeOf(@Nullable KtExpression expression) {
        if (expression == null) {
            return null;
        }
        KtExpression named = KtPsiUtil.safeDeparenthesize(expression);
        if (named instanceof KtQualifiedExpression qualified) {
            named = qualified.getSelectorExpression();
        }
        if (named instanceof KtCallExpression call) {
            named = call.getCalleeExpression();
        }
        if (named == null) {
            return null;
        }
        for (final PsiElement target : KotlinTargets.of(named)) {
            if (target instanceof KtCallableDeclaration declaration && declaration.getTypeReference() != null) {
                return declaration.getTypeReference();
            }
        }
        return null;
    }

    private static boolean isBoolean(KtTypeReference type) {
        final KtUserType user = userType(type);
        if (user == null || user.getReferenceExpression() == null) {
            return false;
        }
        final List<PsiElement> targets = KotlinTargets.of(user.getReferenceExpression());
        if (targets.isEmpty()) {
            return user.getQualifier() == null && "Boolean".equals(user.getReferencedName());
        }
        for (final PsiElement target : targets) {
            final String name = qualifiedName(target);
            if ("kotlin.Boolean".equals(name) || "java.lang.Boolean".equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable KtUserType userType(KtTypeReference type) {
        KtTypeElement element = type.getTypeElement();
        while (element instanceof KtNullableType nullable) {
            element = nullable.getInnerType();
        }
        return element instanceof KtUserType user ? user : null;
    }

    /// The qualified name of a class of Kotlin or of Java; `null` for a local class and for anything else.
    static @Nullable String qualifiedName(@Nullable PsiElement target) {
        if (target instanceof KtClassOrObject aClass) {
            final FqName name = aClass.getFqName();
            return name == null ? null : name.asString();
        }
        return target instanceof PsiClass aClass ? aClass.getQualifiedName() : null;
    }

    // The classes that the type names, by their navigation element; a type alias stands for its type
    private static @NotNull List<PsiElement> classesOf(@Nullable KtTypeReference type) {
        final List<PsiElement> classes = new ArrayList<>();
        final Set<PsiElement> aliases = new HashSet<>();
        final Deque<KtTypeReference> pending = new ArrayDeque<>();
        if (type != null) {
            pending.push(type);
        }
        while (!pending.isEmpty()) {
            final KtUserType user = userType(pending.pop());
            if (user == null || user.getReferenceExpression() == null) {
                continue;
            }
            for (final PsiElement target : KotlinTargets.of(user.getReferenceExpression())) {
                if (target instanceof KtTypeAlias alias) {
                    if (aliases.add(alias) && alias.getTypeReference() != null) {
                        pending.push(alias.getTypeReference());
                    }
                } else if (target instanceof KtClassOrObject || target instanceof PsiClass) {
                    classes.add(target.getNavigationElement());
                }
            }
        }
        return classes;
    }

    // What the entries cover, and whether a class is covered
    private static final class Cases {

        private final Set<PsiElement> named = new LinkedHashSet<>();
        private boolean trueValue;
        private boolean falseValue;
        private boolean nullValue;

        void add(KtWhenCondition condition) {
            if (condition instanceof KtWhenConditionIsPattern pattern && !pattern.isNegated()) {
                final KtTypeReference type = pattern.getTypeReference();
                if (type != null) {
                    named.addAll(classesOf(type));
                    nullValue |= type.getTypeElement() instanceof KtNullableType;
                }
            } else if (condition instanceof KtWhenConditionWithExpression withExpression
                    && withExpression.getExpression() != null) {
                KtExpression value = KtPsiUtil.safeDeparenthesize(withExpression.getExpression());
                if (value instanceof KtConstantExpression constant) {
                    switch (constant.getText()) {
                        case "true" -> trueValue = true;
                        case "false" -> falseValue = true;
                        case "null" -> nullValue = true;
                        default -> {
                        }
                    }
                    return;
                }
                if (value instanceof KtQualifiedExpression qualified) {
                    value = qualified.getSelectorExpression();
                }
                if (value != null) {
                    for (final PsiElement target : KotlinTargets.of(value)) {
                        if (target instanceof KtEnumEntry || target instanceof PsiEnumConstant
                                || target instanceof KtClassOrObject || target instanceof PsiClass) {
                            named.add(target.getNavigationElement());
                        }
                    }
                }
            }
        }

        // The classes that a when without a written subject type may be over: the enum of each named entry and the
        // sealed supertypes of each named class
        List<PsiElement> candidates() {
            final Set<PsiElement> candidates = new LinkedHashSet<>();
            final Deque<PsiElement> pending = new ArrayDeque<>();
            for (final PsiElement element : named) {
                if (element instanceof KtEnumEntry entry) {
                    final KtClass owner = PsiTreeUtil.getParentOfType(entry, KtClass.class);
                    if (owner != null) {
                        candidates.add(owner);
                    }
                } else if (element instanceof PsiEnumConstant constant) {
                    if (constant.getContainingClass() != null) {
                        candidates.add(constant.getContainingClass().getNavigationElement());
                    }
                } else {
                    pending.push(element);
                }
            }
            final Set<PsiElement> seen = new HashSet<>();
            while (!pending.isEmpty()) {
                for (final PsiElement superClass : supertypesOf(pending.pop())) {
                    if (seen.add(superClass) && isSealed(superClass)) {
                        candidates.add(superClass);
                        pending.push(superClass);
                    }
                }
            }
            return new ArrayList<>(candidates);
        }

        // The class that a when without a written subject type is over: the enum of a named entry, or else the nearest
        // sealed supertype of the first named class that is a supertype of every other named class; null if none
        @Nullable PsiElement subject() {
            final List<PsiElement> classes = new ArrayList<>();
            for (final PsiElement element : named) {
                if (element instanceof KtEnumEntry entry) {
                    return PsiTreeUtil.getParentOfType(entry, KtClass.class);
                }
                if (element instanceof PsiEnumConstant constant) {
                    final PsiClass owner = constant.getContainingClass();
                    return owner == null ? null : owner.getNavigationElement();
                }
                classes.add(element);
            }
            if (classes.isEmpty()) {
                return null;
            }
            final List<PsiElement> shared = sealedSupertypesOf(classes.getFirst());
            for (final PsiElement other : classes.subList(1, classes.size())) {
                shared.retainAll(sealedSupertypesOf(other));
            }
            return shared.isEmpty() ? null : shared.getFirst();
        }

        boolean cover(PsiElement aClass) {
            return cover(aClass, new HashSet<>());
        }

        private boolean cover(PsiElement aClass, Set<PsiElement> visiting) {
            if (named.contains(aClass)) {
                return true;
            }
            if (!visiting.add(aClass)) {
                return false;
            }
            if (aClass instanceof KtClass kotlin && kotlin.isEnum()) {
                for (final KtDeclaration declaration : kotlin.getDeclarations()) {
                    if (declaration instanceof KtEnumEntry entry && !named.contains(entry)) {
                        return false;
                    }
                }
                return true;
            }
            if (aClass instanceof PsiClass java && java.isEnum()) {
                for (final PsiField field : java.getFields()) {
                    if (field instanceof PsiEnumConstant && !named.contains(field.getNavigationElement())) {
                        return false;
                    }
                }
                return true;
            }
            if (!isSealed(aClass)) {
                return false;
            }
            final List<PsiElement> inheritors = directInheritorsOf(aClass);
            if (inheritors == null) {
                return false;
            }
            for (final PsiElement inheritor : inheritors) {
                if (!cover(inheritor, visiting)) {
                    return false;
                }
            }
            return true;
        }
    }

    // The sealed supertypes of the class, at any depth through sealed classes, the nearest first
    private static List<PsiElement> sealedSupertypesOf(PsiElement aClass) {
        final List<PsiElement> sealed = new ArrayList<>();
        final Set<PsiElement> seen = new HashSet<>();
        final Deque<PsiElement> pending = new ArrayDeque<>();
        pending.add(aClass);
        while (!pending.isEmpty()) {
            for (final PsiElement superClass : supertypesOf(pending.poll())) {
                if (seen.add(superClass) && isSealed(superClass)) {
                    sealed.add(superClass);
                    pending.add(superClass);
                }
            }
        }
        return sealed;
    }

    private static boolean isSealed(PsiElement aClass) {
        return aClass instanceof KtClass kotlin ? kotlin.hasModifier(KtTokens.SEALED_KEYWORD)
                : aClass instanceof PsiClass java && java.hasModifierProperty(PsiModifier.SEALED);
    }

    // The direct supertypes of the class, by their navigation element
    private static List<PsiElement> supertypesOf(PsiElement aClass) {
        final List<PsiElement> supertypes = new ArrayList<>();
        if (aClass instanceof KtClassOrObject kotlin) {
            for (final KtSuperTypeListEntry entry : kotlin.getSuperTypeListEntries()) {
                supertypes.addAll(classesOf(entry.getTypeReference()));
            }
        } else if (aClass instanceof PsiClass java) {
            for (final PsiClass superClass : java.getSupers()) {
                supertypes.add(superClass.getNavigationElement());
            }
        }
        return supertypes;
    }

    // The direct subclasses of a sealed class, by their navigation element; `null` when they cannot be searched (a
    // Kotlin class of a compiled file)
    private static @Nullable List<PsiElement> directInheritorsOf(PsiElement aClass) {
        final PsiClass searched;
        if (aClass instanceof KtClassOrObject kotlin) {
            searched = kotlin.getContainingFile() instanceof KtFile file && !file.isCompiled()
                    ? KotlinGraph.nodes(file).get(kotlin) : null;
        } else {
            searched = aClass instanceof PsiClass java ? java : null;
        }
        if (searched == null) {
            return null;
        }
        final List<PsiElement> inheritors = new ArrayList<>();
        for (final PsiClass inheritor : DirectClassInheritorsSearch.search(searched).findAll()) {
            inheritors.add(inheritor.getNavigationElement());
        }
        return inheritors;
    }
}
