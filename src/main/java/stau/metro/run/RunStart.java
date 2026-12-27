package stau.metro.run;

import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.TimeUnit;

/// When a run began to read the code, to tell which files have changed after it: their values may be other ones now.
///
/// @param millis the time, in milliseconds since the epoch; [Long#MAX_VALUE] if it is not known, as for a run read from
///               a snapshot, and then no file has changed after it
public record RunStart(long millis) {

    public static @NotNull RunStart of(@NotNull MetricsRun run) {
        final Long startedAt = run.getStartedAt();
        final TimeStamp end = run.getTimestamp();
        if (startedAt == null || end == null) {
            return new RunStart(Long.MAX_VALUE);
        }
        // The clock of the start may stop while the computer sleeps, and would then give a later time than the end
        final long byElapsed =
                System.currentTimeMillis() - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
        return new RunStart(Math.min(byElapsed, end.moment().toInstant().toEpochMilli()));
    }

    /// Whether the file was written after the run began, or is edited and not saved, as the files are saved before a
    /// run.
    public boolean isBeforeChangeOf(@NotNull VirtualFile file) {
        return millis != Long.MAX_VALUE
                && (file.getTimeStamp() > millis || FileDocumentManager.getInstance().isFileModified(file));
    }
}
