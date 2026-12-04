package stau.metro.editor;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/// Helpers of the editor tests.
final class EditorTestSupport {

    private EditorTestSupport() {
    }

    /// Computes the work in a thread of the pool, in a read action and with a progress indicator, off the EDT as the
    /// daemon computes hints and problems (the Kotlin Analysis API refuses the EDT), and waits for it on the EDT;
    /// what the work throws is thrown here.
    static <T> T inBackground(@NotNull Supplier<T> work) {
        final CompletableFuture<T> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                future.complete(ProgressManager.getInstance().runProcess(
                        () -> ReadAction.computeBlocking(work::get), new EmptyProgressIndicator()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 60_000);
    }

    /// A Java file of package `p` with `classes` classes of `methods` methods each, for the performance test.
    static @NotNull String bigJavaFile(int classes, int methods) {
        final StringBuilder source = new StringBuilder("package p;\n\n");
        for (int c = 0; c < classes; c++) {
            source.append(bigJavaClass(c, methods)).append('\n');
        }
        return source.toString();
    }

    /// The Kotlin twin of [#bigJavaFile].
    static @NotNull String bigKotlinFile(int classes, int methods) {
        final StringBuilder source = new StringBuilder("package p\n\n");
        for (int c = 0; c < classes; c++) {
            source.append(bigKotlinClass(c, methods)).append('\n');
        }
        return source.toString();
    }

    /// A Java class `Big<index>` with `methods` methods of 38 lines each, with branches, loops, nesting, `try` and
    /// boolean chains.
    private static @NotNull String bigJavaClass(int index, int methods) {
        final StringBuilder source = new StringBuilder("class Big").append(index).append(" {\n\n")
                .append("    private int total;\n\n");
        for (int m = 0; m < methods; m++) {
            source.append("""
                        /** Method %1$d. */
                        public int method%1$d(int a, int b, boolean flag) {
                            int result = 0;
                            for (int i = 0; i < a; i++) {
                                if (i %% 2 == 0 && flag) {
                                    result += i;
                                } else if (i %% 3 == 0 || b > i) {
                                    result -= i;
                                } else {
                                    while (result > b) {
                                        result /= 2;
                                        if (result == 7) {
                                            break;
                                        }
                                    }
                                }
                            }
                            switch (a) {
                                case 1: result++; break;
                                case 2: result += 2; break;
                                default: result += 3;
                            }
                            try {
                                total += result / (b - a);
                            } catch (ArithmeticException e) {
                                total = 0;
                            }
                            // a comment
                            if (flag) {
                                for (int j = 0; j < b; j++) {
                                    if (j > a) {
                                        result += j > 10 ? 1 : 2;
                                    }
                                }
                            }
                            result = flag ? result : -result;
                            return result + total;
                        }

                    """.formatted(m));
        }
        return source.append("}\n").toString();
    }

    /// The Kotlin twin of [#bigJavaClass]: a class `Big<index>` with `methods` functions of 38 lines each.
    private static @NotNull String bigKotlinClass(int index, int methods) {
        final StringBuilder source = new StringBuilder("class Big").append(index).append(" {\n\n")
                .append("    private var total = 0\n\n");
        for (int m = 0; m < methods; m++) {
            source.append("""
                        /** Function %1$d. */
                        fun method%1$d(a: Int, b: Int, flag: Boolean): Int {
                            var result = 0
                            for (i in 0 until a) {
                                if (i %% 2 == 0 && flag) {
                                    result += i
                                } else if (i %% 3 == 0 || b > i) {
                                    result -= i
                                } else {
                                    while (result > b) {
                                        result /= 2
                                        if (result == 7) {
                                            break
                                        }
                                    }
                                }
                            }
                            when (a) {
                                1 -> result++
                                2 -> result += 2
                                else -> result += 3
                            }
                            try {
                                total += result / (b - a)
                            } catch (e: ArithmeticException) {
                                total = 0
                            }
                            // a comment
                            if (flag) {
                                for (j in 0 until b) {
                                    if (j > a) {
                                        result += if (j > 10) 1 else 2
                                    }
                                }
                            }
                            result = if (flag) result else -result
                            return result + total
                        }

                    """.formatted(m));
        }
        return source.append("}\n").toString();
    }
}
