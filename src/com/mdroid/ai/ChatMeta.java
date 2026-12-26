package com.mdroid.ai;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Pure chat meta helpers (host-testable): token estimate,
 *  long-answer detection, time / duration / stats lines. */
final class ChatMeta {
    private ChatMeta() { }

    /** Rough token estimate when the provider sends no
     *  usage: about 4 characters per token, never below
     *  the word count for short text. Always labelled
     *  "estimate" in the UI. */
    static long estimateTokens(String text) {
        if (text == null || text.isEmpty()) return 0;
        long byChars = (text.length() + 3) / 4;
        long words = text.trim().split("\\s+").length;
        return Math.max(1, Math.max(byChars, words));
    }

    /** Long assistant answer: fixed-height scroll box. */
    static boolean isLongAnswer(String text) {
        if (text == null) return false;
        if (text.length() > 900) return true;
        int lines = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n' && ++lines > 18) {
                return true;
            }
        }
        return false;
    }

    static String formatTime(long ts) {
        if (ts <= 0) return "";
        return new SimpleDateFormat("h:mm a", Locale.US)
                .format(new Date(ts));
    }

    static long dayKey(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        return c.get(Calendar.YEAR) * 1000L
                + c.get(Calendar.DAY_OF_YEAR);
    }

    static String dayLabel(long ts, long now) {
        if (ts <= 0) return "";
        if (dayKey(ts) == dayKey(now)) return "Today";
        if (dayKey(ts) == dayKey(now - 86400000L)) {
            return "Yesterday";
        }
        return new SimpleDateFormat("d MMM yyyy", Locale.US)
                .format(new Date(ts));
    }

    static String formatDuration(long ms) {
        if (ms < 0) ms = 0;
        if (ms < 1000) return ms + "ms";
        double s = ms / 1000.0;
        if (s < 60) {
            return String.format(Locale.US, "%.1fs", s);
        }
        long m = (long) (s / 60);
        return m + "m" + Math.round(s - m * 60) + "s";
    }

    static long tokensPerSecond(long outTokens, long ms) {
        if (outTokens <= 0 || ms <= 0) return 0;
        return Math.round(outTokens * 1000.0 / ms);
    }

    static String group(long n) {
        return String.format(Locale.US, "%,d", n);
    }

    /** Compact count: 819, 11.4k, 101.4k, 1.2M. */
    static String compact(long n) {
        if (n < 1000) return String.valueOf(n);
        if (n < 1000000) {
            return trim1(n / 1000.0) + "k";
        }
        return trim1(n / 1000000.0) + "M";
    }

    private static String trim1(double v) {
        String s = String.format(Locale.US, "%.1f", v);
        return s.endsWith(".0")
                ? s.substring(0, s.length() - 2) : s;
    }

    /** Final stats line under an assistant answer, short
     *  enough for one line, e.g. "6:26 PM \u00b7 5m7s \u00b7
     *  In 101.4k Out 11.4k \u00b7 92 tok/s" (+ " est."). */
    static String statsLine(long ts, long durationMs,
            long inTokens, long outTokens, boolean estimate) {
        return statsLine(ts, durationMs, durationMs,
                inTokens, outTokens, estimate);
    }

    static String statsLine(long ts, long durationMs,
            long genMs, long inTokens, long outTokens,
            boolean estimate) {
        StringBuilder sb = new StringBuilder();
        String time = formatTime(ts);
        if (!time.isEmpty()) sb.append(time).append(" \u00b7 ");
        sb.append(formatDuration(durationMs));
        sb.append(" \u00b7 In ").append(compact(inTokens));
        sb.append(" Out ").append(compact(outTokens));
        long tps = tokensPerSecond(outTokens, genMs);
        if (tps > 0) sb.append(" \u00b7 ").append(tps)
                .append(" tok/s");
        if (estimate) sb.append(" est.");
        return sb.toString();
    }

    /** Live streaming label for the thinking row. */
    static String liveLabel(long outTokens, long elapsedMs) {
        long tps = tokensPerSecond(outTokens, elapsedMs);
        return "Streaming \u00b7 Out ~" + compact(outTokens)
                + (tps > 0 ? " · " + tps + " tok/s" : "");
    }
}
