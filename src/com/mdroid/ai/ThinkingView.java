package com.mdroid.ai;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * Matrix thinking animation: a neural node with pulsing
 * rings beside green wave bars. Runs only while visible
 * and started; stops itself when detached. No idle loop.
 */
final class ThinkingView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int accent;
    private boolean running;
    private long startedMs;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            invalidate();
            postDelayed(this, 50);
        }
    };

    ThinkingView(Context ctx, int accentColor) {
        super(ctx);
        accent = accentColor;
    }

    void start() {
        if (running) return;
        running = true;
        startedMs = System.currentTimeMillis();
        removeCallbacks(tick);
        post(tick);
    }

    void stop() {
        running = false;
        removeCallbacks(tick);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getVisibility() == VISIBLE) start();
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changed, int vis) {
        super.onVisibilityChanged(changed, vis);
        if (vis == VISIBLE && isAttachedToWindow()) start();
        else stop();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        float d = getResources().getDisplayMetrics().density;
        setMeasuredDimension(Math.round(86 * d),
                Math.round(36 * d));
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float d = getResources().getDisplayMetrics().density;
        double t = (System.currentTimeMillis() - startedMs)
                / 1000.0;
        float cx = 20 * d;
        float cy = getHeight() / 2f;
        // Pulsing rings around the node.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * d);
        for (int i = 0; i < 3; i++) {
            double phase = (t * 0.9 + i / 3.0) % 1.0;
            float r = (float) (5 + phase * 13) * d;
            int alpha = (int) (220 * (1 - phase));
            paint.setColor(accent);
            paint.setAlpha(Math.max(0, alpha));
            c.drawCircle(cx, cy, r, paint);
        }
        // Node centre, breathing.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(accent);
        paint.setAlpha(255);
        float core = (float) (4.5 + Math.sin(t * 5.6) * 1.1) * d;
        c.drawCircle(cx, cy, core, paint);
        // Wave bars.
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(4 * d);
        for (int i = 0; i < 6; i++) {
            float x = (46 + i * 8) * d;
            double s = Math.sin(t * 6.0 + i * 0.9);
            float half = (float) (4 + Math.abs(s) * 11) * d;
            paint.setAlpha(140 + (int) (Math.abs(s) * 115));
            c.drawLine(x, cy - half, x, cy + half, paint);
        }
        paint.setAlpha(255);
    }
}
