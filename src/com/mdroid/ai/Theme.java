package com.mdroid.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

/** Mdroid AI themes. Default Matrix AI: black-green neural nodes.
 *  Other AI styles switchable in Settings, Appearance:
 *  Orb, Aurora, Galaxy, Pulse, Crystal, Solar, Pearl, Void, Holo.
 *  Each style has its own accent and send-button shape.
 *  Read on activity create; changing theme recreates the screen. */
final class Theme {
    final String name;
    final int bg, surface, surface2, border, text, muted, faint, accent;
    final boolean light;

    private Theme(String name, String bg, String surface,
                  String surface2, String border, String text,
                  String muted, String faint, String accent,
                  boolean light) {
        this.name = name;
        this.bg = Color.parseColor(bg);
        this.surface = Color.parseColor(surface);
        this.surface2 = Color.parseColor(surface2);
        this.border = Color.parseColor(border);
        this.text = Color.parseColor(text);
        this.muted = Color.parseColor(muted);
        this.faint = Color.parseColor(faint);
        this.accent = Color.parseColor(accent);
        this.light = light;
    }

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("appearance",
                Context.MODE_PRIVATE);
    }

    private static String stringPref(Context ctx, String key,
                                     String fallback) {
        try {
            String v = prefs(ctx).getString(key, fallback);
            return v == null ? fallback : v;
        } catch (ClassCastException e) {
            return fallback;
        }
    }

    static final String[] STYLE_NAMES = {
        "matrix", "orb", "aurora", "galaxy", "pulse",
        "crystal", "solar", "pearl", "void", "holo"};
    static final String[] STYLE_LABELS = {
        "Matrix AI", "Orb", "Aurora", "Galaxy", "Pulse",
        "Crystal", "Solar", "Pearl", "Void", "Holo"};

    static String styleName(Context ctx) {
        String n = stringPref(ctx, "theme", "matrix");
        for (String s : STYLE_NAMES) {
            if (s.equals(n)) return n;
        }
        return "matrix";
    }

    static int accentColor(Context ctx) {
        return current(ctx).accent;
    }

    /** Send button corner radius per AI style: every style's
     *  send/composer looks different, never all the same. */
    static int sendRadiusDp(Context ctx) {
        switch (styleName(ctx)) {
            case "orb": return 999;
            case "aurora": return 18;
            case "galaxy": return 24;
            case "pulse": return 14;
            case "crystal": return 4;
            case "solar": return 999;
            case "pearl": return 999;
            case "void": return 999;
            case "holo": return 6;
            default: return 8;
        }
    }

    static Theme current(Context ctx) {
        String name = styleName(ctx);
        switch (name) {
            case "orb":
                return new Theme(name, "#0A0A22", "#181838",
                        "#22224A", "#3A3A7A", "#FFFFFF",
                        "#B8B8E0", "#8282B8", "#965AFF", false);
            case "aurora":
                return new Theme(name, "#06141C", "#0E2A34",
                        "#143A46", "#1E5A64", "#FFFFFF",
                        "#A8D8CC", "#6E9A92", "#00E6BE", false);
            case "galaxy":
                return new Theme(name, "#08061E", "#1A123E",
                        "#241A52", "#46307E", "#FFFFFF",
                        "#C8B8E8", "#8E7EB8", "#C878FF", false);
            case "pulse":
                return new Theme(name, "#14081E", "#2E143A",
                        "#3E1C4E", "#642E7E", "#FFFFFF",
                        "#E0B8D8", "#A87E9E", "#FF5AC8", false);
            case "crystal":
                return new Theme(name, "#0C1222", "#1C2A48",
                        "#263A5E", "#3E5E8E", "#FFFFFF",
                        "#B8D4F0", "#7E9ABE", "#78D2FF", false);
            case "solar":
                return new Theme(name, "#200E06", "#3E2010",
                        "#522C16", "#7E4A24", "#FFF4EC",
                        "#E8C8B0", "#B08E74", "#FF9632", false);
            case "pearl":
                return new Theme(name, "#F0F2FA", "#FFFFFF",
                        "#E6EAF6", "#D2D8EC", "#141828",
                        "#5A6482", "#8E96B4", "#785AFF", true);
            case "void":
                return new Theme(name, "#050508", "#121218",
                        "#1C1C24", "#2E2E3A", "#FFFFFF",
                        "#A8A8B8", "#70707E", "#FFFFFF", false);
            case "holo":
                return new Theme(name, "#041024", "#0A2448",
                        "#12325E", "#1E4E8E", "#FFFFFF",
                        "#A8CCF0", "#6E92BE", "#00C8FF", false);
            default:
                return new Theme("matrix", "#03130C", "#08241A",
                        "#0C3224", "#14664A", "#F2FFF8",
                        "#9AD8BE", "#6FA98C", "#00FFAA", false);
        }
    }
}
