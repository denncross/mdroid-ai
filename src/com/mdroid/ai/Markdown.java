package com.mdroid.ai;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;

/** Minimal markdown renderer for chat replies: headings,
 *  bold, italic, inline code, code blocks, lists, links.
 *  Markers never show raw in chat. */
final class Markdown {
    private Markdown() { }

    /**
     * Plain-text version with every markdown marker removed,
     * for summary cards, step logs and speech. Bold, italic,
     * code, headings, links and list markers never show raw.
     * Underscores inside words (file names) are kept.
     */
    static String strip(String src) {
        if (src == null) return "";
        String s = src.replace("\r\n", "\n");
        s = s.replaceAll("(?m)^```[a-zA-Z0-9_-]*\\s*$", "");
        s = s.replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1");
        s = s.replaceAll("\\*\\*([^*]+)\\*\\*", "$1");
        s = s.replaceAll("__([^_]+)__", "$1");
        s = s.replaceAll("~~([^~]+)~~", "$1");
        s = s.replaceAll("`([^`]+)`", "$1");
        s = s.replaceAll("(?m)^#{1,6}\\s+", "");
        s = s.replaceAll("(?m)^>\\s?", "");
        s = s.replaceAll("(?m)^\\s*[-*+]\\s+", "- ");
        s = s.replace("**", "").replace("__", "")
                .replace("~~", "").replace("`", "");
        // Single-star italic leftovers, not list bullets.
        s = s.replaceAll("\\*([^\\n*]+)\\*", "$1");
        return s.trim();
    }

    static CharSequence render(String src) {
        if (src == null) return "";
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = src.replace("\r\n", "\n").split("\n", -1);
        boolean inCode = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String trim = line.trim();
            if (trim.startsWith("```")) {
                inCode = !inCode;
                continue;
            }
            if (out.length() > 0) out.append("\n");
            if (inCode) {
                int start = out.length();
                out.append(line);
                out.setSpan(new TypefaceSpan("monospace"),
                        start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(
                        Color.parseColor("#0A2E20")),
                        start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            int heading = 0;
            while (heading < trim.length() && heading < 4
                    && trim.charAt(heading) == '#') heading++;
            if (heading > 0 && heading < trim.length()
                    && trim.charAt(heading) == ' ') {
                int start = out.length();
                appendInline(out, trim.substring(heading + 1));
                out.setSpan(new StyleSpan(Typeface.BOLD),
                        start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(
                        heading == 1 ? 1.35f
                                : heading == 2 ? 1.2f : 1.1f),
                        start, out.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            if (trim.equals("---") || trim.equals("***")) {
                out.append("────────");
                continue;
            }
            String body = line;
            String t = trim;
            if (t.startsWith("- ") || t.startsWith("* ")
                    || t.startsWith("+ ")) {
                body = "•  " + t.substring(2);
            } else if (t.matches("^\\d+[.)]\\s+.*")) {
                body = t.replaceFirst("^(\\d+)[.)]\\s+",
                        "$1.  ");
            } else if (t.startsWith("> ")) {
                body = "▎ " + t.substring(2);
            }
            appendInline(out, body);
        }
        return out;
    }

    private static void appendInline(SpannableStringBuilder out,
            String s) {
        int i = 0;
        while (i < s.length()) {
            if (s.startsWith("**", i) || s.startsWith("__", i)) {
                String mark = s.substring(i, i + 2);
                int end = s.indexOf(mark, i + 2);
                if (end > i + 2) {
                    int start = out.length();
                    appendInline(out, s.substring(i + 2, end));
                    out.setSpan(new StyleSpan(Typeface.BOLD),
                            start, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 2;
                    continue;
                }
            }
            char c = s.charAt(i);
            if (c == '`') {
                int end = s.indexOf('`', i + 1);
                if (end > i + 1) {
                    int start = out.length();
                    out.append(s.substring(i + 1, end));
                    out.setSpan(new TypefaceSpan("monospace"),
                            start, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new BackgroundColorSpan(
                            Color.parseColor("#0A2E20")),
                            start, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 1;
                    continue;
                }
            }
            if (c == '*' || c == '_') {
                int end = s.indexOf(c, i + 1);
                if (end > i + 1) {
                    int start = out.length();
                    appendInline(out, s.substring(i + 1, end));
                    out.setSpan(new StyleSpan(Typeface.ITALIC),
                            start, out.length(),
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    i = end + 1;
                    continue;
                }
            }
            if (c == '[') {
                int close = s.indexOf("](", i);
                int end = close > 0 ? s.indexOf(')', close) : -1;
                if (close > i && end > close) {
                    appendInline(out, s.substring(i + 1, close));
                    i = end + 1;
                    continue;
                }
            }
            if (c == '~' && s.startsWith("~~", i)) {
                int end = s.indexOf("~~", i + 2);
                if (end > i + 2) {
                    appendInline(out, s.substring(i + 2, end));
                    i = end + 2;
                    continue;
                }
            }
            out.append(c);
            i++;
        }
    }
}
