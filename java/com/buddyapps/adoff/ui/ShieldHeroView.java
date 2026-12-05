package com.buddyapps.adoff.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Hero emblem view displaying the TOE3K KANG logo inside animated neon-cyan protection rings.
 */
public class ShieldHeroView extends View {

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF dstRect = new RectF();

    private Bitmap logoBitmap;
    private boolean active = false;
    private float pulse = 0f;
    private ValueAnimator animator;

    public ShieldHeroView(Context context) {
        super(context);
        ringPaint.setStyle(Paint.Style.STROKE);
        discPaint.setStyle(Paint.Style.FILL);
    }

    public void setLogoRes(int resId) {
        try {
            logoBitmap = BitmapFactory.decodeResource(getResources(), resId);
            invalidate();
        } catch (Throwable ignored) {}
    }

    public void setActive(boolean isActive) {
        if (this.active == isActive) return;
        this.active = isActive;
        if (active) {
            startPulse();
        } else {
            stopPulse();
        }
        invalidate();
    }

    private void startPulse() {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(2200);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            pulse = (Float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    private void stopPulse() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        pulse = 0f;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (active) startPulse();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopPulse();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h / 2f;
        float baseR = Math.min(w, h) * 0.36f;
        float dp = getResources().getDisplayMetrics().density;

        if (active) {
            for (int i = 0; i < 2; i++) {
                float p = (pulse + i * 0.5f) % 1f;
                float r = baseR + p * (baseR * 0.42f);
                int alpha = Math.round((1f - p) * 145);
                ringPaint.setColor(UiTheme.EMERALD);
                ringPaint.setAlpha(alpha);
                ringPaint.setStrokeWidth(2.4f * dp);
                canvas.drawCircle(cx, cy, r, ringPaint);
            }
        }

        discPaint.setColor(active ? UiTheme.EMERALD_DIM : UiTheme.SURFACE_ELEVATED);
        canvas.drawCircle(cx, cy, baseR, discPaint);

        ringPaint.setColor(active ? UiTheme.BORDER_ACTIVE : UiTheme.BORDER);
        ringPaint.setAlpha(active ? 255 : 180);
        ringPaint.setStrokeWidth(1.8f * dp);
        canvas.drawCircle(cx, cy, baseR, ringPaint);

        if (logoBitmap != null && !logoBitmap.isRecycled()) {
            float logoSize = baseR * 1.85f;
            dstRect.set(cx - logoSize / 2f, cy - logoSize / 2f, cx + logoSize / 2f, cy + logoSize / 2f);
            bitmapPaint.setAlpha(active ? 255 : 195);
            canvas.drawBitmap(logoBitmap, null, dstRect, bitmapPaint);
        }
    }
}
