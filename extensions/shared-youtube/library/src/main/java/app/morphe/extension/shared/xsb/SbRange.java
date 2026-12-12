package app.morphe.extension.shared.xsb;

public final class SbRange {
    final long lower;
    final long upper;

    SbRange(long lower, long upper) {
        this.lower = lower;
        this.upper = upper;
    }

    boolean contains(long time) {
        return lower <= time && time <= upper;
    }

    SbRange extend(SbRange other) {
        return new SbRange(Math.min(lower, other.lower), Math.max(upper, other.upper));
    }
}
