package com.mdroid.ai;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

import java.util.function.BooleanSupplier;

/**
 * Animated Mdroid neural-node header logo (v0.10).
 * Same node cluster as mdroid_logo.png, drawn live:
 * gentle pulse when idle, faster/brighter pulse with a
 * light traveling along the connecting lines while the
 * agent is thinking/working, and one glow ring when a
 * task finishes. Lightweight custom drawing only;
 * animation pauses whenever the view is not visible.
 */
final class AnimatedLogoView extends View {
    // Node positions/radii matching mdroid_logo.png,
    // normalized to a 1x1 box.
    private static final float[][] NODES = {
        {0.50f, 0.16f, 0.066f},
        {0.27f, 0.29f, 0.076f},
        {0.74f, 0.32f, 0.076f},
        {0.35f, 0.57f, 0.066f},
        {0.65f, 0.59f, 0.066f},
        {0.24f, 0.85f, 0.076f},
        {0.50f, 0.89f, 0.066f},
        {0.76f, 0.80f, 0.076f},
    };
    private static final int[][] EDGES = {
        {0, 1}, {0, 2}, {1, 3}, {2, 4}, {3, 4},
        {3, 5}, {3, 6}, {4, 6}, {4, 7}, {5, 6}, {6, 7},
    };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int accent;
    private final int lineColor;
    private BooleanSupplier workingSupplier;
    private boolean wasWorking;
    private long ringStartMs;
    private boolean running;

    AnimatedLogoView(Context ctx, int accentColor) {
        super(ctx);
        accent = accentColor;
        lineColor = darken(accentColor, 0.55f);
        setContentDescription("Mdroid AI logo");
    }

    /** Real agent state from the hosting screen; when no
     *  supplier is set the logo only idle-pulses. */
    void setWorkingSupplier(BooleanSupplier supplier) {
        workingSupplier = supplier;
    }

    private static int darken(int color, float factor) {
        return Color.rgb(
                (int) (Color.red(color) * factor),
                (int) (Color.green(color) * factor),
                (int) (Color.blue(color) * factor));
    }

    private boolean working() {
        try {
            return workingSupplier != null
                    && workingSupplier.getAsBoolean();
        } catch (Exception e) {
            return false;
        }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            invalidate();
            boolean w = working();
            boolean ring = LogoAnimMath.ringProgress(
                    System.currentTimeMillis(), ringStartMs) >= 0;
            postDelayed(this,
                    LogoAnimMath.frameDelayMs(w, ring));
        }
    };

    private void startAnim() {
        if (running) return;
        running = true;
        removeCallbacks(tick);
        post(tick);
    }

    private void stopAnim() {
        running = false;
        removeCallbacks(tick);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getVisibility() == VISIBLE) startAnim();
    }

    @Override protected void onDetachedFromWindow() {
        stopAnim();
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changed,
            int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (visibility == VISIBLE && isAttachedToWindow()) {
            startAnim();
        } else {
            stopAnim();
        }
    }

    @Override public void onWindowVisibilityChanged(
            int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && isAttachedToWindow()
                && getVisibility() == VISIBLE) {
            startAnim();
        } else {
            stopAnim();
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        long now = System.currentTimeMillis();
        boolean w = working();
        if (wasWorking && !w) {
            // Task just finished: one glow ring.
            ringStartMs = now;
        }
        wasWorking = w;

        float size = Math.min(getWidth(), getHeight());
        if (size <= 0) return;
        float ox = (getWidth() - size) / 2f;
        float oy = (getHeight() - size) / 2f;

        // Done glow ring behind the cluster.
        double ring = LogoAnimMath.ringProgress(now, ringStartMs);
        if (ring >= 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(size * 0.035f);
            paint.setColor(accent);
            paint.setAlpha((int) (200 * (1.0 - ring)));
            float r = size * (0.30f + 0.20f * (float) ring);
            canvas.drawCircle(ox + size / 2f, oy + size / 2f,
                    r, paint);
            paint.setAlpha(255);
        }

        // Connecting lines.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(size * 0.045f);
        paint.setColor(lineColor);
        for (int[] e : EDGES) {
            canvas.drawLine(
                    ox + NODES[e[0]][0] * size,
                    oy + NODES[e[0]][1] * size,
                    ox + NODES[e[1]][0] * size,
                    oy + NODES[e[1]][1] * size, paint);
        }

        // Light traveling along the lines while working.
        if (w) {
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < EDGES.length; i++) {
                double t = LogoAnimMath.travelPos(now, true, i);
                if (t < 0) continue;
                float[] a = NODES[EDGES[i][0]];
                float[] b = NODES[EDGES[i][1]];
                float x = ox + (a[0] + (b[0] - a[0])
                        * (float) t) * size;
                float y = oy + (a[1] + (b[1] - a[1])
                        * (float) t) * size;
                paint.setColor(Color.WHITE);
                paint.setAlpha(90);
                canvas.drawCircle(x, y, size * 0.045f, paint);
                paint.setColor(accent);
                paint.setAlpha(255);
                canvas.drawCircle(x, y, size * 0.028f, paint);
            }
        }

        // Nodes with pulsing scale and glow.
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < NODES.length; i++) {
            float x = ox + NODES[i][0] * size;
            float y = oy + NODES[i][1] * size;
            double scale = LogoAnimMath.nodeScale(now, w, i);
            double glow = LogoAnimMath.nodeGlow(now, w, i);
            float r = NODES[i][2] * size * (float) scale;
            if (w) {
                paint.setColor(accent);
                paint.setAlpha((int) (70 * glow));
                canvas.drawCircle(x, y, r * 1.9f, paint);
            }
            paint.setColor(accent);
            paint.setAlpha((int) (255 * Math.min(1.0, glow)));
            canvas.drawCircle(x, y, r, paint);
        }
        paint.setAlpha(255);
    }
}
