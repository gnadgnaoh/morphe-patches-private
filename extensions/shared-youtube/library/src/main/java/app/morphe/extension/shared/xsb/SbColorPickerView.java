package app.morphe.extension.shared.xsb;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

/**
 * Hue, saturation/value and opacity picker.
 */
final class SbColorPickerView extends View {
    interface Listener {
        void onColorChanged(int color);
    }

    private final float margin;
    private final float padding;
    private final float barHeight;
    private final float barRadius;
    private final float selectorRadius;
    private static final float SELECTOR_STROKE = 8f;
    private final float selectorFillRadius;
    private static final float EDGE_STROKE = 1f;
    private final float edgeRadius;
    private final float touchExpansion;
    private static final int EDGE_COLOR = Color.parseColor("#CFCFCF");
    private final int[] hueColors = new int[361];

    private final Paint huePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint opacityPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint saturationValuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selectorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF hueRect = new RectF();
    private final RectF opacityRect = new RectF();
    private final RectF saturationValueRect = new RectF();

    private float hue;
    private float saturation = 1f;
    private float value = 1f;
    private float opacity = 1f;
    private int color;
    private boolean selected;
    private boolean draggingHue;
    private boolean draggingSaturation;
    private boolean draggingOpacity;
    Listener listener;

    SbColorPickerView(Context context) {
        super(context);
        margin = SbUi.dp(context, 24);
        padding = SbUi.dp(context, 16);
        barHeight = SbUi.dp(context, 12);
        barRadius = SbUi.dp(context, 6);
        selectorRadius = SbUi.dp(context, 12);
        selectorFillRadius = selectorRadius - SELECTOR_STROKE / 2;
        edgeRadius = selectorRadius + SELECTOR_STROKE / 2 + EDGE_STROKE / 2;
        touchExpansion = SbUi.dp(context, 20);
        for (int i = 0; i <= 360; i++) hueColors[i] = Color.HSVToColor(new float[]{i, 1f, 1f});
        selectorPaint.setStrokeWidth(SELECTOR_STROKE);
    }

    int color() {
        return color;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float ratio = 0.8f;
        int extra = (int) (barHeight + margin) * 2;
        int minWidth = SbUi.dp(getContext(), 250);
        int minHeight = (int) (minWidth * ratio) + extra;
        int width = Math.max(resolveSize(minWidth, widthMeasureSpec), minWidth);
        int height = Math.max(resolveSize(minHeight, heightMeasureSpec), minHeight);
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) height = (int) (width * ratio) + extra;
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        float effectiveWidth = width - 2 * padding;
        float effectiveHeight = height - 2 * padding - (barHeight + margin) * 2;
        saturationValueRect.set(padding, padding, padding + effectiveWidth, padding + effectiveHeight);
        hueRect.set(padding, height - padding - barHeight - (barHeight + margin), padding + effectiveWidth, height - padding - (barHeight + margin));
        opacityRect.set(padding, height - padding - barHeight, padding + effectiveWidth, height - padding);
        huePaint.setShader(new LinearGradient(hueRect.left, hueRect.top, hueRect.right, hueRect.top, hueColors, null, Shader.TileMode.CLAMP));
        updateSaturationValueShader();
        updateOpacityShader();
    }

    private void updateOpacityShader() {
        int rgb = Color.HSVToColor(0, new float[]{hue, saturation, value});
        opacityPaint.setShader(new LinearGradient(opacityRect.left, opacityRect.top, opacityRect.right, opacityRect.top,
                rgb & 0x00FFFFFF, rgb | 0xFF000000, Shader.TileMode.CLAMP));
    }

    private void updateSaturationValueShader() {
        int start = Color.HSVToColor(new float[]{hue, 0f, 1f});
        int middle = Color.HSVToColor(new float[]{hue, 1f, 1f});
        LinearGradient saturationShader = new LinearGradient(saturationValueRect.left, saturationValueRect.top,
                saturationValueRect.right, saturationValueRect.top, start, middle, Shader.TileMode.CLAMP);
        LinearGradient valueShader = new LinearGradient(saturationValueRect.left, saturationValueRect.top,
                saturationValueRect.left, saturationValueRect.bottom, Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP);
        saturationValuePaint.setShader(new ComposeShader(saturationShader, valueShader, PorterDuff.Mode.MULTIPLY));
    }

    private float hueX() {
        return hueRect.left + hue / 360f * hueRect.width();
    }

    private float saturationX() {
        return saturationValueRect.left + saturation * saturationValueRect.width();
    }

    private float valueY() {
        return saturationValueRect.top + (1 - value) * saturationValueRect.height();
    }

    private float opacityX() {
        return opacityRect.left + opacity * opacityRect.width();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawRect(saturationValueRect, saturationValuePaint);
        canvas.drawRoundRect(hueRect, barRadius, barRadius, huePaint);
        canvas.drawRoundRect(opacityRect, barRadius, barRadius, opacityPaint);
        float[][] handles = {{hueX(), hueRect.centerY()}, {saturationX(), valueY()}, {opacityX(), opacityRect.centerY()}};
        int[] fills = {
                Color.HSVToColor(0xFF, new float[]{hue, 1f, 1f}),
                Color.HSVToColor(0xFF, new float[]{hue, saturation, value}),
                color,
        };
        selectorPaint.setStyle(Paint.Style.FILL_AND_STROKE);
        for (int i = 0; i < handles.length; i++) {
            selectorPaint.setColor(fills[i]);
            canvas.drawCircle(handles[i][0], handles[i][1], selectorFillRadius, selectorPaint);
        }
        selectorPaint.setColor(Color.WHITE);
        selectorPaint.setStyle(Paint.Style.STROKE);
        selectorPaint.setStrokeWidth(SELECTOR_STROKE);
        for (float[] handle : handles) canvas.drawCircle(handle[0], handle[1], selectorRadius, selectorPaint);
        selectorPaint.setColor(EDGE_COLOR);
        selectorPaint.setStrokeWidth(EDGE_STROKE);
        for (float[] handle : handles) canvas.drawCircle(handle[0], handle[1], edgeRadius, selectorPaint);
    }

    private boolean hit(float x, float y, float centerX, float centerY) {
        return new RectF(centerX - selectorRadius, centerY - selectorRadius, centerX + selectorRadius, centerY + selectorRadius).contains(x, y);
    }

    private RectF expanded(RectF rect) {
        return new RectF(rect.left, rect.top - touchExpansion, rect.right, rect.bottom + touchExpansion);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        ViewParent parent = getParent();
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                if (hit(x, y, hueX(), hueRect.centerY())) draggingHue = true;
                else if (hit(x, y, saturationX(), valueY())) draggingSaturation = true;
                else if (hit(x, y, opacityX(), opacityRect.centerY())) draggingOpacity = true;
                else if (expanded(hueRect).contains(x, y)) draggingHue = true;
                else if (saturationValueRect.contains(x, y)) draggingSaturation = true;
                else if (expanded(opacityRect).contains(x, y)) draggingOpacity = true;
                drag(x, y);
                break;
            case MotionEvent.ACTION_MOVE:
                drag(x, y);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                draggingHue = false;
                draggingSaturation = false;
                draggingOpacity = false;
                if (parent != null) parent.requestDisallowInterceptTouchEvent(false);
                break;
        }
        return true;
    }

    private void drag(float x, float y) {
        if (draggingHue) {
            hue = (clamp(x, hueRect.left, hueRect.right) - hueRect.left) / hueRect.width() * 360f;
            updateSaturationValueShader();
            updateOpacityShader();
            updateSelectedColor();
        } else if (draggingSaturation) {
            saturation = (clamp(x, saturationValueRect.left, saturationValueRect.right) - saturationValueRect.left) / saturationValueRect.width();
            value = 1 - (clamp(y, saturationValueRect.top, saturationValueRect.bottom) - saturationValueRect.top) / saturationValueRect.height();
            updateOpacityShader();
            updateSelectedColor();
        } else if (draggingOpacity) {
            opacity = (clamp(x, opacityRect.left, opacityRect.right) - opacityRect.left) / opacityRect.width();
            updateSelectedColor();
        }
    }

    private void updateSelectedColor() {
        int rgb = Color.HSVToColor(0, new float[]{hue, saturation, value});
        int updated = (rgb & 0x00FFFFFF) | ((int) (opacity * 255) << 24);
        if (color != updated) {
            color = updated;
            if (listener != null) listener.onColorChanged(updated);
        }
        invalidate();
    }

    void select(int newColor) {
        if (selected && color == newColor) return;
        selected = true;
        color = newColor;
        float[] hsv = new float[3];
        Color.colorToHSV(newColor, hsv);
        hue = hsv[0];
        saturation = hsv[1];
        value = hsv[2];
        opacity = ((newColor >>> 24) & 0xFF) / 255f;
        updateSaturationValueShader();
        updateOpacityShader();
        if (listener != null) listener.onColorChanged(newColor);
        invalidate();
    }
}
