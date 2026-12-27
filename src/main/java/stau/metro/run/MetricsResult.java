package stau.metro.run;

import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Aggregation;
import stau.metro.core.Metric;
import stau.metro.profile.MetricsProfile;
import stau.metro.thresholds.Assessment;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/// The values of the metrics of one level: for each metric, the value of each measured object (the element of the
/// level, by its key). A value is kept as a numerator and a denominator, so that a ratio can be added up exactly;
/// the value is their quotient.
///
/// The rows are the measured objects, in the order of their names, so that a run does not depend on the order the
/// elements were traversed; the metrics are in the order they were first posted. Not thread-safe.
///
/// **Elements with the same name.** A run asks [#keyFor] for the key of each class, interface or method it records,
/// with the origin of the element: two elements of different origins with the same key (a class in two modules)
/// get a row each, with a qualified key ([RowKeys]), and the row recorded first is renamed when the second one comes.
/// Values posted directly ([#postValue], a snapshot) are filed under the key given.
public class MetricsResult {

    // Each key as first posted, in the order of the rows: every metric of an element shares that one instance
    private final Map<String, String> keys = new TreeMap<>();
    private final Map<Metric, Map<String, Fraction>> values = new LinkedHashMap<>();
    private final Map<String, SmartPsiElementPointer<?>> pointers = new HashMap<>();
    private final Map<String, Object> originals = new HashMap<>();
    // The module and the package of the elements declared in a file, of a run measured here
    private final Map<String, ElementPlace> places = new HashMap<>();
    // The origin of the element of each plain key given to keyFor, while only one origin has it
    private final Map<String, RowOrigin> origins = new HashMap<>();
    // The plain keys that elements of several origins share, with the qualified key of each origin; also that of a
    // single element whose row was given a key of another result (alignKeys)
    private final Map<String, Map<RowOrigin, String>> clashes = new HashMap<>();

    public void postValue(Metric metric, String measured, double value) {
        postValue(metric, measured, value, 1.0);
    }

    public void postValue(Metric metric, String measured, double numerator, double denominator) {
        final String key = canonicalKey(measured);
        keys.putIfAbsent(key, key);
        values.computeIfAbsent(metric, m -> new LinkedHashMap<>()).put(key, new Fraction(numerator, denominator));
    }

    /// The key to file the values of an element under, given its plain key (a qualified name, a signature) and
    /// where it is declared: the plain key while no element of another origin has had it; the key qualified with the
    /// origin otherwise, and then the rows already filed under the plain key, or under a qualifier that no longer
    /// tells them apart, are renamed (values, element and original) to their new qualified key.
    ///
    /// @param origin `null` if not known: the element goes with the row the key names, the first one on a clash
    @NotNull
    String keyFor(@NotNull String key, @Nullable RowOrigin origin) {
        Map<RowOrigin, String> clash = clashes.get(key);
        if (origin == null) {
            return clash == null ? key : clash.values().iterator().next();
        }
        if (clash == null) {
            final RowOrigin known = origins.putIfAbsent(key, origin);
            if (known == null || known.equals(origin)) {
                return key;
            }
            origins.remove(key);
            clash = new LinkedHashMap<>();
            clash.put(known, key);
            clashes.put(key, clash);
        } else {
            final String qualified = clash.get(origin);
            if (qualified != null) {
                return qualified;
            }
        }
        final List<RowOrigin> all = new ArrayList<>(clash.keySet());
        all.add(origin);
        final Map<RowOrigin, String> qualifiers = RowKeys.qualifiers(all);
        final Map<String, String> renames = new HashMap<>();
        for (Map.Entry<RowOrigin, String> entry : clash.entrySet()) {
            final String qualified = RowKeys.qualified(key, qualifiers.get(entry.getKey()));
            if (!qualified.equals(entry.getValue())) {
                renames.put(entry.getValue(), qualified);
                entry.setValue(qualified);
            }
        }
        final String qualified = RowKeys.qualified(key, qualifiers.get(origin));
        clash.put(origin, qualified);
        renameRows(renames);
        return qualified;
    }

    /// Gives the rows the keys that their elements have in results of more files, for a result that did not measure
    /// every element: `com.acme.Util` is `com.acme.Util [app]` where the one of another module was measured too. For
    /// each row, the first set of keys that has its key, or its plain key with a qualifier its origin can get
    /// ([RowKeys#possibleQualifiers]), decides; a row that none of them has keeps its key. So do two rows that would
    /// get the same one, as it cannot be told which of them is the one of the reference.
    ///
    /// @param references the keys of the elements of this level in each reference, in order of precedence
    void alignKeys(@NotNull List<Set<String>> references) {
        final Map<String, String> aligned = new HashMap<>();
        final Map<String, Integer> uses = new HashMap<>();
        originsByKey().forEach((key, origin) -> {
            final String other = keyIn(references, key, origin);
            if (!other.equals(key)) {
                aligned.put(key, other);
                uses.merge(other, 1, Integer::sum);
            }
        });
        aligned.values().removeIf(key -> uses.get(key) > 1 || keys.containsKey(key));
        giveKeys(aligned);
    }

    /// The keys that the element of a row of a run of part of the project can have in the results of more files and in
    /// the acceptances of the project, its own first: `com.acme.Util`, the only one of its name in a run of the files
    /// changed in `app`, may be `com.acme.Util [app]` there, and the other way round ([RowKeys#possibleKeys]). Not
    /// those that the element of another row could have too, as they do not tell which of the two is meant: with a
    /// row for the class of `app` and one for that of `lib`, `com.acme.Util` is of neither.
    ///
    /// Only its own key when it is not known where the element is declared (a snapshot, an aggregate) or without such
    /// a row. A run of the whole project has the keys that count: see [MetricsRun#possibleKeys].
    public @NotNull List<String> possibleKeys(@NotNull String key) {
        final String plain = RowKeys.plain(key);
        final Map<RowOrigin, String> clash = clashes.get(plain);
        RowOrigin origin = clash == null && plain.equals(key) ? origins.get(plain) : null;
        final Set<String> ofOthers = new HashSet<>();
        if (clash != null) {
            for (Map.Entry<RowOrigin, String> entry : clash.entrySet()) {
                if (entry.getValue().equals(key)) {
                    origin = entry.getKey();
                } else if (keys.containsKey(entry.getValue())) {
                    ofOthers.addAll(RowKeys.possibleKeys(plain, entry.getKey()));
                }
            }
        }
        if (origin == null || !keys.containsKey(key)) {
            return List.of(key);
        }
        final Set<String> possible = new LinkedHashSet<>(RowKeys.possibleKeys(plain, origin));
        possible.removeAll(ofOthers);
        possible.remove(key);
        final List<String> ownFirst = new ArrayList<>(possible.size() + 1);
        ownFirst.add(key);
        ownFirst.addAll(possible);
        return ownFirst;
    }

    /// This result, compared with one of a run of part of the project, with the keys that the run gives the elements
    /// of both: the row of `com.acme.Util [app]` is that of `com.acme.Util` where the run did not measure the one of
    /// another module. For each row that this result does not have, the first of the other keys of its element
    /// ([#possibleKeys]) that it does have.
    ///
    /// @return a copy, or this same result when there is nothing to rename
    @NotNull MetricsResult withKeysOf(@NotNull MetricsResult partOfProject) {
        final Map<String, String> renames = new HashMap<>();
        for (String key : partOfProject.keys.keySet()) {
            if (!keys.containsKey(key)) {
                partOfProject.possibleKeys(key).stream().filter(keys::containsKey).findFirst()
                        .ifPresent(other -> renames.put(other, key));
            }
        }
        if (renames.isEmpty()) {
            return this;
        }
        final MetricsResult renamed = withMetrics(metric -> true);
        renamed.giveKeys(renames);
        return renamed;
    }

    /// This result, of a run of part of the project, without the rows that cannot be compared with `other`: those with
    /// a plain key that `other` has only with qualifiers, as it measured several elements of the name and this one
    /// does not tell which of them its row is.
    ///
    /// @return a copy, or this same result when there is no such row
    @NotNull MetricsResult withoutNamesSharedIn(@NotNull MetricsResult other) {
        final Set<String> shared = new HashSet<>();
        for (String key : other.keys.keySet()) {
            final String plain = RowKeys.plain(key);
            if (!plain.equals(key) && !other.keys.containsKey(plain) && keys.containsKey(plain)) {
                shared.add(plain);
            }
        }
        return shared.isEmpty() ? this
                : withRows(keys.keySet().stream().filter(key -> !shared.contains(key)).toList());
    }

    // Renames the rows, and the elements given to keyFor with them, so that it is still known where each is declared
    private void giveKeys(Map<String, String> renames) {
        if (renames.isEmpty()) {
            return;
        }
        renames.forEach((key, renamed) -> {
            final String plain = RowKeys.plain(key);
            final RowOrigin only = plain.equals(key) ? origins.remove(plain) : null;
            if (only != null) {
                final Map<RowOrigin, String> clash = new LinkedHashMap<>();
                clash.put(only, renamed);
                clashes.put(plain, clash);
            } else if (clashes.containsKey(plain)) {
                clashes.get(plain).replaceAll((origin, known) -> known.equals(key) ? renamed : known);
            }
        });
        renameRows(renames);
    }

    // The origin of each row whose element was given a key by keyFor
    private Map<String, RowOrigin> originsByKey() {
        final Map<String, RowOrigin> byKey = new HashMap<>(origins);
        for (Map<RowOrigin, String> clash : clashes.values()) {
            clash.forEach((origin, key) -> byKey.put(key, origin));
        }
        byKey.keySet().retainAll(keys.keySet());
        return byKey;
    }

    private static String keyIn(List<Set<String>> references, String key, RowOrigin origin) {
        final String plain = RowKeys.plain(key);
        for (Set<String> reference : references) {
            if (reference.contains(key)) {
                return key;
            }
            for (String qualifier : RowKeys.possibleQualifiers(origin)) {
                final String qualified = RowKeys.qualified(plain, qualifier);
                if (reference.contains(qualified)) {
                    return qualified;
                }
            }
        }
        return key;
    }

    // Moves each row to its new key, all of them at once, so that a new key may be the old key of another row
    private void renameRows(Map<String, String> renames) {
        final List<String> renamed = new ArrayList<>(renames.size());
        for (Map.Entry<String, String> rename : renames.entrySet()) {
            if (keys.remove(rename.getKey()) != null) {
                renamed.add(rename.getValue());
            }
        }
        for (String key : renamed) {
            keys.put(key, key);
        }
        for (Map<String, Fraction> ofMetric : values.values()) {
            moveEntries(ofMetric, renames);
        }
        moveEntries(pointers, renames);
        moveEntries(originals, renames);
        moveEntries(places, renames);
    }

    private static <V> void moveEntries(Map<String, V> map, Map<String, String> renames) {
        final Map<String, V> moved = new HashMap<>();
        for (Map.Entry<String, String> rename : renames.entrySet()) {
            final V value = map.remove(rename.getKey());
            if (value != null) {
                moved.put(rename.getValue(), value);
            }
        }
        map.putAll(moved);
    }

    String canonicalKey(String measured) {
        final String known = keys.get(measured);
        return known != null ? known : measured;
    }

    /// A value as the two numbers it is made of: a plain value has denominator 1.
    public record Fraction(double numerator, double denominator) {

        /// @return the quotient, or `null` if the denominator is zero (a ratio of nothing)
        @Nullable
        public Double value() {
            return denominator == 0.0 ? null : numerator / denominator;
        }
    }

    @Nullable
    public Double getValueForMetric(Metric metric, String measured) {
        final Fraction fraction = getFractionForMetric(metric, measured);
        return fraction == null ? null : fraction.value();
    }

    @Nullable
    public Fraction getFractionForMetric(Metric metric, String measured) {
        final Map<String, Fraction> ofMetric = values.get(metric);
        return ofMetric == null ? null : ofMetric.get(measured);
    }

    public String[] getMeasuredObjects() {
        return keys.keySet().toArray(new String[0]);
    }

    public Metric[] getMetrics() {
        return values.keySet().toArray(Metric.EMPTY_ARRAY);
    }

    @Nullable
    public Double getMinimumForMetric(Metric metric) {
        Double minimum = null;
        for (Double value : valuesOf(metric)) {
            if (minimum == null || value < minimum) {
                minimum = value;
            }
        }
        return minimum;
    }

    @Nullable
    public Double getMaximumForMetric(Metric metric) {
        Double maximum = null;
        for (Double value : valuesOf(metric)) {
            if (maximum == null || value > maximum) {
                maximum = value;
            }
        }
        return maximum;
    }

    /// Whether the values of the metric add up to a total: only those of a count, and not those of a recursive one,
    /// where the row of a package includes its subpackages: their sum would count each file once for every package
    /// above it.
    public static boolean hasTotal(@NotNull Metric metric) {
        return metric.getAggregation() == Aggregation.SUM && !metric.isRecursive();
    }

    /// Whether the values of the metric have an average: not those of a metric without aggregation, nor those of a
    /// recursive one, which would weigh each file by how deep its package is.
    public static boolean hasAverage(@NotNull Metric metric) {
        return metric.getAggregation() != Aggregation.NONE && !metric.isRecursive();
    }

    /// The sum of the values of a metric that adds up ([#hasTotal]); `null` for the others and when there are no
    /// values.
    @Nullable
    public Double getTotalForMetric(Metric metric) {
        if (!hasTotal(metric)) {
            return null;
        }
        final List<Double> all = valuesOf(metric);
        return all.isEmpty() ? null : sum(all);
    }

    /// The mean of the values; for a ratio, the quotient of the sums of numerators and denominators. `null` for a
    /// metric without an average ([#hasAverage]) and when there are no values.
    ///
    /// The same values have the same mean to the last bit, whatever the order they were posted in, which is that of the
    /// traversal in a run and that of the rows in its snapshot, and whatever the names of their rows
    /// ([CompensatedSum]): a comparison takes any difference for a change.
    @Nullable
    public Double getAverageForMetric(Metric metric) {
        if (!hasAverage(metric)) {
            return null;
        }
        return switch (metric.getAggregation()) {
            case NONE -> null;
            case RATIO -> {
                final Map<String, Fraction> ofMetric = values.get(metric);
                double numerator = 0.0;
                double denominator = 0.0;
                if (ofMetric != null) {
                    for (String key : keys.keySet()) {
                        final Fraction fraction = ofMetric.get(key);
                        if (fraction != null) {
                            numerator += fraction.numerator();
                            denominator += fraction.denominator();
                        }
                    }
                }
                yield denominator == 0.0 ? null : numerator / denominator;
            }
            case SUM, AVERAGE -> {
                final List<Double> all = valuesOf(metric);
                yield all.isEmpty() ? null : sum(all) / all.size();
            }
        };
    }

    /// The values the metric has in this result, by the key of the element, in the order of its rows; the ratios of
    /// nothing have none. A view of the whole result: it does not depend on what a table shows of it.
    @NotNull
    public Map<String, Double> getValuesByElement(@NotNull Metric metric) {
        final Map<String, Fraction> ofMetric = values.get(metric);
        final Map<String, Double> byElement = new LinkedHashMap<>();
        if (ofMetric != null) {
            for (String key : keys.keySet()) {
                final Fraction fraction = ofMetric.get(key);
                final Double value = fraction == null ? null : fraction.value();
                if (value != null) {
                    byElement.put(key, value);
                }
            }
        }
        return byElement;
    }

    // The values the metric has, leaving out the ratios of nothing
    private List<Double> valuesOf(Metric metric) {
        return new ArrayList<>(getValuesByElement(metric).values());
    }

    private static double sum(List<Double> all) {
        final CompensatedSum sum = new CompensatedSum();
        for (Double value : all) {
            sum.add(value);
        }
        return sum.value();
    }

    public void setElementForMeasuredObject(String measuredObject, PsiElement element) {
        final SmartPsiElementPointer<?> known = pointers.get(measuredObject);
        if (known != null && known.getElement() == element) {
            return;
        }
        pointers.put(measuredObject,
                SmartPointerManager.getInstance(element.getProject()).createSmartPsiElementPointer(element));
    }

    @Nullable
    public PsiElement getElementForMeasuredObject(String measuredObject) {
        final SmartPsiElementPointer<?> pointer = pointers.get(measuredObject);
        return pointer == null ? null : pointer.getElement();
    }

    @Nullable
    public SmartPsiElementPointer<?> getElementPointerForMeasuredObject(String measuredObject) {
        return pointers.get(measuredObject);
    }

    public void setOriginalForMeasuredObject(String measuredObject, Object original) {
        originals.put(measuredObject, original);
    }

    @Nullable
    public Object getOriginalForMeasuredObject(String measuredObject) {
        return originals.get(measuredObject);
    }

    public void setPlaceForMeasuredObject(@NotNull String measuredObject, @NotNull ElementPlace place) {
        places.put(measuredObject, place);
    }

    /// The module and the package that the element of a row is declared in; `null` for one that no file declares (a
    /// package, a module...) and in results read from a file.
    public @Nullable ElementPlace getPlaceForMeasuredObject(@NotNull String measuredObject) {
        return places.get(measuredObject);
    }

    /// Those of all the rows that have one, in no particular order.
    @NotNull Collection<ElementPlace> getPlaces() {
        return places.values();
    }

    /// Whether some value of a metric of the run is beyond one of its thresholds.
    public boolean hasWarnings(MetricsProfile profile) {
        final Map<Metric, List<Limit>> limits = limitsOf(profile);
        for (String key : keys.keySet()) {
            if (rowHasWarning(limits, key, null, Acceptances.NONE)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasValues() {
        return !values.isEmpty();
    }

    public MetricsResult filterRowsWithoutWarnings(MetricsProfile profile) {
        return filterRowsWithoutWarnings(profile, null);
    }

    /// A copy with only the rows that have a warning here or, for the same metric, in `other`.
    public MetricsResult filterRowsWithoutWarnings(MetricsProfile profile, @Nullable MetricsResult other) {
        return filterRowsWithoutWarnings(profile, other, Acceptances.NONE);
    }

    /// A copy with only the rows that have a warning here or, for the same metric, in `other`, leaving out the
    /// warnings that an acceptance covers ([Acceptances#covers]) in either.
    public MetricsResult filterRowsWithoutWarnings(MetricsProfile profile, @Nullable MetricsResult other,
                                                   @NotNull Acceptances acceptances) {
        // the limits of each metric are resolved once, not once per row
        final Map<Metric, List<Limit>> limits = limitsOf(profile);
        final MetricsResult filtered = new MetricsResult();
        for (String key : keys.keySet()) {
            if (rowHasWarning(limits, key, other, acceptances)) {
                copyRowTo(filtered, key, metric -> true);
            }
        }
        return filtered;
    }

    /// A copy with only the rows of the given elements, those of them that this result has.
    public @NotNull MetricsResult withRows(@NotNull Collection<String> elements) {
        final Set<String> wanted = new HashSet<>(elements);
        final MetricsResult kept = new MetricsResult();
        for (String key : keys.keySet()) {
            if (wanted.contains(key)) {
                copyRowTo(kept, key, metric -> true);
            }
        }
        return kept;
    }

    /// A copy with only the values of the metrics that pass the test, and the rows that still have values. It keeps
    /// where the elements given to [#keyFor] are declared, those of the rows left out too, so that an element recorded
    /// in the copy (a run drops the values of a metric that failed and goes on) gets the key it would get here.
    @NotNull
    public MetricsResult withMetrics(@NotNull Predicate<Metric> keep) {
        final MetricsResult kept = new MetricsResult();
        for (String key : keys.keySet()) {
            copyRowTo(kept, key, keep);
        }
        kept.origins.putAll(origins);
        // keyFor changes the qualified keys of a clash in place: the copy gets maps of its own
        clashes.forEach((key, clash) -> kept.clashes.put(key, new LinkedHashMap<>(clash)));
        return kept;
    }

    private Map<Metric, List<Limit>> limitsOf(MetricsProfile profile) {
        final Map<Metric, List<Limit>> limits = new HashMap<>();
        for (Metric metric : values.keySet()) {
            limits.put(metric, ThresholdResolver.warningLimits(profile.getMetricInstance(metric)));
        }
        return limits;
    }

    private boolean rowHasWarning(Map<Metric, List<Limit>> limits, String key, @Nullable MetricsResult other,
                                  Acceptances acceptances) {
        for (Map.Entry<Metric, List<Limit>> entry : limits.entrySet()) {
            final Metric metric = entry.getKey();
            if (isProblem(entry.getValue(), metric, key, getValueForMetric(metric, key), acceptances)
                    || other != null
                    && isProblem(entry.getValue(), metric, key, other.getValueForMetric(metric, key), acceptances)) {
                return true;
            }
        }
        return false;
    }

    // Beyond a threshold and not covered by an acceptance
    private static boolean isProblem(List<Limit> limits, Metric metric, String key, @Nullable Double value,
                                     Acceptances acceptances) {
        final Assessment assessment = ThresholdResolver.assess(limits, value);
        return assessment.severity().isProblem() && (acceptances.isEmpty()
                || !acceptances.covers(metric, key, value, Objects.requireNonNull(assessment.crossed())));
    }

    // Copies the row, with the values of the metrics that pass the test, if it has any
    private void copyRowTo(MetricsResult target, String key, Predicate<Metric> keep) {
        boolean copied = false;
        for (Map.Entry<Metric, Map<String, Fraction>> entry : values.entrySet()) {
            final Fraction fraction = entry.getValue().get(key);
            if (fraction != null && keep.test(entry.getKey())) {
                target.postValue(entry.getKey(), key, fraction.numerator(), fraction.denominator());
                copied = true;
            }
        }
        if (copied) {
            final SmartPsiElementPointer<?> pointer = pointers.get(key);
            if (pointer != null) {
                target.pointers.put(key, pointer);
            }
            final Object original = originals.get(key);
            if (original != null) {
                target.originals.put(key, original);
            }
            final ElementPlace place = places.get(key);
            if (place != null) {
                target.places.put(key, place);
            }
        }
    }

    public String toString() {
        return "MetricsResult" + keys.keySet();
    }
}
