package app.morphe.extension.shared.xsb;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Decides when to skip, when to show the skip and highlight buttons, and when to toast.
 */
public final class SbEngine {
    private final SbHost host;

    public volatile Map<String, String> behaviours = Collections.emptyMap();
    public volatile boolean autoHide = SbConfig.DEFAULT_AUTO_HIDE;
    public volatile long autoHideMillis = SbConfig.DEFAULT_BUTTON_SECONDS * 1000L;
    public volatile boolean toastOnSkip = SbConfig.DEFAULT_UNDO_TOAST;
    public volatile float speed = 1f;

    private List<Segment> segments = Collections.emptyList();
    private Segment highlight;
    private Segment current;
    private long buttonEndTime;
    private SbRange undo;
    private SbRange undoToast;
    private long highlightShowEnd;
    private final ArrayList<Segment> hidden = new ArrayList<>();
    private Segment scheduledHide;
    private Segment scheduledUpcoming;
    private Segment lastSkipped;
    private long lastSkippedTime;
    private Segment toastSegment;
    private int toastCount;

    public SbEngine(SbHost host) {
        this.host = host;
    }

    public List<Segment> segments() {
        return segments;
    }

    public void reset() {
        segments = Collections.emptyList();
        highlight = null;
        current = null;
        buttonEndTime = 0L;
        undo = null;
        undoToast = null;
        highlightShowEnd = 0L;
        hidden.clear();
        scheduledHide = null;
        scheduledUpcoming = null;
        lastSkipped = null;
        lastSkippedTime = 0L;
        toastSegment = null;
        host.hideButton();
        host.hideHighlight();
    }

    private String behaviour(Segment segment) {
        return segment.category.equals(SbConfig.UNSUBMITTED) ? SbConfig.SKIP : behaviours.get(segment.category);
    }

    private boolean shouldAutoSkip(Segment segment) {
        String behaviour = behaviour(segment);
        if (SbConfig.SKIP.equals(behaviour)) return true;
        return SbConfig.SKIP_ONCE.equals(behaviour) && !segment.didAutoSkip;
    }

    private boolean shouldAutoSkipNow(Segment segment, long time) {
        return shouldAutoSkip(segment) && (undo == null || !undo.contains(time));
    }

    private void setSegments(List<Segment> list) {
        ArrayList<Segment> sorted = new ArrayList<>(list);
        Collections.sort(sorted, Segment.ORDER);
        segments = Collections.unmodifiableList(sorted);
        String highlightBehaviour = behaviours.get(SbConfig.HIGHLIGHT);
        highlight = null;
        if (SbConfig.SKIP.equals(highlightBehaviour) || SbConfig.MANUAL.equals(highlightBehaviour)) {
            for (Segment segment : segments) {
                if (segment.category.equals(SbConfig.HIGHLIGHT)) {
                    highlight = segment;
                    break;
                }
            }
        }
    }

    private List<Segment> without(List<Segment> list, boolean unsubmitted) {
        ArrayList<Segment> result = new ArrayList<>();
        for (Segment segment : list) {
            if (segment.category.equals(SbConfig.UNSUBMITTED) == unsubmitted) result.add(segment);
        }
        return result;
    }

    public void addUnsubmitted(long start, long end) {
        List<Segment> list = without(segments, false);
        list.add(new Segment(SbConfig.UNSUBMITTED, "", start, end, false));
        setSegments(list);
    }

    public void removeUnsubmitted() {
        for (Segment segment : segments) {
            if (segment.category.equals(SbConfig.UNSUBMITTED)) {
                setSegments(without(segments, false));
                return;
            }
        }
    }

    /**
     * @param time The current video time, or null if the video is not playing yet.
     */
    public void load(List<Segment> list, Long time) {
        List<Segment> merged = without(list, false);
        merged.addAll(without(segments, true));
        setSegments(merged);
        if (time == null) return;
        Segment target = highlight;
        if (target != null) {
            long untilHighlight = target.start - time;
            if (untilHighlight > 0) {
                if (shouldAutoSkip(target)) {
                    skip(target, false);
                    return;
                }
                highlightShowEnd = host.clock() + Math.min((long) (untilHighlight / speed), autoHideMillis);
            }
        }
        tick(time);
    }

    public void tick(long millis) {
        if (segments.isEmpty()) return;
        for (int i = hidden.size() - 1; i >= 0; i--) {
            if (!hidden.get(i).containsTime(millis)) hidden.remove(i);
        }
        final long threshold = (long) (speed * 1200);
        final long lookAhead = millis + threshold;
        Segment found = null;
        Segment upcoming = null;
        for (Segment segment : segments) {
            String behaviour = behaviour(segment);
            if (behaviour == null || behaviour.equals(SbConfig.SEEKBAR) || behaviour.equals(SbConfig.IGNORE)
                    || segment.category.equals(SbConfig.HIGHLIGHT)) continue;
            if (segment.end <= millis) continue;
            boolean auto = shouldAutoSkipNow(segment, millis);
            if (segment.start <= millis) {
                if (auto) {
                    skip(segment, false);
                    return;
                }
                if (found == null || found.contains(segment)) {
                    if (current == segment || !segment.endIsNear(millis, 800)) found = segment;
                }
                continue;
            }
            if (lookAhead < segment.start) break;
            if (auto) {
                upcoming = segment;
                break;
            }
            if ((found == null || found.contains(segment)) && (upcoming == null || upcoming.contains(segment))) {
                if (found == null || !found.endIsNear(segment.start, 1000)) upcoming = segment;
            }
        }

        Segment target = highlight;
        if (target != null) {
            if (millis < autoHideMillis || (highlightShowEnd != 0L && host.clock() < highlightShowEnd)) {
                host.showHighlight(target);
            } else {
                highlightShowEnd = 0L;
                host.hideHighlight();
            }
        }

        if (current != found) {
            setCurrent(found);
        } else if (found != null && buttonEndTime != 0L && buttonEndTime <= host.clock()) {
            buttonEndTime = 0L;
            hidden.add(found);
            host.hideButton();
        }

        final Segment toHide = found != null && found.endIsNear(millis, threshold) ? found : null;
        if (scheduledHide != toHide) {
            scheduledHide = toHide;
            if (toHide != null) {
                final long postedAt = host.clock();
                host.post((long) ((toHide.end - millis) / speed), () -> runHide(toHide, millis, postedAt, threshold));
            }
        }

        final Segment next = upcoming;
        if (scheduledUpcoming != next) {
            scheduledUpcoming = next;
            if (next != null) {
                final long postedAt = host.clock();
                host.post((long) ((next.start - millis) / speed), () -> runUpcoming(next, millis, postedAt, threshold, false));
            }
        }

        if (undo != null && !undo.contains(millis)) undo = null;
    }

    private boolean advanced(long from, long now, long postedAt) {
        long expected = (long) ((host.clock() - postedAt) * speed);
        return now - from >= expected / 2;
    }

    private void runHide(Segment segment, long from, long postedAt, long threshold) {
        if (scheduledHide != segment) return;
        scheduledHide = null;
        long now = host.videoTime();
        if (!advanced(from, now, postedAt)) return;
        if (!segment.endIsNear(now, threshold)) return;
        setCurrent(null);
        tick(segment.end);
    }

    private void runUpcoming(Segment segment, long from, long postedAt, long threshold, boolean retried) {
        if (scheduledUpcoming != segment) return;
        scheduledUpcoming = null;
        final long now = host.videoTime();
        if (!advanced(from, now, postedAt)) return;
        if (!segment.startIsNear(now, threshold)) return;
        if (now < segment.start - 100 && !retried) {
            scheduledUpcoming = segment;
            final long again = host.clock();
            host.post((long) ((segment.start - now) / speed), () -> runUpcoming(segment, now, again, threshold, true));
            return;
        }
        if (shouldAutoSkipNow(segment, now)) {
            skip(segment, false);
        } else {
            setCurrent(segment);
        }
    }

    private void setCurrent(Segment segment) {
        if (segment == null) {
            current = null;
            buttonEndTime = 0L;
            host.hideButton();
            return;
        }
        current = segment;
        buttonEndTime = 0L;
        if (autoHide) {
            if (hidden.contains(segment)) {
                host.setButtonSegment(segment);
                host.hideButton();
                return;
            }
            buttonEndTime = host.clock() + autoHideMillis;
        }
        host.showButton(segment);
    }

    /**
     * @return The segment whose skip button should be visible now, if any.
     */
    public Segment forceShowSegment() {
        Segment segment = current;
        if (segment == null) return null;
        return !autoHide || buttonEndTime != 0L ? segment : null;
    }

    public void click(Segment segment) {
        if (segment != highlight && segment != current && !hidden.contains(segment)) {
            host.hideButton();
            host.hideHighlight();
            return;
        }
        skip(segment, true);
    }

    private void skip(Segment segment, boolean manual) {
        host.hideHighlight();
        host.hideButton();
        long now = host.clock();
        if (lastSkipped == segment && now - lastSkippedTime < Math.max(500L, (long) (500 / speed))) return;
        lastSkipped = segment;
        lastSkippedTime = now;
        setCurrent(null);
        scheduledHide = null;
        scheduledUpcoming = null;
        if (segment == highlight) highlightShowEnd = 0L;
        SbRange oldUndo = undo;
        SbRange oldUndoToast = undoToast;
        SbRange range = new SbRange(segment.category.equals(SbConfig.HIGHLIGHT) ? 0L : segment.start, segment.end - 1);
        undo = oldUndo != null ? oldUndo.extend(range) : range;
        undoToast = undo;
        if (!host.seek(segment.end)) {
            undo = oldUndo;
            undoToast = oldUndoToast;
            return;
        }
        if (!manual) {
            for (Segment other : segments) {
                if (other.end <= segment.start) continue;
                if (segment.end <= other.start) break;
                if (other == segment || (!other.category.equals(SbConfig.HIGHLIGHT) && segment.contains(other))) {
                    other.didAutoSkip = true;
                    if (toastOnSkip) queueToast(other);
                }
            }
        }
        if (segment.category.equals(SbConfig.UNSUBMITTED)) {
            removeUnsubmitted();
            host.previewed();
        } else if (!segment.recorded) {
            segment.recorded = true;
            host.recordSkip(segment);
        }
        tick(segment.end);
    }

    private void queueToast(Segment segment) {
        toastSegment = segment;
        if (toastCount++ > 0) return;
        host.post(250, () -> {
            try {
                Segment shown = toastSegment;
                SbRange range = undoToast;
                if (shown != null && range != null) host.toast(toastCount == 1 ? shown : null, range);
            } finally {
                toastCount = 0;
                toastSegment = null;
            }
        });
    }

    public void undoSkip(SbRange range) {
        undo = range;
        host.seek(range.lower);
    }
}
