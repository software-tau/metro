package stau.metro.changes;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.profile.codeInspection.InspectionProjectProfileManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.LiveValue;
import stau.metro.editor.MeasuredElement;
import stau.metro.editor.ThresholdInspection;
import stau.metro.hotspots.Crossing;
import stau.metro.run.SmartReadAction;
import stau.metro.run.TraversedFiles;
import stau.metro.thresholds.Severity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/// Tells which classes, interfaces and methods the changes of some files made worse or better. It gives each element of
/// the changed files, before and after, the values that the editor shows ([FileMetrics]), finds which one each element
/// was ([ElementMatcher]) and compares their values ([ValueChange#of]).
///
/// **What counts.** An element got worse when a value goes beyond a threshold now, or was beyond it and goes further. A
/// new element counts when it is beyond a threshold. Nothing else does: neither a value within its thresholds, however
/// much it grew, nor the code that only moved, was renamed, was formatted in another way or was taken out of an element
/// as bad as it, nor a value that the project accepted or that the code asks the inspection not to report. In doubt an
/// element is new. A class that gets the methods of another one does get worse if that takes it beyond a threshold of
/// size: it is larger.
///
/// The thresholds are those of the profile of the inspection, whose option to report only the errors counts here too.
/// Only the files that a run measures are compared, and only some metrics ([ComparableMetrics]).
///
/// A check that raises an alarm for nothing is switched off, so whatever is not certain stays quiet. The one of a commit,
/// which stops who is working, tells even less ([ChangesReport#isWorthTellingBeforeCommit]).
public final class ChangesCheck {

    // What got better at the end. The methods go before the classes, whose totals grow because of them, and what changed
    // most goes first: how far beyond a threshold a value is may come from long ago. Of an element, its first value counts
    private static final Comparator<ElementChange> ORDER =
            Comparator.comparing((ElementChange change) -> change.kind() == ElementChange.Kind.BETTER)
                    .thenComparing(change -> change.element().level() != MetricLevel.METHOD)
                    .thenComparing(ElementChange::kind)
                    .thenComparing(change -> change.values().getFirst().size(), Comparator.reverseOrder());

    private final Project project;
    private final List<Version> before = new ArrayList<>();
    private final List<Version> after = new ArrayList<>();
    // the files after the changes, by their number, and before them
    private final List<Side> sides = new ArrayList<>();
    private final Map<Integer, Side> sidesBefore = new HashMap<>();
    private final List<String> conflicts = new ArrayList<>();
    private int files = 0;
    private int accepted = 0;

    private ChangesCheck(@NotNull Project project) {
        this.project = project;
    }

    /// One version of a file.
    private record Side(@Nullable VirtualFile file, @NotNull FileMetrics metrics, @NotNull List<Version> elements,
                        boolean onlyErrors) {
    }

    /// Compares the changes. Neither in the EDT nor in a read action: it takes one for each version of a file, waiting
    /// for the indexes, and gives way to the edits. It reports to the progress indicator of the thread, which cancels it.
    public static @NotNull ChangesReport of(@NotNull Project project, @NotNull List<ChangedText> changes) {
        return new ChangesCheck(project).compare(changes);
    }

    private ChangesReport compare(List<ChangedText> changes) {
        // an edit of a moment ago may not have reached the code yet
        ReadAction.nonBlocking(() -> null).withDocumentsCommitted(project).executeSynchronously();
        final ProgressIndicator progress = ProgressManager.getInstance().getProgressIndicator();
        for (int i = 0; i < changes.size(); i++) {
            ProgressManager.checkCanceled();
            if (progress != null && !progress.isIndeterminate()) {
                progress.setFraction((double) i / changes.size());
            }
            read(changes.get(i), i);
        }
        return report(new ElementMatcher(before, after));
    }

    private void read(ChangedText change, int number) {
        if (change.inConflict()) {
            sides.add(null);
            conflicts.add(change.name());
            return;
        }
        final Side now = SmartReadAction.compute(project, () -> after(change, number));
        // a file that no run measures now is not compared, whatever it was; a deleted one tells where its code went
        sides.add(now);
        if (now != null) {
            after.addAll(now.elements());
        } else if (change.file() != null) {
            return;
        }
        if (change.before() != null) {
            final Side was = SmartReadAction.compute(project, () -> before(change, number));
            if (was != null) {
                sidesBefore.put(number, was);
                before.addAll(was.elements());
            }
        }
        files++;
    }

    private @Nullable Side after(ChangedText change, int number) {
        final VirtualFile file = change.file();
        final PsiFile psi = file != null && file.isValid() ? PsiManager.getInstance(project).findFile(file) : null;
        if (psi == null || !TraversedFiles.isTraversable(psi)) {
            return null;
        }
        return sideOf(file, change.after() == null ? psi
                : TextCopy.of(project, file.getName(), change.after(), psi), number);
    }

    private @Nullable Side before(ChangedText change, int number) {
        final VirtualFile file = change.file();
        final PsiFile now = file != null && file.isValid() ? PsiManager.getInstance(project).findFile(file) : null;
        return sideOf(file, TextCopy.of(project, change.name(), Objects.requireNonNull(change.before()), now), number);
    }

    // The elements of a version of a file and their values, or null if the editor does not measure it
    private static @Nullable Side sideOf(@Nullable VirtualFile file, PsiFile psi, int number) {
        if (!FileMetrics.measures(psi)) {
            return null;
        }
        final ThresholdInspection inspection = inspectionOf(psi);
        final FileMetrics metrics = FileMetrics.judged(psi, ComparableMetrics::contains);
        final String text = psi.getText();
        final List<Version> elements = new ArrayList<>();
        for (final MeasuredElement element : metrics.elements()) {
            elements.add(new Version(number, element, element.codeIn(text),
                    !element.beyond().isEmpty() && isSuppressed(inspection, psi, element)));
        }
        return new Side(file, metrics, elements, inspection.onlyErrors);
    }

    // The inspection with the options that the project has for it, also while it is switched off
    private static ThresholdInspection inspectionOf(PsiFile file) {
        return InspectionProjectProfileManager.getInstance(file.getProject()).getCurrentProfile()
                .getUnwrappedTool(ThresholdInspection.SHORT_NAME, file) instanceof ThresholdInspection inspection
                ? inspection : new ThresholdInspection();
    }

    private static boolean isSuppressed(ThresholdInspection inspection, PsiFile file, MeasuredElement element) {
        // what is at the beginning of a file is of its first element, not of the class of the file
        final PsiElement name = element.ofFile() ? file : file.findElementAt(element.offset());
        return name != null && inspection.isSuppressedFor(name);
    }

    // ---------- what changed

    private ChangesReport report(ElementMatcher matcher) {
        final List<ElementChange> found = new ArrayList<>();
        for (final Version one : after) {
            ProgressManager.checkCanceled();
            final ElementChange change = changeOf(one, matcher);
            if (change != null) {
                found.add(change);
            }
        }
        found.sort(ORDER);
        final List<FileMetrics> judged =
                sides.stream().filter(Objects::nonNull).map(Side::metrics).filter(FileMetrics::hasThresholds).toList();
        final Set<Metric> metrics = new LinkedHashSet<>();
        judged.stream().map(FileMetrics::judgedMetrics).forEach(metrics::addAll);
        return new ChangesReport(List.copyOf(found), files, accepted, profileName(),
                metrics.stream().anyMatch(ComparableMetrics::contains),
                metrics.stream().filter(metric -> !ComparableMetrics.contains(metric)).toList(),
                List.copyOf(conflicts), failed());
    }

    private List<Metric> failed() {
        return Stream.concat(sides.stream().filter(Objects::nonNull), sidesBefore.values().stream())
                .flatMap(side -> side.metrics().failedMetrics().stream()).distinct().toList();
    }

    private @Nullable String profileName() {
        return sides.stream().filter(Objects::nonNull).map(side -> side.metrics().profileName())
                .filter(Objects::nonNull).findFirst().orElse(null);
    }

    private @Nullable ElementChange changeOf(Version one, ElementMatcher matcher) {
        final Side side = Objects.requireNonNull(sides.get(one.file()));
        final Version was = matcher.before(one);
        if (was != null && one.hasCodeOf(was)) {
            return null;
        }
        final List<ValueChange> worse = new ArrayList<>();
        final List<ValueChange> better = new ArrayList<>();
        for (final LiveValue value : one.element().values()) {
            if (was != null && !isKnown(value, was)) {
                continue;
            }
            final ValueChange change = ValueChange.of(value, was == null ? null : was.valueOf(value));
            if (change != null && !change.worse()) {
                better.add(change);
            } else if (change != null && isReported(value, one, side) && (was != null || !matcher.isTakenOut(one, value))) {
                if (value.accepted()) {
                    accepted++;
                } else {
                    worse.add(change);
                }
            }
        }
        if (worse.isEmpty() && better.isEmpty()) {
            return null;
        }
        final ElementChange.Kind kind = worse.isEmpty() ? ElementChange.Kind.BETTER
                : was == null ? ElementChange.Kind.NEW : ElementChange.Kind.WORSE;
        worse.sort(Comparator.comparing(change -> change.after().crossing(), Comparator.nullsLast(Crossing.WORST_FIRST)));
        worse.addAll(better);
        return new ElementChange(kind, one.element(), was == null ? null : was.element(), List.copyOf(worse),
                Objects.requireNonNull(side.file()), side.metrics());
    }

    // Whether the inspection would report a value beyond a threshold
    private static boolean isReported(LiveValue value, Version one, Side side) {
        return !one.suppressed() && (!side.onlyErrors() || value.assessment().severity() == Severity.ERROR);
    }

    // Whether it is known what the value was before, or that there was none, as an abstract method has fewer values
    // than one with a body: not if its computation failed
    private boolean isKnown(LiveValue value, Version was) {
        final Side side = Objects.requireNonNull(sidesBefore.get(was.file()));
        return was.valueOf(value) != null || !side.metrics().failedMetrics().contains(value.metric());
    }
}
