package app.morphe.extension.shared.xsb;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A segment the user is creating.
 */
final class SbDraft {
    enum PublishStep {NEED_MARKS, OFFER_HIGHLIGHT, START_AFTER_END, NEED_PREVIEW, CONFIRM}

    enum PreviewStep {NEED_MARKS, START_AFTER_END, PREVIEW}

    static final class Submission {
        final String videoId;
        final String category;
        final String actionType;
        final long start;
        final long end;
        final long videoLength;

        Submission(String videoId, String category, String actionType, long start, long end, long videoLength) {
            this.videoId = videoId;
            this.category = category;
            this.actionType = actionType;
            this.start = start;
            this.end = end;
            this.videoLength = videoLength;
        }
    }

    long shownMillis;
    long start = -1L;
    long end = -1L;
    boolean previewed;
    String category;

    void clear() {
        shownMillis = 0L;
        start = -1L;
        end = -1L;
        previewed = false;
    }

    void markStart() {
        start = shownMillis;
    }

    void markEnd(boolean ended, long videoLength) {
        end = ended && videoLength > 0 ? videoLength : shownMillis;
    }

    void setByHand(boolean isStart, long time) {
        if (isStart) start = Math.max(time, 0L);
        else end = time;
    }

    PublishStep publishStep() {
        boolean hasStart = start >= 0;
        boolean hasEnd = end >= 0;
        if (!hasStart && !hasEnd) return PublishStep.NEED_MARKS;
        if (hasStart && !hasEnd) return PublishStep.OFFER_HIGHLIGHT;
        if (start >= end) return PublishStep.START_AFTER_END;
        if (!previewed) return PublishStep.NEED_PREVIEW;
        return PublishStep.CONFIRM;
    }

    PreviewStep previewStep() {
        if (start < 0 || end < 0) return PreviewStep.NEED_MARKS;
        if (start >= end) return PreviewStep.START_AFTER_END;
        return PreviewStep.PREVIEW;
    }

    void chooseHighlight() {
        category = SbConfig.HIGHLIGHT;
        end = start;
    }

    Submission submission(String videoId, long videoLength) {
        String chosen = category;
        if (chosen == null) return null;
        boolean isHighlight = chosen.equals(SbConfig.HIGHLIGHT);
        long segmentEnd = isHighlight ? start : end;
        if (start < 0 || segmentEnd < 0 || videoLength <= 0 || videoId.isEmpty() || (!isHighlight && start >= segmentEnd)) return null;
        return new Submission(videoId, chosen, isHighlight ? "poi" : "skip", start, segmentEnd, videoLength);
    }

    private static final Pattern TIME = Pattern.compile("((\\d{1,2}):)?(\\d{1,2}):(\\d{2})(\\.(\\d{1,3}))?");

    static long parseTime(String text) {
        Matcher match = TIME.matcher(text);
        if (!match.matches()) return -1;
        String hours = match.group(2);
        String millis = match.group(6);
        long millisValue = 0L;
        if (millis != null && !millis.isEmpty()) {
            StringBuilder padded = new StringBuilder(millis);
            while (padded.length() < 3) padded.append('0');
            millisValue = Long.parseLong(padded.toString());
        }
        return (hours != null && !hours.isEmpty() ? Long.parseLong(hours) : 0L) * 3_600_000L
                + Long.parseLong(match.group(3)) * 60_000L
                + Long.parseLong(match.group(4)) * 1000L
                + millisValue;
    }

    static String formatTime(long time, long videoLength) {
        long hours = time / 3_600_000L;
        long minutes = (time / 60_000L) % 60;
        long seconds = (time / 1000L) % 60;
        long millis = time % 1000;
        if (videoLength < 10 * 60 * 1000L) return String.format(Locale.US, "%01d:%02d.%03d", minutes, seconds, millis);
        if (videoLength < 60 * 60 * 1000L) return String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis);
        if (videoLength < 10 * 60 * 60 * 1000L) return String.format(Locale.US, "%01d:%02d:%02d.%03d", hours, minutes, seconds, millis);
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", hours, minutes, seconds, millis);
    }

    private static String seconds(long millis) {
        return String.format(Locale.US, "%.3f", millis / 1000f);
    }

    static String submitUrl(String apiUrl, String userId, Submission submission, String userAgent) {
        return apiUrl + "/api/skipSegments?userID=" + SbApi.encode(userId) + "&videoID=" + SbApi.encode(submission.videoId)
                + "&category=" + SbApi.encode(submission.category)
                + "&startTime=" + seconds(submission.start) + "&endTime=" + seconds(submission.end)
                + "&videoDuration=" + seconds(submission.videoLength)
                + "&actionType=" + submission.actionType + "&userAgent=" + SbApi.encode(userAgent);
    }
}
