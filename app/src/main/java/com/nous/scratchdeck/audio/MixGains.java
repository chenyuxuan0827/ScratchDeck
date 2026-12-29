package com.nous.scratchdeck.audio;

/** Crossfader law for the two-deck mixer. Pure Java so it can be unit-tested on a desktop JVM. */
public final class MixGains {
    private MixGains() {}

    /**
     * Equal-power pan law: t = 0 → A only (1.0, 0.0); t = 0.5 → both at 0.707;
     * t = 1 → B only (0.0, 1.0). Keeps total loudness constant while sliding.
     */
    public static void equalPower(float t, float[] out) {
        if (t < 0f) t = 0f;
        if (t > 1f) t = 1f;
        double a = t * (Math.PI / 2.0);
        out[0] = (float) Math.cos(a);
        out[1] = (float) Math.sin(a);
    }
}
