package stau.metro.metrics.kotlin;

import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstructor;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtFunctionLiteral;
import org.jetbrains.kotlin.psi.KtModifierListOwner;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedDeclaration;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtNullableType;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtPropertyAccessor;
import org.jetbrains.kotlin.psi.KtPsiUtil;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtSimpleNameExpression;
import org.jetbrains.kotlin.psi.KtTypeAlias;
import org.jetbrains.kotlin.psi.KtTypeElement;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtUserType;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.RowContribution;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.metrics.psi.FileInProgress;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/// The Kotlin idioms of design ([KotlinMetrics#DESIGN_IDIOMS]): the lambdas whose implicit `it` hides that of another
/// lambda, the public mutable state of a class, and the `when` expressions over each sealed or enum type
/// ([KotlinWhenSubjects]). Their definitions are those of the plan (`docs/plans/2026-12-12-kotlin-when-over-type.md`)
/// and of the help. The tree tells the candidates and only those are resolved ([KotlinTargets]); the walks use no
/// recursion.
final class KotlinDesignIdioms {

    private static final String IT = "it";
    private static final String COLLECTIONS = "kotlin.collections";

    // the mutable collection types by the simple name they are written with, each with the qualified names it may
    // resolve to (a type of the standard library, its type alias, or the Java class or interface it maps to); no
    // other written type is resolved
    private static final Map<String, Set<String>> MUTABLE_TYPES = Map.ofEntries(
            mutable("MutableList", COLLECTIONS, "java.util.List"),
            mutable("MutableSet", COLLECTIONS, "java.util.Set"),
            mutable("MutableMap", COLLECTIONS, "java.util.Map"),
            mutable("MutableCollection", COLLECTIONS, "java.util.Collection"),
            mutable("ArrayList", COLLECTIONS, "java.util.ArrayList"),
            mutable("HashMap", COLLECTIONS, "java.util.HashMap"),
            mutable("HashSet", COLLECTIONS, "java.util.HashSet"),
            mutable("LinkedHashMap", COLLECTIONS, "java.util.LinkedHashMap"),
            mutable("LinkedHashSet", COLLECTIONS, "java.util.LinkedHashSet"),
            mutable("ArrayDeque", COLLECTIONS, "java.util.ArrayDeque"),
            Map.entry("LinkedList", Set.of("java.util.LinkedList")),
            Map.entry("TreeMap", Set.of("java.util.TreeMap")),
            Map.entry("TreeSet", Set.of("java.util.TreeSet")));
    // the functions of the standard library that make a mutable collection, by simple name: the factories and the
    // conversions (of a collection, an array or a char sequence, in kotlin.collections or kotlin.text)
    private static final Set<String> MUTABLE_FACTORIES = Set.of("mutableListOf", "mutableSetOf", "mutableMapOf",
            "arrayListOf", "hashMapOf", "hashSetOf", "linkedMapOf", "linkedSetOf", "toMutableList", "toMutableSet",
            "toMutableMap", "toHashSet");

    private KotlinDesignIdioms() {
    }

    private static Map.Entry<String, Set<String>> mutable(String name, String kotlinPackage, String java) {
        return Map.entry(name, Set.of(kotlinPackage + '.' + name, java));
    }

    private static final Map<String, Supplier<LanguageMeasure>> MEASURES = Map.ofEntries(
            Map.entry(KotlinMetrics.METHOD_NESTED_IMPLICIT_IT.getId(), KotlinDesignIdioms::nestedItMeasure),
            Map.entry(KotlinMetrics.CLASS_PUBLIC_MUTABLE_STATE.getId(), KotlinDesignIdioms::publicStateMeasure),
            Map.entry(KotlinMetrics.CLASS_WHEN_OVER_TYPE.getId(),
                    () -> whenOverTypeMeasure(KotlinComputations::isMeasuredClass)),
            Map.entry(KotlinMetrics.INTERFACE_WHEN_OVER_TYPE.getId(),
                    () -> whenOverTypeMeasure(KotlinComputations::isMeasuredInterface)));

    /// A new computation of a design idiom metric for one run, or `null` if the metric is not one of the method, class
    /// or interface design idiom metrics.
    static @Nullable LanguageMeasure measure(@NotNull String metricId) {
        final Supplier<LanguageMeasure> measure = MEASURES.get(metricId);
        return measure == null ? null : measure.get();
    }

    /// `package.public-mutable-state`, `module.public-mutable-state` and `project.public-mutable-state`: every Kotlin
    /// file gives its package, module or project a row, and each of its public mutable properties counts.
    static final RowContribution PUBLIC_MUTABLE_STATE = (file, context, tally) -> {
        tally.addRows(file);
        int properties = 0;
        for (final int count : FileState.of(file, context).byOwner().values()) {
            properties += count;
        }
        if (properties > 0) {
            tally.add(file, properties);
        }
    };

    // ---- nested implicit it

    /// The lambdas of the file that use their implicit `it` inside another lambda that uses its own, so that the inner
    /// `it` hides the outer one. An `it` resolves to the lambda that declares it ([KotlinTargets]), but only the names
    /// `it` that the tree places under two lambdas without a parameter list are worth resolving, together with every
    /// `it` of the outermost of those lambdas: elsewhere no lambda can hide another.
    static @NotNull Set<KtFunctionLiteral> nestedItLambdas(@NotNull KtFile file) {
        // the names `it` under a lambda without parameter list, by the outermost such lambda
        final Map<KtFunctionLiteral, List<KtNameReferenceExpression>> byOutermost = new HashMap<>();
        final Set<KtFunctionLiteral> nesting = new HashSet<>();
        file.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtNameReferenceExpression name && IT.equals(name.getReferencedName())
                        && !isSelector(name)) {
                    KtFunctionLiteral outermost = null;
                    int lambdas = 0;
                    for (PsiElement parent = name.getParent(); parent != null && !(parent instanceof PsiFile);
                         parent = parent.getParent()) {
                        if (parent instanceof KtFunctionLiteral lambda && !lambda.hasParameterSpecification()) {
                            outermost = lambda;
                            lambdas++;
                        }
                    }
                    if (outermost != null) {
                        byOutermost.computeIfAbsent(outermost, key -> new ArrayList<>()).add(name);
                        if (lambdas > 1) {
                            nesting.add(outermost);
                        }
                    }
                }
                super.visitElement(element);
            }
        });
        // the lambdas whose own `it` is used
        final Set<KtFunctionLiteral> users = new HashSet<>();
        for (final KtFunctionLiteral outermost : nesting) {
            for (final KtNameReferenceExpression name : byOutermost.get(outermost)) {
                for (final PsiElement target : KotlinTargets.of(name)) {
                    if (target instanceof KtFunctionLiteral lambda) {
                        users.add(lambda);
                    }
                }
            }
        }
        final Set<KtFunctionLiteral> nested = new HashSet<>();
        for (final KtFunctionLiteral lambda : users) {
            for (PsiElement parent = lambda.getParent(); parent != null && !(parent instanceof PsiFile);
                 parent = parent.getParent()) {
                if (parent instanceof KtFunctionLiteral outer && users.contains(outer)) {
                    nested.add(lambda);
                    break;
                }
            }
        }
        return nested;
    }

    // Whether the name is the selector of a qualified expression (`a.it`), which names a member and not a parameter
    private static boolean isSelector(KtNameReferenceExpression name) {
        return name.getParent() instanceof KtQualifiedExpression qualified && qualified.getSelectorExpression() == name;
    }

    /// `method.nested-implicit-it`: the lambdas of [#nestedItLambdas] in the code of each method row that is not
    /// abstract.
    private static LanguageMeasure nestedItMeasure() {
        return (file, context, out) -> {
            final Set<KtFunctionLiteral> nested = nestedItLambdas((KtFile) file);
            for (final Map.Entry<KtDeclaration, String> row : KotlinComputations.FileRows.of(file, context).methods()
                    .entrySet()) {
                if (!KotlinComputations.isAbstract(row.getKey())) {
                    out.value(row.getValue(), row.getKey(),
                            nested.isEmpty() ? 0 : countIn(KotlinCode.of(row.getKey()), nested));
                }
            }
        };
    }

    // The lambdas of the set inside the code of a method row
    private static int countIn(KotlinCode code, Set<KtFunctionLiteral> lambdas) {
        final int[] count = {0};
        code.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (code.skips(element)) {
                    return;
                }
                if (element instanceof KtFunctionLiteral lambda && lambdas.contains(lambda)) {
                    count[0]++;
                }
                super.visitElement(element);
            }
        });
        return count[0];
    }

    // ---- public mutable state

    /// The public mutable properties of the file ([#isPublicMutable]), by the class row that declares them (a class
    /// that is public all the way up, not an interface nor an annotation class) or by the file for the top-level ones;
    /// those of the companion object of a class, if it is public all the way up, are of that class
    /// ([KotlinComputations#staticStateOwnerOf]). An owner without any is left out.
    static @NotNull Map<PsiElement, Integer> publicStateOf(@NotNull KtFile file) {
        final Map<PsiElement, Integer> byOwner = new HashMap<>();
        for (final KtClassOrObject aClass : KotlinRows.classes(file)) {
            if (!KotlinComputations.isMeasuredClass(aClass) || !isPublicAllTheWay(aClass)) {
                continue;
            }
            int properties = 0;
            for (final KtParameter parameter : aClass.getPrimaryConstructorParameters()) {
                if (parameter.hasValOrVar() && isPublic(parameter)
                        && (parameter.isMutable() || isMutableCollection(parameter.getTypeReference(), null))) {
                    properties++;
                }
            }
            for (final KtDeclaration declaration : aClass.getDeclarations()) {
                if (declaration instanceof KtProperty property && isPublicMutable(property)) {
                    properties++;
                }
            }
            if (properties > 0) {
                byOwner.merge(KotlinComputations.staticStateOwnerOf(aClass), properties, Integer::sum);
            }
        }
        int topLevel = 0;
        for (final KtDeclaration declaration : KotlinRows.topLevelCode(file)) {
            if (declaration instanceof KtProperty property && isPublicMutable(property)) {
                topLevel++;
            }
        }
        if (topLevel > 0) {
            byOwner.put(file, topLevel);
        }
        return byOwner;
    }

    /// Whether any code can change the property: it is public, not abstract nor an extension, and either a `var` whose
    /// setter is public (`private set` is not) or of a mutable collection type ([#isMutableCollection]). Whether the
    /// classes around it are public is not asked here.
    static boolean isPublicMutable(@NotNull KtProperty property) {
        if (!isPublic(property) || property.getReceiverTypeReference() != null
                || KotlinMembers.isAbstractProperty(property)) {
            return false;
        }
        final KtPropertyAccessor setter = property.getSetter();
        return property.isVar() && (setter == null || isPublic(setter))
                || isMutableCollection(property.getTypeReference(), property.getInitializer());
    }

    // Public as written: no visibility modifier but `public`. An `override` without one is taken as public, although
    // it keeps the visibility of what it overrides, which only resolving would tell (a protected one is rare)
    private static boolean isPublic(KtModifierListOwner owner) {
        return !owner.hasModifier(KtTokens.PRIVATE_KEYWORD) && !owner.hasModifier(KtTokens.PROTECTED_KEYWORD)
                && !owner.hasModifier(KtTokens.INTERNAL_KEYWORD);
    }

    // Whether the class and every class around it are public and named: not private, protected or internal, not
    // local, not an object expression nor an enum entry
    private static boolean isPublicAllTheWay(KtClassOrObject aClass) {
        for (PsiElement element = aClass; element != null && !(element instanceof PsiFile);
             element = element.getParent()) {
            if (element instanceof KtClassOrObject owner && (!isPublic(owner) || owner.isLocal()
                    || owner instanceof KtEnumEntry
                    || owner instanceof KtObjectDeclaration object && object.isObjectLiteral())) {
                return false;
            }
        }
        return true;
    }

    /// Whether the property is of a mutable collection type: its declared type is one of [#MUTABLE_TYPES], nullable or
    /// not, or, without one, its initializer calls one of [#MUTABLE_FACTORIES] or a constructor of one of those types;
    /// `false` for one with neither.
    /// Only a type or a call written with one of those names, or with an alias that an import gives to one
    /// ([KotlinImports#namesOf]), is resolved; when it resolves to nothing (no standard library), the name decides.
    static boolean isMutableCollection(@Nullable KtTypeReference type, @Nullable KtExpression initializer) {
        if (type != null) {
            KtTypeElement element = type.getTypeElement();
            while (element instanceof KtNullableType nullable) {
                element = nullable.getInnerType();
            }
            if (!(element instanceof KtUserType user) || user.getReferenceExpression() == null) {
                return false;
            }
            return isMutableType(user.getReferenceExpression());
        }
        if (initializer == null) {
            return false;   // `by lazy { }` or `get() = ...`
        }
        KtExpression value = KtPsiUtil.safeDeparenthesize(initializer);
        if (value instanceof KtQualifiedExpression qualified) {
            value = qualified.getSelectorExpression();
        }
        if (!(value instanceof KtCallExpression call)
                || !(call.getCalleeExpression() instanceof KtNameReferenceExpression callee)) {
            return false;
        }
        for (final String name : KotlinImports.namesOf(callee)) {
            if (MUTABLE_FACTORIES.contains(name)) {
                return resolvesTo(callee, Set.of(COLLECTIONS + '.' + name, "kotlin.text." + name));
            }
        }
        return isMutableType(callee);
    }

    // Whether the name, of a type or of a constructor, is that of one of the mutable collection types
    private static boolean isMutableType(KtSimpleNameExpression name) {
        for (final String type : KotlinImports.namesOf(name)) {
            final Set<String> accepted = MUTABLE_TYPES.get(type);
            if (accepted != null && resolvesTo(name, accepted)) {
                return true;
            }
        }
        return false;
    }

    // Whether the name resolves to a declaration with one of the qualified names: a class, an interface or a type
    // alias, a constructor of one of them, or a function (a Kotlin function by its qualified name, a method that Java
    // sees by its name and the package of its class); true when it resolves to nothing
    private static boolean resolvesTo(KtSimpleNameExpression name, Set<String> accepted) {
        final List<PsiElement> targets = KotlinTargets.of(name);
        if (targets.isEmpty()) {
            return true;
        }
        for (final PsiElement target : targets) {
            final String qualifiedName = switch (target) {
                case KtConstructor<?> constructor -> qualifiedName(constructor.getContainingClassOrObject());
                case PsiMethod method when method.isConstructor() -> qualifiedName(method.getContainingClass());
                case PsiMethod method -> {
                    final String owner = qualifiedName(method.getContainingClass());
                    yield owner == null ? null : StringUtil.getPackageName(owner) + '.' + method.getName();
                }
                default -> qualifiedName(target);
            };
            if (qualifiedName != null && accepted.contains(qualifiedName)) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable String qualifiedName(@Nullable PsiElement declaration) {
        if (declaration instanceof KtClassOrObject || declaration instanceof KtTypeAlias
                || declaration instanceof KtNamedFunction) {
            final FqName name = ((KtNamedDeclaration) declaration).getFqName();
            return name == null ? null : name.asString();
        }
        return declaration instanceof PsiClass aClass ? aClass.getQualifiedName() : null;
    }

    /// `class.public-mutable-state`: the public mutable properties of each class row that is a class and of the file
    /// class row ([#publicStateOf]); 0 for a class that is not public all the way up, and for the companion object of a
    /// class, whose properties count on the row of that class. That of an interface or an annotation class counts its
    /// own ([KotlinComputations#staticStateOwnerOf]).
    private static LanguageMeasure publicStateMeasure() {
        return (file, context, out) -> {
            final KotlinComputations.FileRows rows = KotlinComputations.FileRows.of(file, context);
            final Map<PsiElement, Integer> byOwner = FileState.of(file, context).byOwner();
            for (final Map.Entry<KtClassOrObject, String> row : rows.classes().entrySet()) {
                if (KotlinComputations.isMeasuredClass(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), byOwner.getOrDefault(row.getKey(), 0));
                }
            }
            final String fileClass = rows.fileClass();
            if (fileClass != null) {
                out.value(fileClass, file, byOwner.getOrDefault(file, 0));
            }
        };
    }

    /// The public mutable properties of the file in progress by owner ([#publicStateOf]), found once per file and run
    /// for the class row metric and the row contributions. Only the file in progress is kept, as
    /// `KotlinComputations.FileUses` does; the values are those of class rows (or of the file class), never of method
    /// rows, whose `<init>` row shares its element with the class.
    static final class FileState {

        static final RunInput<FileState> INPUT = RunInput.of("KotlinFilePublicState", context -> new FileState());

        private final FileInProgress inProgress = new FileInProgress();
        private @Nullable KtFile file = null;
        private @Nullable Map<PsiElement, Integer> byOwner = null;

        private FileState() {
        }

        /// The state of the file, from the context of the run.
        static @NotNull FileState of(@NotNull PsiFile file, @NotNull RunContext context) {
            final FileState state = context.get(INPUT);
            if (state.inProgress.enter(file)) {
                state.file = (KtFile) file;
                state.byOwner = null;
            }
            return state;
        }

        /// The public mutable properties of the file, by owner.
        @NotNull Map<PsiElement, Integer> byOwner() {
            if (byOwner == null) {
                byOwner = publicStateOf(file);
            }
            return byOwner;
        }
    }

    // ---- when over type

    /// `class.when-over-type` and `interface.when-over-type` of the Kotlin rows: for each class row that `measured`
    /// accepts and that is sealed or an enum ([KotlinWhenSubjects#isSealedOrEnum]), the `when` expressions of the run
    /// over it.
    private static LanguageMeasure whenOverTypeMeasure(Predicate<KtClassOrObject> measured) {
        return (file, context, out) -> {
            final KotlinWhenSubjects subjects = context.get(KotlinWhenSubjects.INPUT);
            for (final Map.Entry<KtClassOrObject, String> row : KotlinComputations.FileRows.of(file, context)
                    .classes().entrySet()) {
                if (measured.test(row.getKey()) && KotlinWhenSubjects.isSealedOrEnum(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), subjects.whensOver(row.getKey()));
                }
            }
        };
    }
}
