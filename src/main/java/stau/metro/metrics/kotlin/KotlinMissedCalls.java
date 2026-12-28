package stau.metro.metrics.kotlin;

import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReference;
import com.intellij.psi.search.FileTypeIndex;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.LocalSearchScope;
import com.intellij.psi.search.PsiSearchHelper;
import com.intellij.psi.search.SearchScope;
import com.intellij.psi.search.UsageSearchContext;
import com.intellij.psi.search.searches.DirectClassInheritorsSearch;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.idea.KotlinFileType;
import org.jetbrains.kotlin.idea.stubindex.KotlinTypeAliasByExpansionShortNameIndex;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtArrayAccessExpression;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtCallableReferenceExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstructor;
import org.jetbrains.kotlin.psi.KtConstructorCalleeExpression;
import org.jetbrains.kotlin.psi.KtConstructorDelegationCall;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtNameReferenceExpression;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParenthesizedExpression;
import org.jetbrains.kotlin.psi.KtSecondaryConstructor;
import org.jetbrains.kotlin.psi.KtSuperTypeCallEntry;
import org.jetbrains.kotlin.psi.KtTypeAlias;
import org.jetbrains.kotlin.psi.KtTypeReference;
import org.jetbrains.kotlin.psi.KtUnaryExpression;
import org.jetbrains.kotlin.psi.KtUserType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/// The calls that Kotlin code writes to a method, of Java or of Kotlin, and the searches of the platform do not give:
///
/// - Those of a constructor written with another name of its class: a `typealias`, of the class or of another alias
///   (`typealias Bar = Foo`, `Bar(1)`), or the alias of an import (`import p.Foo as Bar`).
/// - The `this(...)` and `super(...)` that call a constructor that Java does not see.
/// - Those of an index operator `set` in a compound assignment or an increment (`x[1] += 3`, `x[2]++`), which read the
///   element and write it, and whose reference is to `get` only.
///
/// They are looked for with the indexes, and only for a method that can have them, so that the search of any other
/// costs the same. What they call is asked to the compiler: never on the EDT ([KotlinTypes]).
final class KotlinMissedCalls {

    private static final String SET = "set";
    // where the text of a file can have a compound assignment or an increment of an element
    private static final Pattern COMPOUND =
            Pattern.compile("][\\s)]*(?:[-+*/%]=|\\+\\+|--)|(?:\\+\\+|--)[^\\n;]*\\[");

    private KotlinMissedCalls() {
    }

    /// Hands over the references of those calls in the scope. `method` is a `PsiMethod`, or a declaration of Kotlin
    /// that Java does not see.
    static void process(@NotNull PsiElement method, @NotNull GlobalSearchScope scope,
                        @NotNull Processor<? super PsiReference> processor) {
        final PsiElement declaration = method instanceof PsiMethod seen ? seen.getNavigationElement() : method;
        final PsiClass seenClass = method instanceof PsiMethod seen && seen.isConstructor()
                ? seen.getContainingClass() : null;
        final KtClassOrObject hiddenClass = method instanceof KtConstructor<?> hidden
                ? hidden.getContainingClassOrObject() : null;
        final String className = seenClass != null ? seenClass.getName()
                : hiddenClass != null ? hiddenClass.getName() : null;
        final GlobalSearchScope kotlin =
                GlobalSearchScope.getScopeRestrictedByFileTypes(scope, KotlinFileType.INSTANCE);
        if (className == null && !isIndexSetter(declaration)
                || !FileTypeIndex.containsFileOfType(KotlinFileType.INSTANCE, kotlin)) {
            return;
        }
        if (className == null) {
            for (final KtArrayAccessExpression access : compoundAccesses(method.getProject())
                    .getOrDefault(declaration, List.of())) {
                hand(access.getReference(), kotlin, processor);
            }
            return;
        }
        processAliases(className, declaration, kotlin, processor);
        if (hiddenClass != null) {
            processDelegations(hiddenClass, declaration, kotlin, processor);
        }
    }

    private static void hand(@Nullable PsiReference reference, GlobalSearchScope scope,
                             Processor<? super PsiReference> processor) {
        if (reference != null
                && scope.contains(reference.getElement().getContainingFile().getOriginalFile().getVirtualFile())) {
            processor.process(reference);
        }
    }

    // The calls with the names that the type aliases and the imports of the scope give to the class
    private static void processAliases(String className, PsiElement constructor, GlobalSearchScope scope,
                                       Processor<? super PsiReference> processor) {
        final Project project = constructor.getProject();
        final PsiSearchHelper helper = PsiSearchHelper.getInstance(project);
        final Set<String> names = new HashSet<>(Set.of(className));
        final Deque<String> pending = new ArrayDeque<>(names);
        while (!pending.isEmpty()) {
            final String name = pending.pop();
            // the alias of an import, in its file
            helper.processAllFilesWithWord(name, scope, file -> {
                ProgressManager.checkCanceled();
                for (final KtImportDirective directive : file instanceof KtFile ktFile ? ktFile.getImportDirectives()
                        : List.<KtImportDirective>of()) {
                    final String alias = directive.getAliasName();
                    if (alias != null && directive.getImportedFqName() != null
                            && directive.getImportedFqName().shortName().asString().equals(name)) {
                        processCalls(helper, alias, new LocalSearchScope(file), constructor, processor);
                    }
                }
                return true;
            }, true);
            for (final KtTypeAlias alias : KotlinTypeAliasByExpansionShortNameIndex.Helper.get(name, project, scope)) {
                if (alias.getName() != null && names.add(alias.getName())) {
                    pending.add(alias.getName());
                    processCalls(helper, alias.getName(), scope, constructor, processor);
                }
            }
        }
    }

    private static void processCalls(PsiSearchHelper helper, String alias, SearchScope scope, PsiElement constructor,
                                     Processor<? super PsiReference> processor) {
        helper.processElementsWithWord((element, offset) -> {
            if (element instanceof KtNameReferenceExpression name && alias.equals(name.getReferencedName())) {
                final KtElement call = callOf(name);
                final PsiReference reference = call != null && calls(call, constructor) ? name.getReference() : null;
                return reference == null || processor.process(reference);
            }
            return true;
        }, scope, alias, UsageSearchContext.IN_CODE, true);
    }

    // The call whose name is that of the class: `Bar(1)`, that of a class header or an object expression, or `::Bar`;
    // `null` for any other use of the name
    private static @Nullable KtElement callOf(KtNameReferenceExpression name) {
        if (name.getParent() instanceof KtCallExpression call) {
            return call.getCalleeExpression() == name ? call : null;
        }
        if (name.getParent() instanceof KtCallableReferenceExpression reference) {
            return reference.getCallableReference() == name ? reference : null;
        }
        return name.getParent() instanceof KtUserType type && type.getParent() instanceof KtTypeReference reference
                && reference.getParent() instanceof KtConstructorCalleeExpression callee
                && callee.getParent() instanceof KtSuperTypeCallEntry call ? call : null;
    }

    private static boolean calls(KtElement call, PsiElement constructor) {
        final KotlinQuestions compiler = new KotlinQuestions(call);
        if (call instanceof KtCallableReferenceExpression) {
            return constructor.equals(compiler.ask(() -> KotlinTypes.aliasedConstructor(call), null));
        }
        return compiler.ask(() -> KotlinTargets.called(call), List.<KotlinTargets.Called>of())
                .stream().anyMatch(called -> constructor.equals(called.declaration()));
    }

    // The `this(...)` of the class and the `super(...)` of those that extend it, in their secondary constructors
    private static void processDelegations(KtClassOrObject aClass, PsiElement constructor, GlobalSearchScope scope,
                                           Processor<? super PsiReference> processor) {
        final List<KtClassOrObject> classes = new ArrayList<>(List.of(aClass));
        final PsiClass node = aClass.hasModifier(KtTokens.OPEN_KEYWORD) || aClass.hasModifier(KtTokens.ABSTRACT_KEYWORD)
                || aClass.hasModifier(KtTokens.SEALED_KEYWORD) ? KotlinGraph.nodeOf(aClass) : null;
        if (node != null) {
            for (final PsiClass inheritor : DirectClassInheritorsSearch.search(node, scope).findAll()) {
                if (inheritor.getNavigationElement() instanceof KtClassOrObject kotlin) {
                    classes.add(kotlin);
                }
            }
        }
        for (final KtClassOrObject each : classes) {
            for (final KtSecondaryConstructor secondary : each.getSecondaryConstructors()) {
                final KtConstructorDelegationCall call = secondary.getDelegationCall();
                if (!call.isImplicit() && calls(call, constructor) && call.getCalleeExpression() != null) {
                    hand(call.getCalleeExpression().getReference(), scope, processor);
                }
            }
        }
    }

    // Whether code of Kotlin can write `x[1] = 2` for a call of the method: the compiler tells whether one does
    private static boolean isIndexSetter(PsiElement method) {
        return switch (method) {
            case KtNamedFunction function -> SET.equals(function.getName()) && function.getValueParameters().size() > 1;
            case PsiMethod java -> SET.equals(java.getName()) && java.getParameterList().getParametersCount() > 1
                    && java.getLanguage().isKindOf(JavaLanguage.INSTANCE);
            default -> false;
        };
    }

    // The index accesses of the Kotlin files of the project that are read and written, by the function that writes
    // them. They are found once, in the files whose text can have one, until the PSI changes
    private static Map<PsiElement, List<KtArrayAccessExpression>> compoundAccesses(Project project) {
        return CachedValuesManager.getManager(project).getCachedValue(project, () -> CachedValueProvider.Result.create(
                findCompoundAccesses(project), PsiModificationTracker.MODIFICATION_COUNT));
    }

    private static Map<PsiElement, List<KtArrayAccessExpression>> findCompoundAccesses(Project project) {
        final Map<PsiElement, List<KtArrayAccessExpression>> accesses = new HashMap<>();
        final PsiManager manager = PsiManager.getInstance(project);
        for (final VirtualFile file : FileTypeIndex.getFiles(KotlinFileType.INSTANCE,
                GlobalSearchScope.projectScope(project))) {
            ProgressManager.checkCanceled();
            if (!(manager.findFile(file) instanceof KtFile kotlin) || kotlin.isCompiled()
                    || !COMPOUND.matcher(kotlin.getViewProvider().getContents()).find()) {
                continue;
            }
            final KotlinQuestions compiler = new KotlinQuestions(kotlin);
            for (final KtArrayAccessExpression access
                    : PsiTreeUtil.findChildrenOfType(kotlin, KtArrayAccessExpression.class)) {
                final KtExpression operation = compoundOperationOf(access);
                final PsiElement setter = operation == null ? null
                        : compiler.ask(() -> KotlinTypes.compoundSetter(operation), null);
                if (setter != null) {
                    accesses.computeIfAbsent(setter, key -> new ArrayList<>()).add(access);
                }
            }
        }
        return accesses;
    }

    // The `x[1] += 3` or the `x[1]++` of the element, in parentheses or not; `null` if it is only read or only written
    private static @Nullable KtExpression compoundOperationOf(KtArrayAccessExpression access) {
        PsiElement operation = access.getParent();
        while (operation instanceof KtParenthesizedExpression) {
            operation = operation.getParent();
        }
        // A return for each, not a switch with a value: the class that both expressions extend in 2026.2 is not the one
        // they do in 2026.3, which would not load the compiled method (./gradlew verifyClasses)
        if (operation instanceof KtBinaryExpression binary && PsiTreeUtil.isAncestor(binary.getLeft(), access, false)
                && KtTokens.AUGMENTED_ASSIGNMENTS.contains(binary.getOperationToken())) {
            return binary;
        }
        if (operation instanceof KtUnaryExpression unary
                && KtTokens.INCREMENT_AND_DECREMENT.contains(unary.getOperationToken())) {
            return unary;
        }
        return null;
    }
}
