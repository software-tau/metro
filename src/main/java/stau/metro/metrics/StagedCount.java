package stau.metro.metrics;

/// A number that an accumulator adds to across the steps of a run, part of a [Staging]: what the step in progress adds
/// counts at once but is dropped by a rollback.
public final class StagedCount implements Staging.Part {

    private long committed = 0;
    private long pending = 0;

    StagedCount() {
    }

    public void add(long amount) {
        pending += amount;
    }

    public void increment() {
        pending++;
    }

    /// The committed value plus what the step in progress added.
    public long get() {
        return committed + pending;
    }

    @Override
    public void commit() {
        committed += pending;
        pending = 0;
    }

    @Override
    public void rollback() {
        pending = 0;
    }
}
