package app.morphe.extension.shared.xsb;


import java.util.Comparator;

public final class Segment {
    public final String category;
    public final String uuid;
    public final long start;
    public final long end;
    public final boolean locked;
    boolean didAutoSkip;
    boolean recorded;

    public Segment(String category, String uuid, long start, long end, boolean locked) {
        this.category = category;
        this.uuid = uuid;
        this.start = start;
        this.end = end;
        this.locked = locked;
    }

    public long length() {
        return end - start;
    }

    boolean startIsNear(long time, long threshold) {
        return Math.abs(start - time) <= threshold;
    }

    boolean endIsNear(long time, long threshold) {
        return Math.abs(end - time) <= threshold;
    }

    boolean containsTime(long time) {
        return start <= time && time < end;
    }

    boolean contains(Segment other) {
        return start <= other.start && other.end <= end;
    }

    @Override
    public String toString() {
        return category + "[" + start + "-" + end + "]";
    }

    static final Comparator<Segment> ORDER = (a, b) -> a.start == b.start
            ? Long.compare(b.length(), a.length())
            : Long.compare(a.start, b.start);
}
