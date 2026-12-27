package stau.metro.newcode;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.ExtensionTestUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.UnreadableChangeException;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/// A version control system that a test tells what every file was.
public final class FakeBase implements BaseVersionProvider {

    private volatile BaseVersion version;
    private volatile CountDownLatch open = new CountDownLatch(0);
    private final AtomicInteger read = new AtomicInteger();

    /// Puts it in the place of the others while the parent lives; the files are out of version control at first.
    public static @NotNull FakeBase install(@NotNull Disposable parent) {
        final FakeBase base = new FakeBase();
        ExtensionTestUtil.maskExtensions(EP_NAME, List.of(base), parent);
        return base;
    }

    /// Sets the text of the files, or `null` for new ones, in the branch or in the last commit.
    public @NotNull FakeBase was(@Nullable String branch, @Nullable String text) {
        version = new BaseVersion() {
            @Override
            public @Nullable String branch() {
                return branch;
            }

            @Override
            public @NotNull Object id() {
                return List.of(String.valueOf(branch), String.valueOf(text));
            }

            @Override
            public @Nullable String text() {
                read.incrementAndGet();
                return text;
            }
        };
        return this;
    }

    /// The version cannot be read.
    public void fails() {
        version = new BaseVersion() {
            @Override
            public @Nullable String branch() {
                return null;
            }

            @Override
            public @NotNull Object id() {
                return "unreadable";
            }

            @Override
            public String text() {
                throw new UnreadableChangeException("Shop.java", null);
            }
        };
    }

    /// Makes the next answers wait until the latch opens.
    public @NotNull CountDownLatch hold() {
        final CountDownLatch latch = new CountDownLatch(1);
        open = latch;
        return latch;
    }

    /// How many times a text was read.
    public int read() {
        return read.get();
    }

    @Override
    public @Nullable BaseVersion baseOf(@NotNull Project project, @NotNull VirtualFile file) {
        try {
            open.await();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        return version;
    }
}
