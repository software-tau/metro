package stau.metro.run;

/// A sum that does not depend on the order its values come in. Adding quotients rounds off a little at each step, and
/// another order rounds off something else: the last bits of a plain sum tell apart two runs of the same values, one
/// read from a snapshot or with a class renamed, and an average that did not change shows as changed. This one keeps
/// what each step rounds off and gives it back at the end (the Kahan-Babuška sum, in the variant of Neumaier).
final class CompensatedSum {

    private double sum = 0.0;
    private double roundedOff = 0.0;

    void add(double value) {
        final double next = sum + value;
        // exact when the smaller of the two numbers goes last
        roundedOff += Math.abs(sum) >= Math.abs(value) ? (sum - next) + value : (value - next) + sum;
        sum = next;
    }

    double value() {
        // with an infinite value, what was rounded off is not a number
        return Double.isFinite(sum) ? sum + roundedOff : sum;
    }
}
