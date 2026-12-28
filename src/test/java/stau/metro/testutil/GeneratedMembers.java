package stau.metro.testutil;

import com.intellij.openapi.Disposable;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.augment.PsiAugmentProvider;
import com.intellij.psi.impl.light.LightMethod;
import com.intellij.psi.impl.light.LightPsiClassBuilder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/// Adds to the classes of a test members that nobody wrote, as the Lombok plugin of the IDE does: they are not in the
/// text of the class, but it has them, with their body.
public final class GeneratedMembers {

    private GeneratedMembers() {
    }

    /// Gives the class with that name the methods, each one the text of a whole method, until `parent` is disposed.
    public static void addMethods(@NotNull Disposable parent, @NotNull String className, @NotNull String... methods) {
        register(parent, className, PsiMethod.class, aClass -> Arrays.stream(methods)
                .map(text -> (PsiMethod) new LightMethod(aClass.getManager(), JavaPsiFacade
                        .getElementFactory(aClass.getProject()).createMethodFromText(text, aClass), aClass))
                .toList());
    }

    /// Gives the class with that name an empty nested class, until `parent` is disposed.
    public static void addNestedClass(@NotNull Disposable parent, @NotNull String className, @NotNull String nested) {
        register(parent, className, PsiClass.class, aClass -> List.of(new LightPsiClassBuilder(aClass, nested)));
    }

    private static <M extends PsiElement> void register(Disposable parent, String className, Class<M> kind,
                                                        Function<PsiClass, List<M>> members) {
        final PsiAugmentProvider provider = new PsiAugmentProvider() {
            @Override
            protected <Psi extends PsiElement> @NotNull List<Psi> getAugments(@NotNull PsiElement element,
                                                                             @NotNull Class<Psi> type,
                                                                             @Nullable String nameHint) {
                return type == kind && element instanceof PsiClass aClass && className.equals(aClass.getName())
                        ? members.apply(aClass).stream().map(type::cast).toList() : List.of();
            }
        };
        PsiAugmentProvider.EP_NAME.getPoint().registerExtension(provider, parent);
    }
}
