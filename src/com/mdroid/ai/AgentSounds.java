package com.mdroid.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

/**
 * Subtle generated Phone Agent sound effects (v0.7).
 *
 * Clean low/mid sine tones with a soft fade envelope, low
 * volume. No music loop, no audio files, and deliberately
 * no white-noise whoosh/hiss. Toggle: "Agent sound" on the
 * Phone Agent screen, persisted, default ON.
 *
 * Sounds never block or crash the agent loop: every call is
 * fire-and-forget on a short thread inside try/catch and the
 * AudioTrack is released after playback.
 */
final class AgentSounds {
    private AgentSounds() { }

    private static final String PREF = "phone_agent_sound";
    private static volatile boolean enabled = true;
    private static volatile long lastTapMs;
    private static volatile long lastTypingMs;
    // v0.9: while the agent is speaking, tones duck to
    // near-silence so they never cover the voice.
    private static volatile boolean ducked;

    static void setDucked(boolean on) {
        ducked = on;
    }

    static void init(Context ctx) {
        try {
            SharedPreferences p = ctx.getSharedPreferences(
                    "ai_agent", Context.MODE_PRIVATE);
            enabled = p.getBoolean(PREF, true);
        } catch (Exception ignored) { }
    }

    static boolean isEnabled(Context ctx) {
        init(ctx);
        return enabled;
    }

    static void setEnabled(Context ctx, boolean on) {
        enabled = on;
        try {
            ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE).edit()
                    .putBoolean(PREF, on).apply();
        } catch (Exception ignored) { }
    }

    static void start() {
        play(new double[]{660, 880}, 110, 0.10);
    }

    static void tap() {
        long now = System.currentTimeMillis();
        if (now - lastTapMs < 150) return;
        lastTapMs = now;
        play(new double[]{880}, 60, 0.08);
    }

    static void typing() {
        long now = System.currentTimeMillis();
        if (now - lastTypingMs < 400) return;
        lastTypingMs = now;
        // Three soft ticks, like quick typing.
        play(new double[]{720, 760, 720}, 38, 0.05);
    }

    /** Short clean blip when a Full Agent tool starts. */
    static void tool() {
        long now = System.currentTimeMillis();
        if (now - lastTapMs < 400) return;
        lastTapMs = now;
        play(new double[]{740}, 55, 0.06);
    }

    static void scroll() {
        sweep(420, 300, 150, 0.06);
    }

    static void approval() {
        play(new double[]{990, 1320}, 130, 0.10);
    }

    static void done() {
        play(new double[]{660, 880, 990}, 130, 0.10);
    }

    static void stop() {
        play(new double[]{240}, 160, 0.09);
    }

    static void error() {
        play(new double[]{220, 196}, 150, 0.09);
    }

    private static void play(final double[] freqs,
            final int noteMs, final double volume) {
        if (!enabled) return;
        new Thread(() -> {
            try {
                int rate = 22050;
                int per = rate * noteMs / 1000;
                short[] pcm = new short[per * freqs.length];
                for (int n = 0; n < freqs.length; n++) {
                    for (int i = 0; i < per; i++) {
                        double t = (double) i / rate;
                        double env = Math.sin(Math.PI * i / per);
                        double sample = Math.sin(2 * Math.PI
                                * freqs[n] * t) * env * volume
                                * (ducked ? 0.15 : 1.0);
                        pcm[n * per + i] = (short) (sample
                                * Short.MAX_VALUE);
                    }
                }
                write(pcm, rate);
            } catch (Exception ignored) { }
        }, "agent-sound").start();
    }

    private static void sweep(final double from,
            final double to, final int ms,
            final double volume) {
        if (!enabled) return;
        new Thread(() -> {
            try {
                int rate = 22050;
                int count = rate * ms / 1000;
                short[] pcm = new short[count];
                double phase = 0;
                for (int i = 0; i < count; i++) {
                    double f = from + (to - from) * i / count;
                    phase += 2 * Math.PI * f / rate;
                    double env = Math.sin(Math.PI * i / count);
                    pcm[i] = (short) (Math.sin(phase) * env
                            * volume * Short.MAX_VALUE);
                }
                write(pcm, rate);
            } catch (Exception ignored) { }
        }, "agent-sound").start();
    }

    private static void write(short[] pcm, int rate) {
        AudioTrack track = null;
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes
                            .Builder()
                            .setUsage(AudioAttributes
                                    .USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes
                                    .CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(rate)
                            .setEncoding(AudioFormat
                                    .ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat
                                    .CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(pcm.length * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();
            track.write(pcm, 0, pcm.length);
            track.play();
            Thread.sleep(pcm.length * 1000L / rate + 80);
        } catch (Exception ignored) {
        } finally {
            if (track != null) {
                try { track.stop(); } catch (Exception ignored) { }
                try { track.release(); }
                catch (Exception ignored) { }
            }
        }
    }
}
