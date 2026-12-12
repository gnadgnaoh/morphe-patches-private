package app.morphe.extension.shared.xsb;

/**
 * What the engine needs from the player. YouTube shows buttons, YouTube Music only seeks and toasts.
 */
public interface SbHost {
    long clock();

    long videoTime();

    boolean seek(long target);

    void post(long delay, Runnable block);

    default void showButton(Segment segment) {
    }

    default void setButtonSegment(Segment segment) {
    }

    default void hideButton() {
    }

    default void showHighlight(Segment segment) {
    }

    default void hideHighlight() {
    }

    void toast(Segment segment, SbRange undo);

    default void recordSkip(Segment segment) {
    }

    default void previewed() {
    }
}
