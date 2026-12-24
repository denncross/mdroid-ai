package com.mdroid.ai;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.util.Set;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/**
 * Agent voice narration (v0.7 Phone Agent, v0.8 also Full
 * Agent): short spoken action lines using the phone's
 * built-in TextToSpeech. No provider TTS, no extra cost.
 *
 * Toggle: "Agent voice", persisted, default ON, shared by
 * Phone Agent and Full Agent, separate from Agent sound.
 * Only short narration is spoken (start, working, approval,
 * done, stopped, error). Code, long output, screen contents,
 * passwords, codes and keys are never read aloud.
 *
 * v0.8 robustness: speech asked for before the engine is
 * ready is queued (not dropped), init success/failure is
 * reported through the listener, speak() failures are
 * reported once with plain guidance, and a phone with no
 * TTS engine at all says so instead of failing silently.
 * Non-English commands get phrases in the command
 * language with a matching voice when the phone has
 * one, else a clean fallback note.
 */
final class AgentVoice {
    interface Listener {
        /** Plain status for the step log / chat. */
        void onVoiceStatus(String message, boolean failed);
    }

    private static final String PREF = "phone_agent_voice";
    private static final int MAX_QUEUED = 6;
    // v0.9 Agent Voice settings (Settings, Agent Voice).
    static final String PREF_GENDER = "agent_voice_gender";
    static final String PREF_PITCH = "agent_voice_pitch";
    static final String PREF_SPEED = "agent_voice_speed";
    static final String PREF_CHOSEN = "agent_voice_chosen";

    private final Context ctx;
    private final Listener listener;
    private TextToSpeech tts;
    private volatile boolean ready;
    private volatile boolean initFailed;
    private volatile boolean voiceDataMissingReported;
    private volatile Voice pinnedVoice;
    private volatile boolean pinnedLocalVoice;
    private volatile boolean speakFailedReported;
    private volatile long lastSpokeMs;
    private final Deque<String[]> pending = new ArrayDeque<>();

    AgentVoice(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    static boolean isEnabled(Context ctx) {
        try {
            return ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE)
                    .getBoolean(PREF, true);
        } catch (Exception e) {
            return true;
        }
    }

    static void setEnabled(Context ctx, boolean on) {
        try {
            ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE).edit()
                    .putBoolean(PREF, on).apply();
        } catch (Exception ignored) { }
    }

    /** "male" (user default) or "female". */
    static String gender(Context ctx) {
        try {
            String g = ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE)
                    .getString(PREF_GENDER, "male");
            return "female".equals(g) ? "female" : "male";
        } catch (Exception e) {
            return "male";
        }
    }

    static void setGender(Context ctx, String gender) {
        try {
            ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE).edit()
                    .putString(PREF_GENDER, gender)
                    .remove(PREF_PITCH).apply();
        } catch (Exception ignored) { }
    }

    /** Pitch multiplier. Male default is lower so a
     *  female-only local voice still sounds male. */
    static float pitch(Context ctx) {
        try {
            float def = "male".equals(gender(ctx))
                    ? 0.78f : 1.0f;
            float v = ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE)
                    .getFloat(PREF_PITCH, def);
            return Math.max(0.5f, Math.min(1.5f, v));
        } catch (Exception e) {
            return 0.78f;
        }
    }

    static void setPitch(Context ctx, float pitch) {
        try {
            ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE).edit()
                    .putFloat(PREF_PITCH, pitch).apply();
        } catch (Exception ignored) { }
    }

    /** Speech rate. Default slower than engine default
     *  so short lines are clear on a phone speaker. */
    static float speed(Context ctx) {
        try {
            float v = ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE)
                    .getFloat(PREF_SPEED, 0.92f);
            return Math.max(0.6f, Math.min(1.4f, v));
        } catch (Exception e) {
            return 0.92f;
        }
    }

    static void setSpeed(Context ctx, float speed) {
        try {
            ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE).edit()
                    .putFloat(PREF_SPEED, speed).apply();
        } catch (Exception ignored) { }
    }

    /** Name of the one pinned voice, for Settings. */
    static String chosenVoiceName(Context ctx) {
        try {
            String n = ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE)
                    .getString(PREF_CHOSEN, "");
            return n == null ? "" : n;
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Gender heuristic for a TTS voice. Android does not
     * expose voice gender directly, so use the name and
     * features engines ship (for example names containing
     * "#male" / "#female"). Returns "male", "female" or
     * "" when unknown. Host-tested logic.
     */
    static String voiceGender(String name,
            Set<String> features) {
        String n = name == null ? ""
                : name.toLowerCase(Locale.ROOT);
        if (features != null) {
            for (String f : features) {
                String fl = f.toLowerCase(Locale.ROOT);
                if (fl.contains("female")) return "female";
                if (fl.contains("male")) return "male";
            }
        }
        if (n.contains("female")) return "female";
        if (n.contains("male")) return "male";
        return "";
    }

    /**
     * Score a voice for pinning: the user's preferred
     * language first (so it is never pronounced by a
     * voice for another language), then the chosen
     * gender, local over network, then quality.
     */
    static int voiceScore(String lang, String country,
            String name, Set<String> features, int quality,
            boolean networkRequired, String wantGender,
            String preferredLang) {
        int score = quality;
        if (preferredLang != null
                && preferredLang.equals(lang)) {
            score += 10000;
        } else if ("en".equals(lang)) {
            score += 1000;
        }
        String g = voiceGender(name, features);
        if (wantGender.equals(g)) score += 3000;
        else if (!g.isEmpty()) score -= 1500;
        if (networkRequired) score -= 800;
        return score;
    }

    boolean isReady() {
        return ready;
    }

    boolean initFailed() {
        return initFailed;
    }

    /** Start TTS early (async) so it is ready for the task. */
    synchronized void init() {
        try {
            if (tts != null) return;
            initFailed = false;
            tts = new TextToSpeech(ctx, status -> {
                if (status == TextToSpeech.SUCCESS) {
                    selectAndPinVoice();
                    try {
                        tts.setOnUtteranceProgressListener(
                                new UtteranceProgressListener() {
                            @Override public void onStart(
                                    String id) {
                                AgentSounds.setDucked(true);
                            }
                            @Override public void onDone(
                                    String id) {
                                AgentSounds.setDucked(false);
                            }
                            @Override public void onError(
                                    String id) {
                                AgentSounds.setDucked(false);
                            }
                        });
                    } catch (Exception ignored) { }
                    ready = true;
                    String engine = "";
                    try {
                        if (tts != null
                                && tts.getDefaultEngine()
                                        != null) {
                            engine = " ("
                                    + tts.getDefaultEngine()
                                    + ")";
                        }
                    } catch (Exception ignored) { }
                    report("Voice ready" + engine + ".",
                            false);
                    flushPending();
                } else {
                    ready = false;
                    initFailed = true;
                    synchronized (pending) {
                        pending.clear();
                    }
                    report("No text-to-speech voice on this "
                            + "phone, so the agent cannot "
                            + "speak. Install a speech app "
                            + "(for example Speech Recognition "
                            + "and Synthesis from Google), "
                            + "then set it in Android "
                            + "Settings, Accessibility, "
                            + "Text-to-speech output, and pick "
                            + "your language. Agent sound "
                            + "still works.", true);
                }
            });
        } catch (Exception e) {
            initFailed = true;
            report("Voice could not start on this phone. "
                    + "Check Android Settings, Accessibility, "
                    + "Text-to-speech output.", true);
        }
    }

    private void report(String message, boolean failed) {
        if (listener != null) {
            try {
                listener.onVoiceStatus(message, failed);
            } catch (Exception ignored) { }
        }
    }

    /**
     * Local-language detection on the user command:
     * common local words are matched, so short and
     * mixed commands still land in the local language,
     * while plain English commands stay English.
     */
    static boolean usesLocalLanguage(String command) {
        if (command == null) return false;
        String c = " " + command.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z ]", " ") + " ";
        String[] strong = {"buka", "cari", "taip", "tunjuk",
                "tekan", "hantar", "tolong", "harga", "tengok",
                "padam", "bayar", "beli", "tutup", "skrin",
                "kemudian", "lepas", "saya", "awak", "buat",
                "pergi", "pilih", "balik", "masuk", "keluar",
                "pasang", "tulis", "baca", "jalan", "siap",
                "sekarang", "dalam", "untuk", "dengan",
                "jangan", "boleh", "nak", "dan", "yang",
                "ini", "itu", "fail", "gambar", "video"};
        int score = 0;
        for (String w : strong) {
            if (c.contains(" " + w + " ")) score++;
        }
        return score >= 1;
    }

    void speak(String text, boolean localLang, boolean priority) {
        try {
            if (text == null || text.trim().isEmpty()) return;
            if (!isEnabled(ctx)) return;
            long now = System.currentTimeMillis();
            if (!priority && now - lastSpokeMs < 1200) return;
            lastSpokeMs = now;
            String clean = Markdown.strip(text)
                    .replaceAll("\\s+", " ").trim();
            if (clean.isEmpty()) return;
            if (clean.length() > 220) {
                clean = clean.substring(0, 220);
            }
            if (!ready) {
                if (initFailed) return;
                synchronized (pending) {
                    while (pending.size() >= MAX_QUEUED) {
                        pending.pollFirst();
                    }
                    pending.addLast(new String[]{clean,
                            localLang ? "ms" : "en"});
                }
                init();
                return;
            }
            doSpeak(clean, localLang);
        } catch (Exception ignored) { }
    }

    /** Test voice button: always tries, reports the result. */
    void test(boolean localLang) {
        if (!isEnabled(ctx)) {
            report("Agent voice is OFF. Turn it ON first.",
                    true);
            return;
        }
        lastSpokeMs = 0;
        if (!ready && !initFailed) {
            report("Voice is starting, one moment...",
                    false);
        }
        speak(localLang
                ? "Baik, saya buat sekarang. Suara agent "
                        + "berfungsi, dan saya boleh "
                        + "bercakap dengan jelas."
                : "Okay, I will do it now. Agent voice "
                        + "is working, and I can speak "
                        + "clearly.",
                localLang, true);
        if (ready) {
            report("Test voice sent to the phone speaker.",
                    false);
        }
    }

    private void flushPending() {
        while (true) {
            String[] next;
            synchronized (pending) {
                next = pending.pollFirst();
            }
            if (next == null || !ready) return;
            doSpeak(next[0], "ms".equals(next[1]));
        }
    }

    /**
     * Pick ONE voice and pin it for every agent line,
     * in every language, so the voice never switches
     * male/female between calls. Prefers a voice for
     * the user's preferred language and chosen gender
     * at the highest quality the engine lists; pitch
     * covers engines whose local voice is female-only.
     */
    /** Language the pinned voice should match: the
     *  saved speech-to-text language when one is picked,
     *  else the phone language. */
    private String preferredLanguage() {
        try {
            String saved = LocalVoice.language(ctx);
            if (saved != null && !"auto".equals(saved)
                    && !saved.isEmpty()) {
                return saved;
            }
        } catch (Exception ignored) { }
        String device = Locale.getDefault().getLanguage();
        return device == null || device.isEmpty()
                ? "en" : device;
    }

    private void selectAndPinVoice() {
        try {
            if (tts == null) return;
            String want = gender(ctx);
            Voice best = null;
            int bestScore = Integer.MIN_VALUE;
            Set<Voice> voices = null;
            try {
                voices = tts.getVoices();
            } catch (Exception ignored) { }
            if (voices != null) {
                for (Voice v : voices) {
                    if (v == null || v.getLocale() == null) {
                        continue;
                    }
                    int score = voiceScore(
                            v.getLocale().getLanguage(),
                            v.getLocale().getCountry(),
                            v.getName(), v.getFeatures(),
                            v.getQuality(),
                            v.isNetworkConnectionRequired(),
                            want, preferredLanguage());
                    if (score > bestScore) {
                        bestScore = score;
                        best = v;
                    }
                }
            }
            pinnedVoice = best;
            pinnedLocalVoice = best != null
                    && preferredLanguage().equals(
                            best.getLocale().getLanguage());
            if (best != null) {
                tts.setVoice(best);
                String label = best.getName() + " ("
                        + best.getLocale().toLanguageTag()
                        + ")";
                ctx.getSharedPreferences("ai_agent",
                        Context.MODE_PRIVATE).edit()
                        .putString(PREF_CHOSEN, label)
                        .apply();
            }
            applyPitchAndSpeed();
            if (!pinnedLocalVoice && !voiceDataMissingReported) {
                voiceDataMissingReported = true;
                report("No voice data for your language "
                        + "on this phone, so speech may "
                        + "sound accented. Install voice "
                        + "data for your language: Android "
                        + "Settings, Accessibility, "
                        + "Text-to-speech output, gear next "
                        + "to the engine, Install voice "
                        + "data.", true);
            }
        } catch (Exception ignored) { }
    }

    private void applyPitchAndSpeed() {
        try {
            if (tts == null) return;
            tts.setPitch(pitch(ctx));
            tts.setSpeechRate(speed(ctx));
        } catch (Exception ignored) { }
    }

    private void doSpeak(String clean, boolean localLang) {
        try {
            if (tts == null) return;
            // Re-pin before every line: never setLanguage
            // per call, that is what switched voices.
            if (pinnedVoice != null) {
                tts.setVoice(pinnedVoice);
            } else {
                selectAndPinVoice();
            }
            applyPitchAndSpeed();
            String line = clean;
            if (!line.endsWith(".") && !line.endsWith("!")
                    && !line.endsWith("?")) {
                line = line + ".";
            }
            int spoken = tts.speak(line,
                    TextToSpeech.QUEUE_ADD, null,
                    "mdroid-agent");
            if (spoken == TextToSpeech.ERROR
                    && !speakFailedReported) {
                speakFailedReported = true;
                report("The phone voice engine refused to "
                        + "speak. Check Android Settings, "
                        + "Accessibility, Text-to-speech "
                        + "output, and press Play there.",
                        true);
            }
        } catch (Exception ignored) { }
    }

    void stop() {
        try {
            synchronized (pending) {
                pending.clear();
            }
            if (tts != null) tts.stop();
            AgentSounds.setDucked(false);
        } catch (Exception ignored) { }
    }

    void shutdown() {
        try {
            if (tts != null) {
                tts.stop();
                tts.shutdown();
            }
        } catch (Exception ignored) { }
        tts = null;
        ready = false;
    }
}
