package app.morphe.extension.shared.xsb;

import java.util.List;

/**
 * What the segment panel, segment creation and voting need from the player.
 */
interface SbCreateHost {
    long time();

    long length();

    void seekTo(long target);

    String videoId();

    void preview(long start, long end);

    void clearPreview();

    void reload(String videoId);

    String apiUrl();

    String userId();

    int step();

    List<Segment> votableSegments();

    boolean isVip();

    String behaviour(String category);

    int color(String category);
}
