package com.mdroid.ai;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;

/** v0.15 look and motion, shared by every screen.
 *  Neon Outline buttons: dark fill, bright accent outline
 *  with a soft glow ring; selected/primary gets a dark
 *  accent fill and a stronger glow. Motion is the first
 *  approved style: slide in from the right + fade,
 *  staggered row by row, 200-300ms, never blocking taps. */
final class UiFx {
    private UiFx() { }

    static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources()
                .getDisplayMetrics().density);
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color),
                Color.green(color), Color.blue(color));
    }

    private static int darken(int color, float f) {
        return Color.rgb((int) (Color.red(color) * f),
                (int) (Color.green(color) * f),
                (int) (Color.blue(color) * f));
    }

    /** Neon outline background. primary = selected or main
     *  action: dark accent fill + full glow ring. Normal:
     *  dark surface fill + bright accent outline. */
    static LayerDrawable neon(Context ctx, Theme theme,
                              boolean primary, int radiusDp) {
        int accent = theme.accent;
        GradientDrawable glow = new GradientDrawable();
        glow.setColor(Color.TRANSPARENT);
        glow.setCornerRadius(dp(ctx, radiusDp + 2));
        glow.setStroke(dp(ctx, 3),
                withAlpha(accent, primary ? 90 : 45));
        GradientDrawable body = new GradientDrawable();
        body.setColor(primary
                ? (theme.light ? withAlpha(accent, 46)
                        : darken(accent, 0.30f))
                : (theme.light ? theme.surface
                        : darken(theme.surface, 0.75f)));
        body.setCornerRadius(dp(ctx, radiusDp));
        body.setStroke(dp(ctx, primary ? 2 : 1),
                primary ? accent : withAlpha(accent, 190));
        LayerDrawable layers = new LayerDrawable(
                new android.graphics.drawable.Drawable[] {
                        glow, body });
        int inset = dp(ctx, 2);
        layers.setLayerInset(1, inset, inset, inset, inset);
        return layers;
    }

    /** Neon Outline chat bubble: dark fill, bright accent
     *  outline + glow, one squared corner on speaker side. */
    static LayerDrawable neonBubble(Context ctx, Theme theme,
                                    boolean fromUser) {
        int accent = theme.accent;
        float r = dp(ctx, 18), small = dp(ctx, 5);
        float[] radii = fromUser
            ? new float[] { r, r, r, r, small, small, r, r }
            : new float[] { small, small, r, r, r, r, r, r };
        GradientDrawable glow = new GradientDrawable();
        glow.setColor(Color.TRANSPARENT);
        glow.setCornerRadii(radii);
        glow.setStroke(dp(ctx, 3), withAlpha(accent,
                fromUser ? 90 : 40));
        GradientDrawable body = new GradientDrawable();
        body.setColor(theme.light ? theme.surface
                : darken(theme.surface, 0.70f));
        body.setCornerRadii(radii);
        body.setStroke(dp(ctx, fromUser ? 2 : 1),
                fromUser ? accent : withAlpha(accent, 150));
        LayerDrawable layers = new LayerDrawable(
                new android.graphics.drawable.Drawable[] {
                        glow, body });
        int inset = dp(ctx, 2);
        layers.setLayerInset(1, inset, inset, inset, inset);
        return layers;
    }

    /** Compact neon row background for list rows/cards. */
    static LayerDrawable neonRow(Context ctx, Theme theme) {
        return neon(ctx, theme, false, 10);
    }

    /** Style a button Neon Outline: one-line label that
     *  ellipsizes instead of wrapping, press scale. */
    static void styleButton(Button b, boolean primary) {
        if (b == null) return;
        Theme theme = Theme.current(b.getContext());
        b.setBackground(neon(b.getContext(), theme, primary, 10));
        b.setTextColor(primary && !theme.light
                ? Color.WHITE : theme.text);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setAllCaps(false);
        pressScale(b);
    }

    /** Small scale dip while pressed; returns false so the
     *  normal click/ripple handling still runs. */
    static void pressScale(final View v) {
        if (v == null) return;
        v.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.96f).scaleY(0.96f)
                        .setDuration(90).start();
            } else if (action == MotionEvent.ACTION_UP
                    || action == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(140)
                        .setInterpolator(
                                new DecelerateInterpolator())
                        .start();
            }
            return false;
        });
    }

    /** Stagger: visible children slide in from the right
     *  and fade, one after another. Direction +1 = from
     *  right (forward), -1 = from left (back). */
    static void stagger(ViewGroup parent, int direction) {
        if (parent == null) return;
        int index = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            slideFade(child, direction, index);
            index++;
            if (index > 14) index = 14;
        }
    }

    static void slideFade(View v, int direction, int index) {
        if (v == null) return;
        float from = dp(v.getContext(), 44) * direction;
        v.setAlpha(0f);
        v.setTranslationX(from);
        v.animate().alpha(1f).translationX(0f)
                .setDuration(240)
                .setStartDelay(Math.min(index, 14) * 32L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /** Whole panel/screen content slides + fades in. */
    static void enter(View v, int direction) {
        slideFade(v, direction, 0);
    }

    /** Bottom panel rises from below while fading in. */
    static void rise(View panel) {
        if (panel == null) return;
        panel.setAlpha(0f);
        panel.setTranslationY(dp(panel.getContext(), 56));
        panel.animate().alpha(1f).translationY(0f)
                .setDuration(260)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /** Dialog zoom + fade on show. */
    static void dialogIn(Dialog dialog) {
        if (dialog == null || dialog.getWindow() == null) return;
        View decor = dialog.getWindow().getDecorView();
        decor.setAlpha(0f);
        decor.setScaleX(0.92f);
        decor.setScaleY(0.92f);
        decor.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(220)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /** Pure logic for host tests: stagger delay cap. */
    static long staggerDelayMs(int index) {
        return Math.min(Math.max(index, 0), 14) * 32L;
    }
}
