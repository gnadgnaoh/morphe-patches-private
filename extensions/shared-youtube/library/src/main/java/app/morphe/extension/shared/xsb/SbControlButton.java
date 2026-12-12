package app.morphe.extension.shared.xsb;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.RelativeLayout;

import java.lang.ref.WeakReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A button in the top player controls, left of an anchor button. It follows the overflow button's visibility.
 */
final class SbControlButton {
    private final String icon;
    private final BooleanSupplier enabled;
    private final Consumer<View> onClick;
    private final Consumer<View> onLongClick;
    private WeakReference<View> root;
    private WeakReference<ImageView> button;
    private WeakReference<View> overflow;

    SbControlButton(String icon, BooleanSupplier enabled, Consumer<View> onClick, Consumer<View> onLongClick) {
        this.icon = icon;
        this.enabled = enabled;
        this.onClick = onClick;
        this.onLongClick = onLongClick;
    }

    static int id(Context context, String type, String name) {
        return context.getResources().getIdentifier(name, type, context.getPackageName());
    }

    boolean attach(View controls, int anchorId) {
        ImageView existing = button == null ? null : button.get();
        if (root != null && root.get() == controls && existing != null && existing.getParent() != null) return true;
        if (anchorId == 0 || anchorId == View.NO_ID) return false;
        View anchor = controls.findViewById(anchorId);
        if (anchor == null || !(anchor.getParent() instanceof RelativeLayout)) return false;
        RelativeLayout parent = (RelativeLayout) anchor.getParent();
        Context context = controls.getContext();
        Resources resources = context.getResources();
        int sizeId = id(context, "dimen", "controls_overlay_action_button_size");
        int paddingId = id(context, "dimen", "controls_overlay_action_button_padding");
        int iconId = id(context, "drawable", icon);
        if (sizeId == 0 || paddingId == 0 || iconId == 0) return false;
        int size = resources.getDimensionPixelSize(sizeId);
        int padding = resources.getDimensionPixelSize(paddingId);
        ImageView view = new ImageView(context);
        view.setId(View.generateViewId());
        view.setImageDrawable(context.getDrawable(iconId));
        view.setPadding(padding, padding, padding, padding);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, null));
        view.setClickable(true);
        view.setVisibility(View.GONE);
        view.setOnClickListener(onClick::accept);
        if (onLongClick != null) {
            view.setLongClickable(true);
            view.setOnLongClickListener(v -> {
                onLongClick.accept(v);
                return true;
            });
        }
        RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(size, size);
        params.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        params.addRule(RelativeLayout.START_OF, anchorId);
        params.alignWithParent = true;
        params.topMargin = (int) (2 * resources.getDisplayMetrics().density + 0.5f);
        int startSide = parent.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? RelativeLayout.RIGHT_OF : RelativeLayout.LEFT_OF;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (!(child.getLayoutParams() instanceof RelativeLayout.LayoutParams)) continue;
            RelativeLayout.LayoutParams childParams = (RelativeLayout.LayoutParams) child.getLayoutParams();
            if (childParams.getRule(RelativeLayout.START_OF) == anchorId || childParams.getRule(startSide) == anchorId) {
                childParams.addRule(RelativeLayout.START_OF, view.getId());
            }
        }
        parent.addView(view, params);
        parent.requestLayout();
        int overflowId = id(context, "id", "player_overflow_button");
        View overflowView = overflowId == 0 ? null : controls.findViewById(overflowId);
        overflow = overflowView == null ? null : new WeakReference<>(overflowView);
        root = new WeakReference<>(controls);
        button = new WeakReference<>(view);
        view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (button == null || button.get() != view) {
                    if (view.getViewTreeObserver().isAlive()) view.getViewTreeObserver().removeOnPreDrawListener(this);
                    return true;
                }
                update(view);
                return true;
            }
        });
        return true;
    }

    private void update(ImageView view) {
        View source = overflow == null ? null : overflow.get();
        int visibility;
        float alpha;
        if (source == null || !enabled.getAsBoolean()) {
            visibility = View.GONE;
            alpha = 0f;
        } else {
            visibility = source.getVisibility();
            alpha = source.getAlpha();
        }
        if (view.getAlpha() != alpha) view.setAlpha(alpha);
        if (view.getVisibility() != visibility) view.setVisibility(visibility);
    }

    int buttonId() {
        ImageView view = button == null ? null : button.get();
        return view == null ? View.NO_ID : view.getId();
    }
}
