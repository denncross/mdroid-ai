package com.mdroid.ai;

/** Pure animation math for the animated header logo.
 *  No Android dependencies so it can be host-tested. */
final class LogoAnimMath {
    private LogoAnimMath() { }

    /** Node radius scale: gentle idle breathing, stronger
     *  faster pulse while the agent is working. Phase is
     *  per-node so the pulse ripples across the cluster. */
    static double nodeScale(long nowMs, boolean working,
                            int nodeIndex) {
        double period = working ? 700.0 : 2400.0;
        double amp = working ? 0.22 : 0.07;
        double phase = (nowMs % (long) period) / period
                * Math.PI * 2.0 - nodeIndex * 0.55;
        return 1.0 + amp * Math.sin(phase);
    }

    /** Node brightness 0..1, follows the same ripple. */
    static double nodeGlow(long nowMs, boolean working,
                           int nodeIndex) {
        double period = working ? 700.0 : 2400.0;
        double phase = (nowMs % (long) period) / period
                * Math.PI * 2.0 - nodeIndex * 0.55;
        double base = working ? 0.72 : 0.86;
        double amp = working ? 0.28 : 0.14;
        return base + amp * Math.sin(phase);
    }

    /** Position 0..1 of the light traveling along one edge
     *  while working; -1 when idle (no traveling light). */
    static double travelPos(long nowMs, boolean working,
                            int edgeIndex) {
        if (!working) return -1.0;
        double period = 900.0;
        double t = ((nowMs + edgeIndex * 137L) % (long) period)
                / period;
        return t;
    }

    /** Done glow-ring progress 0..1, or -1 when no ring
     *  is active. Ring lasts 750 ms after work finishes. */
    static double ringProgress(long nowMs, long ringStartMs) {
        if (ringStartMs <= 0) return -1.0;
        long dt = nowMs - ringStartMs;
        if (dt < 0 || dt > 750) return -1.0;
        return dt / 750.0;
    }

    /** Frame delay: ~30 fps working, ~15 fps idle. */
    static long frameDelayMs(boolean working, boolean ring) {
        return (working || ring) ? 33L : 66L;
    }
}
