package app.morphe.extension.shared.patches;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Removes the tracking parameters (si, is, feature, pp) from YouTube links that are shared or copied.
 * YouTube and YouTube Music.
 */
@SuppressWarnings("unused")
public final class SanitizeSharingLinksPatch {
    private static final Set<String> TRACKING = new HashSet<>(Arrays.asList("si", "is", "feature", "pp"));

    private static final String HTML_AMP = "&amp;";
    private static final String URL_STOPS = "\"'<>";
    private static final String HTTP = "http://";
    private static final String HTTPS = "https://";

    private static boolean isYouTube(String host) {
        if (host == null) return false;
        String name = host.toLowerCase(Locale.ROOT);
        return name.equals("youtu.be") || name.equals("youtube.com") || name.endsWith(".youtube.com");
    }

    private static String cleanUrl(String url) {
        if (!isYouTube(Uri.parse(url).getHost())) return url;
        int query = url.indexOf('?');
        if (query < 0) return url;
        int fragment = url.indexOf('#', query);
        if (fragment < 0) fragment = url.length();
        int amp = url.indexOf(HTML_AMP, query);
        String separator = amp >= query && amp < fragment ? HTML_AMP : "&";

        List<String> parts = split(url.substring(query + 1, fragment), separator);
        List<String> kept = new ArrayList<>(parts.size());
        for (String part : parts) {
            if (part.isEmpty()) continue;
            int equals = part.indexOf('=');
            String name = equals < 0 ? part : part.substring(0, equals);
            if (!TRACKING.contains(name)) kept.add(part);
        }
        if (kept.size() == parts.size()) return url;

        String base = url.substring(0, query);
        String rest = url.substring(fragment);
        return kept.isEmpty() ? base + rest : base + "?" + String.join(separator, kept) + rest;
    }

    private static List<String> split(String text, String separator) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        while (true) {
            int at = text.indexOf(separator, start);
            if (at < 0) {
                parts.add(text.substring(start));
                return parts;
            }
            parts.add(text.substring(start, at));
            start = at + separator.length();
        }
    }

    private static boolean startsAt(String text, int at) {
        return text.regionMatches(true, at, HTTPS, 0, HTTPS.length())
                || text.regionMatches(true, at, HTTP, 0, HTTP.length());
    }

    /**
     * Cleans every link in a text.
     */
    public static String cleanSharedText(String text) {
        if (text == null || !text.contains("youtu") || !text.contains("://")) return text;
        StringBuilder out = new StringBuilder(text.length());
        int at = 0;
        while (at < text.length()) {
            if (startsAt(text, at)) {
                int end = at;
                while (end < text.length()
                        && !Character.isWhitespace(text.charAt(end))
                        && URL_STOPS.indexOf(text.charAt(end)) < 0) {
                    end++;
                }
                out.append(cleanUrl(text.substring(at, end)));
                at = end;
            } else {
                out.append(text.charAt(at));
                at++;
            }
        }
        return out.toString();
    }

    /**
     * Injection point. Cleans the texts of the extras of a share intent.
     */
    public static void cleanIntent(Intent intent) {
        if (intent == null) return;
        try {
            Bundle extras = intent.getExtras();
            if (extras == null) return;
            for (String key : extras.keySet()) {
                Object value = extras.get(key);
                if (!(value instanceof String text)) continue;
                String clean = cleanSharedText(text);
                if (!clean.equals(text)) intent.putExtra(key, clean);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "cleanIntent failure", ex);
        }
    }

    /**
     * Injection point. Cleans an intent that sends text to another app.
     */
    public static void cleanSendIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        String target = intent.getComponent() != null
                ? intent.getComponent().getPackageName()
                : intent.getPackage();
        if (target == null || target.equals(Utils.getContext().getPackageName())) return;
        cleanIntent(intent);
    }

    /**
     * Injection point. Replaces {@link ClipData#newPlainText(CharSequence, CharSequence)}.
     */
    public static ClipData newPlainText(CharSequence label, CharSequence text) {
        if (text != null) {
            String original = text.toString();
            String clean = cleanSharedText(original);
            if (!clean.equals(original)) return ClipData.newPlainText(label, clean);
        }
        return ClipData.newPlainText(label, text);
    }

    /**
     * Injection point. Replaces {@link ClipData#newHtmlText(CharSequence, CharSequence, String)}
     * in the copy text command.
     */
    public static ClipData newHtmlText(CharSequence label, CharSequence text, String htmlText) {
        return ClipData.newHtmlText(
                label,
                text == null ? null : cleanSharedText(text.toString()),
                htmlText == null ? null : cleanSharedText(htmlText)
        );
    }

    /**
     * Injection point. Cleans the links of the share panel the server sends.
     */
    public static void cleanSharePanel(Object panel) {
        try {
            SharePanelCleaner.clean(panel);
        } catch (Exception ex) {
            Logger.printException(() -> "cleanSharePanel failure", ex);
        }
    }

    /**
     * Walks the fields of the share panel and cleans every text.
     */
    private static final class SharePanelCleaner {
        private static final int MAX_NODES = 4000;
        private static final Map<Class<?>, List<Field>> fields = new ConcurrentHashMap<>();

        private static List<Field> fieldsOf(Class<?> type) {
            List<Field> cached = fields.get(type);
            if (cached != null) return cached;
            List<Field> found = new ArrayList<>();
            for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
                String name = current.getName();
                if (name.startsWith("java.") || name.startsWith("android.")) break;
                for (Field field : current.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                    field.setAccessible(true);
                    found.add(field);
                }
            }
            fields.put(type, found);
            return found;
        }

        static int clean(Object root) throws IllegalAccessException {
            if (root == null) return 0;
            Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            ArrayDeque<Object> queue = new ArrayDeque<>();
            queue.add(root);
            int changed = 0;
            while (!queue.isEmpty() && seen.size() < MAX_NODES) {
                Object node = queue.removeFirst();
                if (!seen.add(node)) continue;
                if (node instanceof List<?> list) {
                    for (Object item : list) {
                        if (item != null && !(item instanceof String)) queue.add(item);
                    }
                    continue;
                }
                String name = node.getClass().getName();
                if (name.startsWith("java.") || name.startsWith("android.") || name.startsWith("kotlin.")) continue;
                for (Field field : fieldsOf(node.getClass())) {
                    Object value = field.get(node);
                    if (value == null) continue;
                    if (value instanceof String text) {
                        String clean = cleanSharedText(text);
                        if (!clean.equals(text)) {
                            field.set(node, clean);
                            changed++;
                        }
                    } else {
                        queue.add(value);
                    }
                }
            }
            return changed;
        }
    }
}
