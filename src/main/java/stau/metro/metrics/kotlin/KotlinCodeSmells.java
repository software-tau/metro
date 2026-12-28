package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS;
import org.jetbrains.kotlin.psi.KtBlockExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCatchClause;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtFunctionLiteral;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtIsExpression;
import org.jetbrains.kotlin.psi.KtLambdaArgument;
import org.jetbrains.kotlin.psi.KtLambdaExpression;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtNullableType;
import org.jetbrains.kotlin.psi.KtObjectDeclaration;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtParameterList;
import org.jetbrains.kotlin.psi.KtParenthesizedExpression;
import org.jetbrains.kotlin.psi.KtPostfixExpression;
import org.jetbrains.kotlin.psi.KtProperty;
import org.jetbrains.kotlin.psi.KtQualifiedExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtSuperTypeListEntry;
import org.jetbrains.kotlin.psi.KtThrowExpression;
import org.jetbrains.kotlin.psi.KtTypeElement;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtUserType;
import org.jetbrains.kotlin.psi.KtValueArgument;
import org.jetbrains.kotlin.psi.KtValueArgumentName;
import org.jetbrains.kotlin.psi.KtWhenConditionIsPattern;
import stau.metro.core.LanguageMeasure;
import stau.metro.core.RowContribution;
import stau.metro.core.RunContext;
import stau.metro.core.RunInput;
import stau.metro.metrics.psi.CodeSmells;
import stau.metro.metrics.psi.FileInProgress;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/// The Kotlin twins of the type dispatch, `catch` and mutable field metrics
/// (`docs/plans/2026-12-12-java-design-metrics.md`), as [CodeSmells] and `MutableFields` count them for Java.
///
/// - **Type dispatch**: each `is` and `!is` expression and each `is` condition of a `when` entry, unless the type is
///   in a sealed hierarchy of the project (a Kotlin or Java sealed class or interface, or a subtype of one at any
///   depth) or the test is in an `override fun equals` with one parameter. The type is found by its name, never
///   resolved ([#projectClassesOf]), and its hierarchy is that of [CodeSmells#isInSealedHierarchy].
/// - **Empty catch**, **log-only catch** and **rethrow without cause**: the rules of [CodeSmells], read from the tree;
///   the parameter of a `catch` is found by [KotlinExpressions.Constants#localDeclarationOf], which never resolves. In
///   Kotlin a constructor call cannot be told from a function call without resolving it: any call counts, as a method
///   call does for Java. A call of `error(...)` or `kotlin.error(...)` of the standard library in a catch block, thrown
///   or not, is one rethrow without cause, since its message cannot carry one: it is found by its name and only that
///   callee is resolved.
/// - **Mutable fields**: the instance attributes of a class ([KotlinMembers#attributes] without its enum entries) and
///   the `var` ones among them; an `object` declaration or a companion object has none, its stored `var` properties are
///   mutable static fields, those of the companion object of a class on the row of that class
///   ([KotlinComputations#staticStateOwnerOf]), and so are the stored top-level `var` properties of a file, on its file
///   class row.
///
/// The code of a method row is its [KotlinCode]; that of a class row, the class without its nested classes with a row;
/// that of the file class row, the top-level functions and properties. The four code counts of a row are worked out in
/// one walk per row and run ([FileSmells]). The walks use no recursion.
final class KotlinCodeSmells {

    private KotlinCodeSmells() {
    }

    /// A measure of the method rows that are not abstract: the count that `count` reads from their code.
    static @NotNull LanguageMeasure methodMeasure(@NotNull ToIntFunction<CodeSmells> count) {
        return (file, context, out) -> {
            final FileSmells smells = FileSmells.of(file, context);
            for (final Map.Entry<KtDeclaration, String> row : KotlinComputations.FileRows.of(file, context).methods()
                    .entrySet()) {
                if (!KotlinComputations.isAbstract(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), count.applyAsInt(smells.ofMethod(row.getKey())));
                }
            }
        };
    }

    /// A measure of the class rows of the class metrics and of the file class row: the count that `count` reads from
    /// their code.
    static @NotNull LanguageMeasure classMeasure(@NotNull ToIntFunction<CodeSmells> count) {
        return (file, context, out) -> {
            final FileSmells smells = FileSmells.of(file, context);
            final KotlinComputations.FileRows rows = KotlinComputations.FileRows.of(file, context);
            final Map<KtClassOrObject, String> classes = rows.classes();
            for (final Map.Entry<KtClassOrObject, String> row : classes.entrySet()) {
                if (KotlinComputations.isMeasuredClass(row.getKey())) {
                    out.value(row.getValue(), row.getKey(),
                            count.applyAsInt(smells.ofClass(row.getKey(), classes.keySet())));
                }
            }
            final String fileClass = rows.fileClass();
            if (fileClass != null) {
                out.value(fileClass, file, count.applyAsInt(smells.ofFileClass((KtFile) file)));
            }
        };
    }

    /// `class.mutable-field-ratio`: the `var` instance attributes of each class row over its instance attributes; no
    /// value for an object, a companion object or a class without instance attributes.
    static @NotNull LanguageMeasure mutableFieldRatioMeasure() {
        return (file, context, out) -> {
            for (final Map.Entry<KtClassOrObject, String> row : KotlinComputations.FileRows.of(file, context)
                    .classes().entrySet()) {
                final int[] fields = instanceFields(row.getKey());
                if (fields != null && fields[0] > 0) {
                    out.ratio(row.getValue(), row.getKey(), fields[1], fields[0]);
                }
            }
        };
    }

    /// `class.mutable-static-fields`: the stored `var` properties of each `object` declaration, on its row, except
    /// those of the companion object of a class, on the row of that class ([KotlinComputations#staticStateOwnerOf];
    /// that of an interface or an annotation class counts its own); the stored top-level `var` properties of the file,
    /// on its file class row; 0 for any other class row.
    static @NotNull LanguageMeasure mutableStaticFieldsMeasure() {
        return (file, context, out) -> {
            final KotlinComputations.FileRows rows = KotlinComputations.FileRows.of(file, context);
            final Map<KtClassOrObject, Integer> byOwner = new HashMap<>();
            for (final KtClassOrObject aClass : rows.classes().keySet()) {
                if (aClass instanceof KtObjectDeclaration) {
                    byOwner.merge(KotlinComputations.staticStateOwnerOf(aClass),
                            mutableStored(aClass.getDeclarations()), Integer::sum);
                }
            }
            for (final Map.Entry<KtClassOrObject, String> row : rows.classes().entrySet()) {
                if (KotlinComputations.isMeasuredClass(row.getKey())) {
                    out.value(row.getValue(), row.getKey(), byOwner.getOrDefault(row.getKey(), 0));
                }
            }
            final String fileClass = rows.fileClass();
            if (fileClass != null) {
                out.value(fileClass, file, mutableStored(KotlinRows.declarationsOf((KtFile) file)));
            }
        };
    }

    /// `package.`, `module.` and `project.mutable-field-ratio`: each class row with instance attributes gives its
    /// package, module or project a row and adds its `var` ones and all of them.
    static final RowContribution MUTABLE_FIELD_RATIO = (file, context, tally) -> {
        for (final KtClassOrObject aClass : KotlinRows.classes((KtFile) file)) {
            final int[] fields = instanceFields(aClass);
            if (fields != null && fields[0] > 0) {
                tally.addRows(aClass);
                tally.add(aClass, fields[1]);
                tally.addDenominator(aClass, fields[0]);
            }
        }
    };

    // The instance attributes of a class of the class metrics and the `var` ones among them; `null` for a class
    // without instance fields by its kind: an interface, an annotation class, an object or a companion object
    private static int @Nullable [] instanceFields(KtClassOrObject aClass) {
        if (!KotlinComputations.isMeasuredClass(aClass) || aClass instanceof KtObjectDeclaration) {
            return null;
        }
        int all = 0;
        int mutable = 0;
        for (final KtDeclaration attribute : KotlinMembers.attributes(aClass)) {
            if (attribute instanceof KtEnumEntry) {
                continue;
            }
            all++;
            if (attribute instanceof KtParameter parameter ? parameter.isMutable()
                    : attribute instanceof KtProperty property && property.isVar()) {
                mutable++;
            }
        }
        return new int[] {all, mutable};
    }

    // The stored `var` properties among the declarations
    private static int mutableStored(List<KtDeclaration> declarations) {
        int mutable = 0;
        for (final KtDeclaration declaration : declarations) {
            if (declaration instanceof KtProperty property && property.isVar() && KotlinMembers.isStored(property)) {
                mutable++;
            }
        }
        return mutable;
    }

    /// The code counts of the rows of the file in progress, worked out once per row and run for the four metrics of
    /// methods and the four of classes that read them, with the classes that the written types name. Only the file in
    /// progress is kept, as `FileUses` does. The method rows and the class rows have maps of their own: the `<init>`
    /// row of a class is the class itself, whose code as a method row is only its initialization.
    static final class FileSmells {

        static final RunInput<FileSmells> INPUT = RunInput.of("KotlinFileSmells", context -> new FileSmells());

        private final FileInProgress inProgress = new FileInProgress();
        private final Map<PsiElement, CodeSmells> methods = new HashMap<>();
        private final Map<PsiElement, CodeSmells> classes = new HashMap<>();
        private final Map<PsiClass, Boolean> sealed = new HashMap<>();
        private final Map<TypeLookup, List<PsiClass>> types = new HashMap<>();

        private FileSmells() {
        }

        /// The counts of the file, from the context of the run.
        static @NotNull FileSmells of(@NotNull PsiFile file, @NotNull RunContext context) {
            final FileSmells smells = context.get(INPUT);
            if (smells.inProgress.enter(file)) {
                smells.methods.clear();
                smells.classes.clear();
                smells.sealed.clear();
                smells.types.clear();
            }
            return smells;
        }

        /// Those of the code of a method row.
        @NotNull CodeSmells ofMethod(@NotNull KtDeclaration method) {
            return methods.computeIfAbsent(method, row -> {
                final Walk walk = new Walk(this);
                final KotlinCode code = KotlinCode.of(row);
                code.accept(new PsiRecursiveElementWalkingVisitor() {
                    @Override
                    public void visitElement(@NotNull PsiElement element) {
                        if (code.skips(element)) {
                            return;
                        }
                        walk.visit(element);
                        super.visitElement(element);
                    }
                });
                return walk.counts();
            });
        }

        /// Those of the code of a class row, without its nested classes with a row (`rows`).
        @NotNull CodeSmells ofClass(@NotNull KtClassOrObject aClass, @NotNull Set<KtClassOrObject> classRows) {
            return classes.computeIfAbsent(aClass, row -> walk(List.of(row),
                    element -> element != row && element instanceof KtClassOrObject nested
                            && classRows.contains(nested)));
        }

        /// Those of the code of the file class row: the top-level functions and properties.
        @NotNull CodeSmells ofFileClass(@NotNull KtFile file) {
            return classes.computeIfAbsent(file, row -> walk(KotlinCode.ofFileClass(file).roots(), element -> false));
        }

        // The classes of the project that a written type names ([#projectClassesOf]), once per written name and class
        // around it in the file
        List<PsiClass> classesOf(@Nullable KtTypeReference type) {
            if (type == null) {
                return List.of();
            }
            final TypeLookup lookup = new TypeLookup(type.getText(),
                    PsiTreeUtil.getParentOfType(type, KtClassOrObject.class));
            return types.computeIfAbsent(lookup, key -> projectClassesOf(type));
        }

        boolean isInSealedHierarchy(@NotNull PsiClass aClass) {
            return sealed.computeIfAbsent(aClass, CodeSmells::isInSealedHierarchy);
        }

        private CodeSmells walk(List<PsiElement> roots, java.util.function.Predicate<PsiElement> skip) {
            final Walk walk = new Walk(this);
            for (final PsiElement root : roots) {
                root.accept(new PsiRecursiveElementWalkingVisitor() {
                    @Override
                    public void visitElement(@NotNull PsiElement element) {
                        if (skip.test(element)) {
                            return;
                        }
                        walk.visit(element);
                        super.visitElement(element);
                    }
                });
            }
            return walk.counts();
        }
    }

    // A written type and the class around it, which tell the classes it names in one file
    private record TypeLookup(String written, @Nullable KtClassOrObject around) {
    }

    // The counts of one walk
    private static final class Walk {

        private final FileSmells file;
        // by function, property or initializer
        private final Map<KtElement, KotlinQuestions> questions = new HashMap<>();
        private int typeDispatch;
        private int emptyCatches;
        private int logOnlyCatches;
        private int rethrowsWithoutCause;

        Walk(FileSmells file) {
            this.file = file;
        }

        void visit(PsiElement element) {
            switch (element) {
                case KtIsExpression test -> countTest(test, test.getTypeReference());
                case KtWhenConditionIsPattern test -> countTest(test, test.getTypeReference());
                case KtCatchClause clause -> countCatch(clause);
                case KtThrowExpression thrown -> countThrow(thrown);
                case KtCallExpression call -> countError(call);
                default -> {
                }
            }
        }

        CodeSmells counts() {
            return new CodeSmells(typeDispatch, emptyCatches, logOnlyCatches, rethrowsWithoutCause);
        }

        private void countTest(PsiElement test, @Nullable KtTypeReference type) {
            final KtNamedFunction function = PsiTreeUtil.getParentOfType(test, KtNamedFunction.class, true,
                    KtClassOrObject.class);
            if (function != null && isEquals(function)) {
                return;
            }
            for (final PsiClass tested : file.classesOf(type)) {
                if (file.isInSealedHierarchy(tested)) {
                    return;
                }
            }
            typeDispatch++;
        }

        private void countCatch(KtCatchClause clause) {
            if (!(clause.getCatchBody() instanceof KtBlockExpression block)) {
                return;
            }
            final List<KtExpression> statements = block.getStatements();
            if (statements.isEmpty()) {
                emptyCatches++;
            } else if (statements.size() == 1 && isLogging(statements.getFirst(), clause.getCatchParameter())) {
                logOnlyCatches++;
            }
        }

        private void countThrow(KtThrowExpression statement) {
            final KtExpression thrown = strip(statement.getThrownExpression());
            if (!((thrown instanceof KtQualifiedExpression qualified ? qualified.getSelectorExpression() : thrown)
                    instanceof KtCallExpression call)) {
                return;
            }
            final Set<PsiElement> caught = caughtAround(statement);
            if (caught.isEmpty()) {
                return;
            }
            final KotlinQuestions compiler = questionsAbout(statement);
            // the walk visits the call of `error` too, which counts it
            if (!callsStandardError(call, compiler) && !passesCause(thrown, caught, compiler)) {
                rethrowsWithoutCause++;
            }
        }

        // `error(...)` of the standard library in a catch block, thrown (`throw error(e)`) or not: its argument is a
        // message, which cannot carry a cause
        private void countError(KtCallExpression call) {
            if (isNamedError(call) && !caughtAround(call).isEmpty()
                    && callsStandardError(call, questionsAbout(call))) {
                rethrowsWithoutCause++;
            }
        }

        // Those about the names of the outermost function, property or initializer around the element, which the
        // compiler resolves whole: once it overflows there, every name in it is taken as one that does not resolve
        private KotlinQuestions questionsAbout(KtExpression element) {
            KtElement resolved = element;
            for (PsiElement around = element; around != null && !(around instanceof PsiFile);
                 around = around.getParent()) {
                if (around instanceof KtDeclaration declaration && !(declaration instanceof KtClassOrObject)) {
                    resolved = declaration;
                }
            }
            return questions.computeIfAbsent(resolved, KotlinQuestions::new);
        }
    }

    // Whether the call is of `error` without a receiver or of `kotlin.error`, read from the tree
    private static boolean isNamedError(KtCallExpression call) {
        return call.getCalleeExpression() instanceof KtNameReferenceExpression callee
                && KotlinImports.namesOf(callee).contains("error")
                && !(call.getParent() instanceof KtQualifiedExpression qualified
                && qualified.getSelectorExpression() == call
                && !"kotlin".equals(qualified.getReceiverExpression().getText()));
    }

    // Whether the call is of the `error` of the standard library: found by its name in the tree, and only then its
    // callee resolved
    private static boolean callsStandardError(KtCallExpression call, KotlinQuestions compiler) {
        return isNamedError(call) && compiler.ask(() -> KotlinTargets.of(call.getCalleeExpression()),
                List.<PsiElement>of()).stream().anyMatch(KotlinCodeSmells::isStandardError);
    }

    // `kotlin.error`, as a Kotlin function or as the method that Java sees in its file class
    private static boolean isStandardError(PsiElement target) {
        if (target instanceof KtNamedFunction function) {
            return function.getFqName() != null && "kotlin.error".equals(function.getFqName().asString());
        }
        return target instanceof PsiMethod method && "error".equals(method.getName())
                && method.getContainingClass() != null
                && "kotlin.PreconditionsKt".equals(method.getContainingClass().getQualifiedName());
    }

    /// Whether the function is `equals`: an `override` function of that name with one parameter and no receiver.
    static boolean isEquals(@NotNull KtNamedFunction function) {
        return "equals".equals(function.getName()) && function.hasModifier(KtTokens.OVERRIDE_KEYWORD)
                && function.getValueParameters().size() == 1 && function.getReceiverTypeReference() == null;
    }

    /// The classes of the project, Kotlin or Java, that the type of a type test may name, found by the name written
    /// in the indexes of short names and never resolved: resolving a reference makes the compiler build the whole
    /// body of the function, which overflows the stack on a huge expression. A class is one when its qualified name is
    /// the name written (`p.Shape`), or that name in the package of the file, in a class around the test, the
    /// companion object or a superclass of one ([#nestedClassOwnersOf]), after an explicit import of its first part
    /// (`import p.Result` for `Result.Ok`, `import p.Result.Ok as Success` for `Success`) or in a package imported with
    /// `*`. Every class that one of those rules finds is taken, whatever the priority of the rules for the
    /// compiler. A type alias is not followed, and a class of a library is never one.
    static @NotNull List<PsiClass> projectClassesOf(@Nullable KtTypeReference type) {
        return projectClassesOf(type, PsiTreeUtil.getParentOfType(type, KtClassOrObject.class));
    }

    // Those of a type written inside the class `around`, or outside any class
    private static List<PsiClass> projectClassesOf(@Nullable KtTypeReference type, @Nullable KtClassOrObject around) {
        final List<String> path = pathOf(type);
        if (path.isEmpty()) {
            return List.of();
        }
        final Set<String> names = qualifiedNamesOf(type, around, String.join(".", path), path.getFirst());
        // the short names to look up: the last one written, or that of the class an import alias stands for
        final Set<String> shortNames = new HashSet<>();
        for (final String name : names) {
            shortNames.add(name.substring(name.lastIndexOf('.') + 1));
        }
        final PsiShortNamesCache cache = PsiShortNamesCache.getInstance(type.getProject());
        final GlobalSearchScope scope = GlobalSearchScope.projectScope(type.getProject());
        final List<PsiClass> classes = new ArrayList<>();
        for (final String shortName : shortNames) {
            for (final PsiClass candidate : cache.getClassesByName(shortName, scope)) {
                if (names.contains(candidate.getQualifiedName()) && !classes.contains(candidate)) {
                    classes.add(candidate);
                }
            }
        }
        return classes;
    }

    // The names of the type, outermost first (`Result.Ok` is [Result, Ok]); empty for a type that is no user type
    private static List<String> pathOf(@Nullable KtTypeReference type) {
        KtTypeElement element = type == null ? null : type.getTypeElement();
        while (element instanceof KtNullableType nullable) {
            element = nullable.getInnerType();
        }
        final List<String> path = new ArrayList<>();
        for (KtUserType user = element instanceof KtUserType found ? found : null; user != null;
             user = user.getQualifier()) {
            final String name = user.getReferencedName();
            if (name == null) {
                return List.of();
            }
            path.addFirst(name);
        }
        return path;
    }

    // The qualified names that the name written inside the class `around` may stand for, by the tree of the file
    private static Set<String> qualifiedNamesOf(KtTypeReference type, @Nullable KtClassOrObject around, String written,
                                                String first) {
        final Set<String> names = new HashSet<>();
        names.add(written);
        final KtFile file = (KtFile) type.getContainingFile();
        final String filePackage = file.getPackageFqName().asString();
        names.add(filePackage.isEmpty() ? written : filePackage + "." + written);
        for (KtClassOrObject aClass = around; aClass != null;
             aClass = PsiTreeUtil.getParentOfType(aClass, KtClassOrObject.class)) {
            for (final String owner : nestedClassOwnersOf(aClass)) {
                names.add(owner + "." + written);
            }
        }
        for (final KtImportDirective directive : file.getImportDirectives()) {
            final FqName imported = directive.getImportedFqName();
            if (imported == null) {
                continue;
            }
            if (directive.isAllUnder()) {
                names.add(imported.asString() + "." + written);
            } else if (directive.getImportedName() != null
                    && first.equals(directive.getImportedName().asString())) {
                names.add(imported.asString() + written.substring(first.length()));
            }
        }
        return names;
    }

    // The qualified names of the classes whose nested classes the code of the class names without a qualifier: the
    // class, its companion object and its superclasses, not its interfaces
    private static Set<String> nestedClassOwnersOf(KtClassOrObject aClass) {
        final Set<String> owners = new HashSet<>();
        addQualifiedName(aClass, owners);
        if (aClass instanceof KtClass withCompanion) {
            withCompanion.getCompanionObjects().forEach(companion -> addQualifiedName(companion, owners));
        }
        PsiClass superclass = superclassOf(aClass);
        while (superclass != null && owners.add(superclass.getQualifiedName())) {
            superclass = superclass.getSuperClass();
        }
        return owners;
    }

    private static void addQualifiedName(KtClassOrObject aClass, Set<String> names) {
        if (aClass.getFqName() != null) {
            names.add(aClass.getFqName().asString());
        }
    }

    // The superclass of the class if it is one of the project, found as the type of a test is: by the name written in
    // the header, which is read outside the class
    private static @Nullable PsiClass superclassOf(KtClassOrObject aClass) {
        final KtClassOrObject outer = PsiTreeUtil.getParentOfType(aClass, KtClassOrObject.class);
        for (final KtSuperTypeListEntry entry : aClass.getSuperTypeListEntries()) {
            for (final PsiClass supertype : projectClassesOf(entry.getTypeReference(), outer)) {
                if (!supertype.isInterface()) {
                    return supertype;
                }
            }
        }
        return null;
    }

    // A call of a logging method on a logger, or of printStackTrace on the caught exception
    private static boolean isLogging(KtExpression statement, @Nullable KtParameter caught) {
        if (!(strip(statement) instanceof KtQualifiedExpression qualified)
                || !(qualified.getSelectorExpression() instanceof KtCallExpression call)
                || !(call.getCalleeExpression() instanceof KtNameReferenceExpression callee)) {
            return false;
        }
        final KtExpression receiver = strip(qualified.getReceiverExpression());
        if ("printStackTrace".equals(callee.getReferencedName())) {
            return caught != null && receiver instanceof KtNameReferenceExpression name
                    && KotlinExpressions.Constants.localDeclarationOf(name) == caught;
        }
        final KtExpression named = receiver instanceof KtQualifiedExpression field ? field.getSelectorExpression()
                : receiver;
        return CodeSmells.LOGGING_METHODS.contains(callee.getReferencedName())
                && named instanceof KtNameReferenceExpression logger
                && CodeSmells.LOGGERS.contains(logger.getReferencedName());
    }

    // The parameters of the catch clauses whose block holds the element, up to the function, class or object around it
    private static Set<PsiElement> caughtAround(PsiElement statement) {
        final Set<PsiElement> caught = new HashSet<>();
        PsiElement child = statement;
        for (PsiElement element = statement.getParent(); element != null;
             child = element, element = element.getParent()) {
            if (element instanceof KtNamedFunction || element instanceof KtClassOrObject || element instanceof KtFile) {
                break;
            }
            if (element instanceof KtCatchClause clause && child == clause.getCatchBody()
                    && clause.getCatchParameter() != null) {
                caught.add(clause.getCatchParameter());
            }
        }
        return caught;
    }

    /// Whether the thrown call receives a caught exception: a name in it, at any depth, is the parameter of a catch
    /// clause around it, a local `val` or `var` initialized with such a name (not followed through a reassignment) or
    /// the parameter of a `let` or `also` called on such a name, and it does not stand only for the message of the
    /// exception ([#onlyMessage]). `e`, `e.cause`, `e.cause ?: e` and `wrap(e)` pass it;
    /// `e.message` and `"failed: $e"` do not.
    private static boolean passesCause(KtExpression thrown, Set<PsiElement> caught, KotlinQuestions compiler) {
        return refersToCaught(thrown, caught, true, compiler);
    }

    // Whether a name in the expression, not one that stands only for a message, is a caught exception, or, if the
    // expression is the thrown call, a local variable initialized with one
    private static boolean refersToCaught(KtExpression expression, Set<PsiElement> caught, boolean thrown,
                                          KotlinQuestions compiler) {
        final boolean[] refers = {false};
        expression.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KtNameReferenceExpression name && isVariable(name)
                        && isCaughtOrLocalOf(name, caught, thrown, compiler)
                        && !onlyMessage(name, expression, thrown, compiler)) {
                    refers[0] = true;
                    stopWalking();
                    return;
                }
                super.visitElement(element);
            }
        });
        return refers[0];
    }

    // Whether the name is a caught exception or, if `throughLocals`, one level away from one: a local variable
    // initialized with it, or the parameter (`it` included) of a lambda of `let` or `also` called on it
    private static boolean isCaughtOrLocalOf(KtNameReferenceExpression name, Set<PsiElement> caught,
                                             boolean throughLocals, KotlinQuestions compiler) {
        final PsiElement declaration = KotlinExpressions.Constants.localDeclarationOf(name);
        if (declaration != null && caught.contains(declaration)) {
            return true;
        }
        if (!throughLocals) {
            return false;
        }
        if (declaration instanceof KtProperty local) {
            return local.isLocal() && local.getInitializer() != null
                    && refersToCaught(local.getInitializer(), caught, false, compiler);
        }
        final KtFunctionLiteral lambda;
        if (declaration instanceof KtParameter parameter) {
            lambda = parameter.getParent() instanceof KtParameterList list
                    && list.getParent() instanceof KtFunctionLiteral literal ? literal : null;
        } else {
            lambda = declaration == null && "it".equals(name.getReferencedName()) ? implicitItOf(name) : null;
        }
        final KtExpression receiver = lambda == null ? null : scopeReceiverOf(lambda);
        return receiver != null && refersToCaught(receiver, caught, false, compiler);
    }

    // The lambda whose implicit `it` the name is: the innermost one around it without parameters of its own
    private static @Nullable KtFunctionLiteral implicitItOf(KtNameReferenceExpression name) {
        KtFunctionLiteral lambda = PsiTreeUtil.getParentOfType(name, KtFunctionLiteral.class, true,
                KtNamedFunction.class, KtClassOrObject.class);
        while (lambda != null && lambda.hasParameterSpecification()) {
            lambda = PsiTreeUtil.getParentOfType(lambda, KtFunctionLiteral.class, true, KtNamedFunction.class,
                    KtClassOrObject.class);
        }
        return lambda;
    }

    // The receiver of `let` or `also` whose lambda argument is the lambda (`e.cause?.let { ... }`), read from the tree
    private static @Nullable KtExpression scopeReceiverOf(KtFunctionLiteral lambda) {
        if (!(lambda.getParent() instanceof KtLambdaExpression expression)) {
            return null;
        }
        PsiElement argument = expression.getParent();
        if (argument instanceof KtValueArgument && !(argument instanceof KtLambdaArgument)) {
            argument = argument.getParent();
        }
        if (!(argument != null && argument.getParent() instanceof KtCallExpression call)
                || !(call.getCalleeExpression() instanceof KtNameReferenceExpression callee)
                || Collections.disjoint(SCOPE_FUNCTIONS, KotlinImports.namesOf(callee))
                || !(call.getParent() instanceof KtQualifiedExpression qualified)
                || qualified.getSelectorExpression() != call) {
            return null;
        }
        return qualified.getReceiverExpression();
    }

    // The scope functions whose lambda gets their receiver as its parameter
    private static final Set<String> SCOPE_FUNCTIONS = Set.of("let", "also");

    // A name that may be a variable: not the selector of a qualified expression, the callee of a call nor the name of
    // a named argument
    private static boolean isVariable(KtNameReferenceExpression name) {
        final PsiElement parent = name.getParent();
        return !(parent instanceof KtQualifiedExpression qualified && qualified.getSelectorExpression() == name)
                && !(parent instanceof KtCallExpression call && call.getCalleeExpression() == name)
                && !(parent instanceof KtValueArgumentName);
    }

    /// Whether the name of an exception stands only for its message: it, or an expression around it up to `root`
    /// (`wrap(e)`), is the receiver of `message`, `localizedMessage` or `toString()` or an operand of `+` (string
    /// concatenation), or it is inside a string template or an argument of a function named `valueOf`, `format` or
    /// `formatted` on any receiver that does not give an exception (`X(Errors.format(e))` passes the cause,
    /// [#givesException]). `root` is one of them too (`val text = "failed: $e"`) unless it is the thrown call.
    private static boolean onlyMessage(KtNameReferenceExpression name, KtExpression root, boolean rootIsThrown,
                                       KotlinQuestions compiler) {
        final KtExpression thrown = !rootIsThrown ? null
                : root instanceof KtQualifiedExpression qualified ? qualified.getSelectorExpression() : root;
        for (PsiElement element = name; element != null; element = element == root ? null : element.getParent()) {
            if (element instanceof KtStringTemplateExpression || element instanceof KtCallExpression call
                    && call != thrown && call.getCalleeExpression() instanceof KtNameReferenceExpression callee
                    && FORMATTERS.contains(callee.getReferencedName()) && !givesException(call, compiler)
                    || element != root && isMadeText(element)) {
                return true;
            }
        }
        return false;
    }

    // Whether the parent of the expression takes the message of it, or concatenates it
    private static boolean isMadeText(PsiElement expression) {
        return switch (expression.getParent()) {
            case KtQualifiedExpression qualified -> qualified.getReceiverExpression() == expression
                    && MESSAGES.contains(selectorName(qualified.getSelectorExpression()));
            case KtBinaryExpression binary -> binary.getOperationToken() == KtTokens.PLUS;
            case null, default -> false;
        };
    }

    // Whether the type of the call is that of an exception, as the compiler infers it. It is not asked about a call on
    // a string literal or on `String`, which gives a text
    private static boolean givesException(KtCallExpression call, KotlinQuestions compiler) {
        if (call.getParent() instanceof KtQualifiedExpression qualified && qualified.getSelectorExpression() == call
                && (qualified.getReceiverExpression() instanceof KtStringTemplateExpression
                || "String".equals(selectorName(qualified.getReceiverExpression())))) {
            return false;
        }
        return compiler.ask(() -> KotlinTypes.isException(call), false);
    }

    // The members that give the message of an exception, and the functions that make text of their arguments
    private static final Set<String> MESSAGES = Set.of("message", "localizedMessage", "toString", "getMessage",
            "getLocalizedMessage");
    private static final Set<String> FORMATTERS = Set.of("valueOf", "format", "formatted");

    // The name of a selector: a name, or the callee of a call
    private static @Nullable String selectorName(@Nullable KtExpression selector) {
        if (selector instanceof KtCallExpression call) {
            selector = call.getCalleeExpression();
        }
        return selector instanceof KtNameReferenceExpression name ? name.getReferencedName() : null;
    }

    // The expression without parentheses, `as` casts and `!!`
    private static @Nullable KtExpression strip(@Nullable KtExpression expression) {
        KtExpression stripped = expression;
        while (true) {
            if (stripped instanceof KtParenthesizedExpression parenthesized) {
                stripped = parenthesized.getExpression();
            } else if (stripped instanceof KtBinaryExpressionWithTypeRHS cast) {
                stripped = cast.getLeft();
            } else if (stripped instanceof KtPostfixExpression postfix
                    && postfix.getOperationToken() == KtTokens.EXCLEXCL) {
                stripped = postfix.getBaseExpression();
            } else {
                return stripped;
            }
        }
    }
}
