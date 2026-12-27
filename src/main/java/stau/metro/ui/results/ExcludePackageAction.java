package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.PackageIndex;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassOwner;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.PsiUtilCore;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.run.ElementFiles;
import stau.metro.run.MetricsResult;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.ProjectCode;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/// Exclude Package from Metrics, in the menu of a row of a package, or of a class, an interface or a method, whose
/// package it names: adds its directories to the list of code that the project excludes ([ExcludedCodeChange]), and with
/// them what is below, so its text says so when there are subpackages. A file of the package that is elsewhere, as
/// Kotlin allows, is added on its own. Not there for the default package, nor for a package without a file in the
/// project.
///
/// It asks first only when most of the project would go, as with the package at the top of it, which is easy to choose
/// from a class without seeing how much hangs from it. Any other time the notification that follows, with its Undo, is
/// enough.
final class ExcludePackageAction extends DumbAwareAction {

    private final Project project;
    private final MetricLevel level;
    private final String element;
    private final @Nullable SmartPsiElementPointer<?> pointer;

    /// What there is to exclude.
    ///
    /// @param text    the text of the item, which says what it is
    /// @param paths   the entries of the list
    /// @param leftOut what the project would leave out with them
    private record Found(@NotNull @Nls String text, @NotNull List<String> paths, @NotNull ProjectCode.LeftOut leftOut) {
    }

    private ExcludePackageAction(@NotNull Project project, @NotNull MetricLevel level, @NotNull String element,
                                 @Nullable SmartPsiElementPointer<?> pointer) {
        this.project = project;
        this.level = level;
        this.element = element;
        this.pointer = pointer;
    }

    /// The item for a row, none for a level without packages.
    ///
    /// @param results the results of the level of the row
    /// @param element the key of the row
    static @NotNull List<ExcludePackageAction> of(@NotNull Project project, @NotNull MetricLevel level,
                                                  @NotNull MetricsResult results, @NotNull String element) {
        return switch (level) {
            case PACKAGE, CLASS, INTERFACE, METHOD -> List.of(new ExcludePackageAction(project, level, element,
                    results.getElementPointerForMeasuredObject(element)));
            case PROJECT, MODULE, FILE_TYPE -> List.of();
        };
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    // In a read action of the platform
    @Override
    public void update(@NotNull AnActionEvent event) {
        final String name = packageName();
        final boolean named = name != null && !name.isEmpty();
        event.getPresentation().setEnabledAndVisible(named);
        if (named) {
            event.getPresentation().setText(textFor(name), false);
            event.getPresentation().setDescription(MetroBundle.message("excluded.package.hint"));
        }
    }

    private @Nls String textFor(String packageName) {
        return MetroBundle.message(hasSubpackages(packageName) ? "excluded.package.subpackages.action"
                : "excluded.package.action", packageName);
    }

    // Whether something of another package goes with it: a directory with code under one of its own
    private boolean hasSubpackages(String packageName) {
        return directoriesOf(project, packageName).stream().flatMap(directory -> Stream.of(directory.getChildren()))
                .anyMatch(child -> child.isDirectory() && ProjectCode.isIn(project, child));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        ReadAction.nonBlocking(() -> {
                    final String name = packageName();
                    final List<String> paths = name == null ? List.of() : pathsOf(project, name);
                    return new Found(name == null ? "" : textFor(name), paths, ProjectCode.leftOutWith(project, paths));
                }).inSmartMode(project).expireWhen(project::isDisposed)
                .finishOnUiThread(ModalityState.defaultModalityState(), this::exclude)
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    private void exclude(Found found) {
        if (found.paths().isEmpty()) {
            ExcludedCodeChange.tellNothingToExclude(project);
        } else if (!found.leftOut().isMost() || confirms(found)) {
            ExcludedCodeChange.exclude(project, found.paths());
        }
    }

    private boolean confirms(Found found) {
        final String question = MetroBundle.message("excluded.package.confirm",
                NumberTexts.formatCount(found.leftOut().then()), NumberTexts.formatCount(found.leftOut().all()));
        return Messages.showOkCancelDialog(project, question, found.text(),
                MetroBundle.message("excluded.package.confirm.ok"), Messages.getCancelButton(),
                Messages.getQuestionIcon()) == Messages.OK;
    }

    // Null when the element is no longer there, or its file has no packages
    private @Nullable String packageName() {
        if (level == MetricLevel.PACKAGE) {
            return element;
        }
        final VirtualFile file = ElementFiles.fileOf(pointer);
        return file != null && file.isValid()
                && PsiManager.getInstance(project).findFile(file) instanceof PsiClassOwner owner
                ? owner.getPackageName() : null;
    }

    /// The entries of the list for a package: its directories in the content of the project, and its files out of them.
    /// In a smart-mode read action.
    static @NotNull List<String> pathsOf(@NotNull Project project, @NotNull String packageName) {
        final Set<VirtualFile> excluded = new LinkedHashSet<>(directoriesOf(project, packageName));
        final PsiPackage ofJava = JavaPsiFacade.getInstance(project).findPackage(packageName);
        if (ofJava != null) {
            final Set<VirtualFile> directories = Set.copyOf(excluded);
            for (PsiClass type : ofJava.getClasses(GlobalSearchScope.projectScope(project))) {
                final VirtualFile file = PsiUtilCore.getVirtualFile(type.getNavigationElement());
                if (file != null && !VfsUtilCore.isUnder(file, directories)) {
                    excluded.add(file);
                }
            }
        }
        return excluded.stream().map(file -> ExcludedCode.entryFor(project, file)).filter(StringUtil::isNotEmpty)
                .sorted().toList();
    }

    private static List<VirtualFile> directoriesOf(Project project, String packageName) {
        final ProjectFileIndex index = ProjectFileIndex.getInstance(project);
        return PackageIndex.getInstance(project).getDirsByPackageName(packageName, false).findAll().stream()
                .filter(index::isInContent).toList();
    }
}
