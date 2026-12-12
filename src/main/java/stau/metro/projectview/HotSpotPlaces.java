package stau.metro.projectview;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.PackageIndex;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.util.PsiUtilCore;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsResult;
import stau.metro.run.MetricsRun;
import stau.metro.thresholds.Severity;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// The hot spots of a run, every value beyond a threshold whether accepted or not, each with the nodes of the Project
/// view it is in: what the marks ([Marks]) are worked out from, with the acceptances of the moment. It is all the
/// marks keep of a run: no PSI, no pointer, no value within the thresholds, so the run itself can go once its tab is
/// closed, and a change of the acceptances only filters these again ([#marks]), without a read action.
///
/// The hot spots are those of [HotSpotFinder#find] without acceptances, the code path of the Summary, the exports and
/// the headless command. Each one is placed where its element is:
///
/// - a method, class or interface in its file, the folders above it up to the top of the content of the project, the
///   package of its folder and the packages above it (over all modules and within the module of the folder), and its
///   module;
/// - a package in itself and the packages above it, in its folders in the content of the project and the folders above
///   them, in the same packages within the module of each folder, and in those modules;
/// - a module in itself, its content roots and the folders above them.
///
/// The project and the file types are no node of the Project view: their hot spots are left out. Immutable.
final class HotSpotPlaces {

    /// No hot spot.
    static final HotSpotPlaces NONE = new HotSpotPlaces(List.of());

    // A hot spot: the key of its row and its values beyond a threshold, which the acceptances are checked against, and
    // the nodes it is in, none twice
    private record Placed(@NotNull String element, @NotNull List<Crossing> crossings,
                          @NotNull List<VirtualFile> files, @NotNull List<String> packages,
                          @NotNull List<Marks.PackageInModule> packagesInModules, @NotNull List<String> modules) {
    }

    private final List<Placed> placed;

    private HotSpotPlaces(@NotNull List<Placed> placed) {
        this.placed = placed;
    }

    /// Finds the hot spots of the run and where they are, in a read action, off the EDT: it reads the files of their
    /// elements and the folders of their packages and modules.
    ///
    /// @param profile the profile whose thresholds make the hot spots
    static @NotNull HotSpotPlaces of(@NotNull Project project, @NotNull MetricsRun run,
                                     @NotNull MetricsProfile profile) {
        final Locator locator = new Locator(project);
        final List<Placed> placed = new ArrayList<>();
        for (HotSpot hotSpot : HotSpotFinder.find(run, null, profile, Acceptances.NONE, false).hotSpots()) {
            ProgressManager.checkCanceled();
            final Placed one = locator.place(run.getResults(hotSpot.level()), hotSpot);
            if (one != null) {
                placed.add(one);
            }
        }
        return placed.isEmpty() ? NONE : new HotSpotPlaces(List.copyOf(placed));
    }

    boolean isEmpty() {
        return placed.isEmpty();
    }

    /// The marks of the hot spots with the acceptances given: a value they cover ([Acceptances#covers], the rule of the
    /// Summary) does not count, and a hot spot whose every value is covered is not marked. Reads no PSI.
    @NotNull Marks marks(@NotNull Acceptances acceptances) {
        final Marks.Builder builder = new Marks.Builder();
        for (Placed one : placed) {
            Severity worst = null;
            for (Crossing crossing : one.crossings()) {
                if (!acceptances.covers(crossing.metric(), one.element(), crossing.value(), crossing.limit())
                        && (worst == null || crossing.severity().compareTo(worst) > 0)) {
                    worst = crossing.severity();
                }
            }
            if (worst != null) {
                builder.add(worst, one.files(), one.packages(), one.packagesInModules(), one.modules());
            }
        }
        return builder.build();
    }

    // Finds the nodes each hot spot is in
    private static final class Locator {

        private final ModuleManager moduleManager;
        private final ProjectFileIndex index;
        private final PackageIndex packageIndex;

        Locator(@NotNull Project project) {
            moduleManager = ModuleManager.getInstance(project);
            index = ProjectFileIndex.getInstance(project);
            packageIndex = PackageIndex.getInstance(project);
        }

        // Null for a hot spot that is in no node
        @Nullable Placed place(@NotNull MetricsResult results, @NotNull HotSpot hotSpot) {
            final Set<VirtualFile> files = new LinkedHashSet<>();
            final Set<String> packages = new LinkedHashSet<>();
            final Set<Marks.PackageInModule> packagesInModules = new LinkedHashSet<>();
            final Set<String> modules = new LinkedHashSet<>();
            final String element = hotSpot.element();
            switch (hotSpot.level()) {
                case METHOD, CLASS, INTERFACE -> {
                    final VirtualFile file = fileOf(results.getElementPointerForMeasuredObject(element));
                    if (file != null && index.isInContent(file)) {
                        files.add(file);
                        addFolder(file.getParent(), files, packages, packagesInModules, modules);
                    }
                }
                case PACKAGE -> {
                    addPackage(element, packages);
                    for (VirtualFile folder : packageIndex.getDirsByPackageName(element, false).findAll()) {
                        addFolder(folder, files, packages, packagesInModules, modules);
                    }
                }
                case MODULE -> {
                    modules.add(element);
                    // By its name, the key of its row: the Module of the run is disposed by a new sync of the build
                    final Module module = moduleManager.findModuleByName(element);
                    if (module != null) {
                        for (VirtualFile root : ModuleRootManager.getInstance(module).getContentRoots()) {
                            addFolder(root, files, packages, packagesInModules, modules);
                        }
                    }
                }
                case PROJECT, FILE_TYPE -> {
                    return null;
                }
            }
            if (files.isEmpty() && packages.isEmpty() && modules.isEmpty()) {
                return null;
            }
            return new Placed(element, hotSpot.crossings(), List.copyOf(files), List.copyOf(packages),
                    List.copyOf(packagesInModules), List.copyOf(modules));
        }

        // The folder and those above it in the content of the project, the package of the folder and those above it,
        // over all modules and within the module of the folder, and that module
        private void addFolder(@Nullable VirtualFile folder, Set<VirtualFile> files, Set<String> packages,
                               Set<Marks.PackageInModule> packagesInModules, Set<String> modules) {
            if (folder == null || !index.isInContent(folder)) {
                return;
            }
            final Module module = index.getModuleForFile(folder);
            if (module != null) {
                modules.add(module.getName());
            }
            final String packageName = packageIndex.getPackageNameByDirectory(folder);
            if (packageName != null) {
                final Set<String> names = new LinkedHashSet<>();
                addPackage(packageName, names);
                packages.addAll(names);
                if (module != null) {
                    for (String name : names) {
                        packagesInModules.add(new Marks.PackageInModule(module.getName(), name));
                    }
                }
            }
            for (VirtualFile each = folder; each != null && index.isInContent(each); each = each.getParent()) {
                if (!files.add(each)) {
                    break;   // the folders above it are in already
                }
            }
        }

        // The package and those above it; the default package, which is no node, is left out
        private static void addPackage(@NotNull String name, Set<String> packages) {
            for (String each = name; !each.isEmpty(); each = each.substring(0, Math.max(0, each.lastIndexOf('.')))) {
                if (!packages.add(each)) {
                    break;
                }
            }
        }

        // The file of the element: from the pointer, or from the element (a light class that stands for Kotlin code)
        private static @Nullable VirtualFile fileOf(@Nullable SmartPsiElementPointer<?> pointer) {
            if (pointer == null) {
                return null;
            }
            final VirtualFile file = pointer.getVirtualFile();
            if (file != null) {
                return file;
            }
            final PsiElement element = pointer.getElement();
            if (element == null) {
                return null;
            }
            final VirtualFile own = PsiUtilCore.getVirtualFile(element);
            return own != null ? own : PsiUtilCore.getVirtualFile(element.getNavigationElement());
        }
    }
}
