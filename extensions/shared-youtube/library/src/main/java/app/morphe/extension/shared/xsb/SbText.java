package app.morphe.extension.shared.xsb;

import static app.morphe.extension.shared.StringRef.str;

import android.text.Html;
import android.text.Spanned;

import java.net.SocketTimeoutException;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Strings and time formatting.
 */
public final class SbText {
    private SbText() {
    }

    public static String s(String key, Object... args) {
        return args.length == 0 ? str(key) : str(key, args);
    }

    public static Spanned html(String key, Object... args) {
        return Html.fromHtml(s(key, args), Html.FROM_HTML_MODE_COMPACT);
    }

    public static String connectionError(Throwable error) {
        if (error instanceof SocketTimeoutException) return s("xsb_connection_error_timeout");
        if (error instanceof SbApi.HttpException) return s("xsb_connection_error_status", ((SbApi.HttpException) error).code);
        return s("xsb_connection_error");
    }

    public static String formatMediaTime(long millis) {
        long seconds = Math.max(0L, millis) / 1000;
        long hours = seconds / 3600;
        long minutes = (seconds / 60) % 60;
        return hours > 0
                ? String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds % 60)
                : String.format(Locale.US, "%d:%02d", minutes, seconds % 60);
    }

    public static String lengthWithoutSegments(List<Segment> segments, long length) {
        if (length <= 0 || segments.isEmpty()) return null;
        boolean found = false;
        long value = length;
        long earlierEnd = 0L;
        List<Segment> sorted = new ArrayList<>(segments);
        Collections.sort(sorted, Segment.ORDER);
        for (Segment segment : sorted) {
            if (!segment.category.equals(SbConfig.HIGHLIGHT)) {
                found = true;
                long start = Math.max(segment.start, earlierEnd);
                if (start < segment.end) value -= segment.end - start;
            }
            earlierEnd = Math.max(earlierEnd, segment.end);
        }
        if (!found) return null;
        return " (" + formatMediaTime(value) + ")";
    }

    public static String count(long value) {
        return NumberFormat.getInstance().format(value);
    }

    public static String timeSaved(long totalSeconds) {
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds / 60) % 60;
        long seconds = totalSeconds % 60;
        NumberFormat format = NumberFormat.getInstance();
        if (hours > 0) return s("xsb_stats_hour", format.format(hours), format.format(minutes));
        if (minutes > 0) return s("xsb_stats_minute", format.format(minutes), format.format(seconds));
        return s("xsb_stats_second", format.format(seconds));
    }
}
