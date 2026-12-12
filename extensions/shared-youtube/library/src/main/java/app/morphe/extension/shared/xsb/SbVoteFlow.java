package app.morphe.extension.shared.xsb;

import static app.morphe.extension.shared.xsb.SbText.s;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Voting on the segments of the current video.
 */
final class SbVoteFlow {
    private SbVoteFlow() {
    }

    private enum VoteType {
        UPVOTE(1, false, "xsb_vote_upvote"),
        DOWNVOTE(0, true, "xsb_vote_downvote"),
        CATEGORY(-1, true, "xsb_vote_category");

        final int apiType;
        final boolean highlightForVip;
        final String title;

        VoteType(int apiType, boolean highlightForVip, String title) {
            this.apiType = apiType;
            this.highlightForVip = highlightForVip;
            this.title = title;
        }
    }

    private static String format(long time) {
        return SbDraft.formatTime(time, SbPanel.host.length());
    }

    static void open(Context context) {
        List<Segment> segments = new ArrayList<>();
        for (Segment segment : SbPanel.host.votableSegments()) {
            if (!segment.category.equals(SbConfig.UNSUBMITTED)) segments.add(segment);
        }
        if (segments.isEmpty()) {
            SbUi.toast(context, s("xsb_vote_no_segments"), false);
            return;
        }
        CharSequence[] titles = new CharSequence[segments.size()];
        for (int i = 0; i < titles.length; i++) {
            Segment segment = segments.get(i);
            SbConfig.Category category = SbConfig.categoryOf(segment.category);
            SpannableStringBuilder builder = new SpannableStringBuilder();
            if (category != null) builder.append(SbPanel.dotTitle(category));
            builder.append('\n');
            builder.append(segment.category.equals(SbConfig.HIGHLIGHT)
                    ? format(segment.start)
                    : s("xsb_vote_segment_time_to_from", format(segment.start), format(segment.end)));
            builder.setSpan(new StyleSpan(Typeface.BOLD), 0, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            titles[i] = builder;
        }
        SbUi.alert(context)
                .setItems(titles, (d, which) -> options(context, segments.get(which)))
                .show();
    }

    private static void options(Context context, Segment segment) {
        VoteType[] types = segment.category.equals(SbConfig.HIGHLIGHT)
                ? new VoteType[]{VoteType.UPVOTE, VoteType.DOWNVOTE}
                : VoteType.values();
        boolean vip = SbPanel.host.isVip();
        CharSequence[] titles = new CharSequence[types.length];
        for (int i = 0; i < types.length; i++) {
            String title = s(types[i].title);
            if (vip && segment.locked && types[i].highlightForVip) {
                SpannableString colored = new SpannableString(title);
                colored.setSpan(new ForegroundColorSpan(SbConfig.LOCKED_COLOR), 0, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                titles[i] = colored;
            } else {
                titles[i] = title;
            }
        }
        SbUi.alert(context)
                .setItems(titles, (d, which) -> {
                    VoteType type = types[which];
                    if (type == VoteType.CATEGORY) {
                        chooseCategory(context, segment);
                    } else {
                        send(context, userId -> SbApi.qualityVoteUrl(SbPanel.host.apiUrl(), userId, segment.uuid, type.apiType));
                    }
                })
                .show();
    }

    private static void chooseCategory(Context context, Segment segment) {
        List<SbConfig.Category> categories = SbConfig.MUSIC_CATEGORIES; // All categories except highlight.
        CharSequence[] titles = new CharSequence[categories.size()];
        for (int i = 0; i < titles.length; i++) titles[i] = SbPanel.dotTitle(categories.get(i));
        SbUi.alert(context)
                .setTitle(s("xsb_new_segment_choose_category"))
                .setItems(titles, (d, which) -> send(context, userId ->
                        SbApi.categoryVoteUrl(SbPanel.host.apiUrl(), userId, segment.uuid, categories.get(which).key)))
                .show();
    }

    private static void send(Context context, Function<String, String> url) {
        String userId = SbPanel.host.userId();
        if (userId.length() < SbConfig.USER_ID_MIN_LENGTH) {
            SbUi.errorDialog(context, s("xsb_submit_missing_user_id"));
            return;
        }
        String target = url.apply(userId);
        SbPanel.network.execute(() -> {
            SbApi.Outcome result = SbApi.post(target);
            SbPanel.main.post(() -> finish(result));
        });
    }

    private static void finish(SbApi.Outcome result) {
        Context context = SbOverlay.context();
        if (context == null) return;
        if (result.error != null) {
            String text = result.error instanceof SocketTimeoutException
                    ? s("xsb_vote_failed_timeout")
                    : s("xsb_vote_failed_unknown_error", 0, result.error.getClass().getSimpleName());
            SbUi.toast(context, text, false);
            return;
        }
        String message = result.message == null ? "" : result.message;
        if (result.code == 200) return;
        if (result.code == 403) SbUi.errorDialog(context, s("xsb_vote_failed_forbidden", message));
        else SbUi.errorDialog(context, s("xsb_vote_failed_unknown_error", result.code, message));
    }
}
