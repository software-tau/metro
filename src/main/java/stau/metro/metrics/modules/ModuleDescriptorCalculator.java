package stau.metro.metrics.modules;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClassOwner;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiJavaModule;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiPackageAccessibilityStatement;
import com.intellij.psi.PsiRequiresStatement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.ResultSink;
import stau.metro.metrics.StagedSet;
import stau.metro.metrics.VisitingAccumulator;
import stau.metro.metrics.psi.ElementLocation;
import stau.metro.metrics.psi.TestSources;
import stau.metro.settings.ExcludedCode;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;

/// A measure of the `module-info.java` of a module of the IDE: its directives, counted, or the share of the packages
/// of the module that a kind of directive names. The module descriptor is the one in a production source root; when
/// the module also has one in a test root, that one is ignored. A module without a descriptor gets no row, so its
/// cell stays empty.
///
/// The packages of a module are those of its production code in the run that hold at least one class.
final class ModuleDescriptorCalculator extends VisitingAccumulator {

    // What each metric counts in the module descriptor: the distinct packages a kind of directive names, or the
    // directives themselves
    static final ToIntFunction<PsiJavaModule> EXPORTED_PACKAGES = module -> packageNames(module.getExports()).size();

    static final ToIntFunction<PsiJavaModule> OPENED_PACKAGES = module -> packageNames(module.getOpens()).size();

    static final ToIntFunction<PsiJavaModule> REQUIRES = module -> count(module.getRequires());

    static final ToIntFunction<PsiJavaModule> REQUIRES_TRANSITIVE = module -> {
        int count = 0;
        for (final PsiRequiresStatement statement : module.getRequires()) {
            final PsiModifierList modifiers = statement.getModifierList();
            if (modifiers != null && modifiers.hasModifierProperty(PsiModifier.TRANSITIVE)) {
                count++;
            }
        }
        return count;
    };

    static final ToIntFunction<PsiJavaModule> OPEN_MODULE = module -> module.hasModifierProperty(PsiModifier.OPEN) ? 1 : 0;

    static final ToIntFunction<PsiJavaModule> USES = module -> count(module.getUses());

    static final ToIntFunction<PsiJavaModule> PROVIDES = module -> count(module.getProvides());

    private final ToIntFunction<PsiJavaModule> measure;
    private final boolean shareOfPackages;

    // the modules that hold a file of the run, and the packages of their production code that hold a class
    private final Map<Module, StagedSet<String>> packagesByModule = new LinkedHashMap<>();

    /// @param shareOfPackages whether the value is the share of the packages of the module that the exports of the
    ///                        descriptor name (the exports of packages that are not among them do not count), or the
    ///                        measure itself
    ModuleDescriptorCalculator(Metric metric, ToIntFunction<PsiJavaModule> measure, boolean shareOfPackages) {
        super(metric);
        this.measure = measure;
        this.shareOfPackages = shareOfPackages;
    }

    // Everything is read here, so that no visitor walks the files
    @Override
    protected boolean acceptsFile(@NotNull PsiFile file) {
        final Module module = ElementLocation.moduleOf(file);
        if (module == null) {
            return false;
        }
        final StagedSet<String> packages = packagesByModule.computeIfAbsent(module, m -> staging.set());
        if (file instanceof PsiClassOwner owner && TestSources.isProductionCode(file)
                && owner.getClasses().length > 0) {
            packages.add(owner.getPackageName());
        }
        return false;
    }

    @Override
    public void finish(@NotNull ResultSink sink) {
        for (final Map.Entry<Module, StagedSet<String>> entry : packagesByModule.entrySet()) {
            final PsiJavaModule descriptor = descriptorOf(entry.getKey());
            if (descriptor == null) {
                continue;
            }
            if (shareOfPackages) {
                // only the packages of the denominator count: an exported package that the run does not measure
                // would make the share pass 100 %
                int exported = 0;
                for (final String name : packageNames(descriptor.getExports())) {
                    if (entry.getValue().contains(name)) {
                        exported++;
                    }
                }
                sink.record(metric, entry.getKey(), exported, entry.getValue().size());
            } else {
                sink.record(metric, entry.getKey(), measure.applyAsInt(descriptor));
            }
        }
    }

    @Override
    protected PsiElementVisitor createVisitor() {
        return new PsiElementVisitor() {
        };
    }

    // The module-info.java at the top of a production source root of the module that the project measures, the first one
    // if there are several
    private @Nullable PsiJavaModule descriptorOf(Module module) {
        final PsiManager psiManager = PsiManager.getInstance(context.getProject());
        for (final VirtualFile root : ModuleRootManager.getInstance(module).getSourceRoots(false)) {
            final VirtualFile descriptorFile = root.findChild(PsiJavaModule.MODULE_INFO_FILE);
            if (descriptorFile != null && !ExcludedCode.contains(context.getProject(), descriptorFile)
                    && psiManager.findFile(descriptorFile) instanceof PsiJavaFile javaFile
                    && TestSources.isProductionCode(javaFile)) {
                final PsiJavaModule descriptor = javaFile.getModuleDeclaration();
                if (descriptor != null) {
                    return descriptor;
                }
            }
        }
        return null;
    }

    private static Set<String> packageNames(Iterable<PsiPackageAccessibilityStatement> statements) {
        final Set<String> names = new HashSet<>();
        for (final PsiPackageAccessibilityStatement statement : statements) {
            final String name = statement.getPackageName();
            if (name != null) {
                names.add(name);
            }
        }
        return names;
    }

    private static int count(Iterable<?> statements) {
        int count = 0;
        for (final Object ignored : statements) {
            count++;
        }
        return count;
    }
}
