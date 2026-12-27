package stau.metro.changes;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.testFramework.ExtensionTestUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/// A version control system that tells the changes that a test gives it, or that the project does not use at first.
public final class FakeChanges implements LocalChangesProvider {

    private volatile @Nullable Supplier<List<ChangedText>> changes = null;

    private FakeChanges() {
    }

    /// Puts it in the place of the others while the parent lives.
    public static @NotNull FakeChanges install(@NotNull Disposable parent) {
        final FakeChanges fake = new FakeChanges();
        ExtensionTestUtil.maskExtensions(EP_NAME, List.of(fake), parent);
        return fake;
    }

    public void are(@NotNull Supplier<List<ChangedText>> now) {
        changes = now;
    }

    @Override
    public boolean isAvailable(@NotNull Project project) {
        return changes != null;
    }

    @Override
    public @NotNull List<ChangedText> changes(@NotNull Project project) {
        return Objects.requireNonNull(changes).get();
    }
}
