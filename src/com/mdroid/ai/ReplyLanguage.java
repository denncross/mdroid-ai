package com.mdroid.ai;

import java.util.Locale;

/**
 * Deterministic reply-language hint from the user's latest
 * message only.
 *
 * A generic "reply in the user's language" rule was not
 * enough: an English prompt ("open now speedtest.html
 * using local web") was answered in roman Hindi/Urdu,
 * apparently pulled by earlier history/tool output. So
 * every request now carries a strict hint naming the
 * detected language of the latest user message, and
 * saying it overrides history and tool output.
 *
 * Pure logic, host-testable. Detection is deliberately
 * small: script ranges first, then common-word scoring
 * for Latin-script languages. Unknown text still gets a
 * strict "same language as the latest message" hint.
 */
final class ReplyLanguage {
    private ReplyLanguage() { }

    /** Strict hint to append to a system prompt. */
    static String hint(String latestUserText) {
        String lang = detect(latestUserText);
        if (lang == null) {
            return "\n\nREPLY LANGUAGE (strict): reply only "
                + "in the same language as the user's "
                + "latest message. This overrides the "
                + "language of earlier messages, tool "
                + "output and file contents. Never switch "
                + "to a different language. Code, file "
                + "names, paths and URLs stay unchanged.";
        }
        return "\n\nREPLY LANGUAGE (strict): the user's "
            + "latest message is in " + lang + ". Reply "
            + "ONLY in " + lang + " - every sentence, "
            + "summary and explanation. This overrides "
            + "the language of earlier messages, tool "
            + "output and file contents; never switch to "
            + "a different language (for example, an "
            + "English prompt must never be answered in "
            + "roman Hindi/Urdu or any other language). "
            + "Code, file names, paths and URLs stay "
            + "unchanged.";
    }

    /** Detected language name, or null if unsure. */
    static String detect(String text) {
        if (text == null) return null;
        String script = scriptLanguage(text);
        if (script != null) return script;
        String c = " " + text.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z\\u00e0-\\u024f ]", " ")
                .replaceAll("\\s+", " ") + " ";
        if (c.trim().isEmpty()) return null;
        int english = score(c, ENGLISH);
        int local = score(c, LOCAL);
        int hindiRoman = score(c, HINDI_ROMAN);
        int spanish = score(c, SPANISH);
        int french = score(c, FRENCH);
        int german = score(c, GERMAN);
        int portuguese = score(c, PORTUGUESE);
        int best = english;
        String name = "English";
        if (local > best) {
            best = local;
            name = "Bahasa Melayu / Bahasa Indonesia";
        }
        if (hindiRoman > best) {
            best = hindiRoman;
            name = "roman Hindi/Urdu (same style as the "
                    + "user's latest message)";
        }
        if (spanish > best) { best = spanish; name = "Spanish"; }
        if (french > best) { best = french; name = "French"; }
        if (german > best) { best = german; name = "German"; }
        if (portuguese > best) {
            best = portuguese;
            name = "Portuguese";
        }
        return best > 0 ? name : null;
    }

    private static int score(String padded, String[] words) {
        int s = 0;
        for (String w : words) {
            if (padded.contains(" " + w + " ")) s++;
        }
        return s;
    }

    private static String scriptLanguage(String text) {
        int arabic = 0, devanagari = 0, han = 0, kana = 0;
        int hangul = 0, thai = 0, cyrillic = 0, hebrew = 0;
        int greek = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '\u0600' && ch <= '\u06FF') arabic++;
            else if (ch >= '\u0900' && ch <= '\u097F') {
                devanagari++;
            } else if (ch >= '\u4E00' && ch <= '\u9FFF') han++;
            else if (ch >= '\u3040' && ch <= '\u30FF') kana++;
            else if (ch >= '\uAC00' && ch <= '\uD7AF') hangul++;
            else if (ch >= '\u0E00' && ch <= '\u0E7F') thai++;
            else if (ch >= '\u0400' && ch <= '\u04FF') cyrillic++;
            else if (ch >= '\u0590' && ch <= '\u05FF') hebrew++;
            else if (ch >= '\u0370' && ch <= '\u03FF') greek++;
        }
        if (kana > 0) return "Japanese";
        if (hangul > 0) return "Korean";
        if (han > 0) return "Chinese";
        if (devanagari > 0) return "Hindi";
        if (arabic > 0) {
            return "the same Arabic-script language as "
                    + "the user's latest message";
        }
        if (thai > 0) return "Thai";
        if (cyrillic > 0) {
            return "the same Cyrillic-script language as "
                    + "the user's latest message";
        }
        if (hebrew > 0) return "Hebrew";
        if (greek > 0) return "Greek";
        return null;
    }

    private static final String[] ENGLISH = {
        "the", "and", "with", "using", "use", "open",
        "now", "please", "write", "install", "make",
        "create", "show", "tell", "what", "how", "why",
        "can", "you", "this", "that", "for", "from",
        "file", "page", "local", "web", "run", "check",
        "fix", "build", "add", "remove", "change",
        "hello", "hi", "hey", "thanks", "thank",
        "yes", "no", "okay", "help", "explain", "give",
        "list", "find", "search", "download", "update",
        "start", "stop", "test", "error", "problem"
    };

    // Common words of the local language family the app
    // already detects for voice narration.
    private static final String[] LOCAL = {
        "buka", "cari", "taip", "tunjuk", "tekan",
        "hantar", "tolong", "harga", "tengok", "padam",
        "bayar", "beli", "tutup", "skrin", "kemudian",
        "lepas", "saya", "awak", "buat", "pergi",
        "pilih", "balik", "masuk", "keluar", "pasang",
        "tulis", "baca", "jalan", "siap", "sekarang",
        "dalam", "untuk", "dengan", "jangan", "boleh",
        "nak", "dan", "yang", "ini", "itu", "fail",
        "gambar", "bahasa", "bahasa", "bahasa", "bahasa",
        "lah", "lah", "lah", "tak",
        "tidak",
        "ada", "macam", "mana", "kenapa", "sebab",
        "dulu", "lagi", "saja", "semua",
        "tolonglah", "baik", "terima", "kasih"
    };

    private static final String[] HINDI_ROMAN = {
        "hai", "karo", "kholo", "dikhe", "dikhein",
        "mein", "mera", "meri", "aap", "chahte",
        "agar", "phir", "wahi", "ye", "bas", "kar",
        "diya", "hoga", "kya", "nahi", "aur", "bhi",
        "ka", "ki", "ke", "ko", "se", "par"
    };

    private static final String[] SPANISH = {
        "hola", "gracias", "por", "favor", "quiero",
        "puedes", "como", "que", "una", "para", "con",
        "los", "las", "del", "esta", "esto"
    };

    private static final String[] FRENCH = {
        "bonjour", "merci", "je", "tu", "vous",
        "pour", "avec", "une", "des", "les", "est",
        "comment", "pourquoi", "fichier"
    };

    private static final String[] GERMAN = {
        "hallo", "danke", "ich", "du", "und", "die",
        "das", "der", "mit", "für", "wie", "warum",
        "datei", "bitte"
    };

    private static final String[] PORTUGUESE = {
        "olá", "obrigado", "você", "para", "com",
        "uma", "como", "porque", "arquivo", "favor"
    };
}
