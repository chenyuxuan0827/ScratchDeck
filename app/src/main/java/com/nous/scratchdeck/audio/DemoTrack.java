package com.nous.scratchdeck.audio;

/**
 * Synthesises a short, royalty-free funk loop so the deck has something to scratch on a fresh
 * install. Pure Java (no android.*), rendered once on a background thread.
 */
public final class DemoTrack {
    public static final String TITLE = "Scratch Groove (内置演示)";

    private static final int SR = 44100;
    private static final double BPM = 112.0;
    private static final int BARS = 8;
    private static final int STEPS_PER_BAR = 16;

    private DemoTrack() {}

    public static PcmTrack create() {
        final double stepSec = 60.0 / BPM / 4.0;
        final int frames = (int) Math.round(BARS * STEPS_PER_BAR * stepSec * SR);
        final float[] L = new float[frames];
        final float[] R = new float[frames];

        for (int bar = 0; bar < BARS; bar++) {
            int base = bar * STEPS_PER_BAR;
            boolean even = (bar % 2 == 0);

            // ---- kick ----
            kick(L, R, step(base + 0, stepSec), 0.92f);
            kick(L, R, step(base + 8, stepSec), 0.88f);
            if (even) {
                kick(L, R, step(base + 11, stepSec), 0.78f);
            } else {
                kick(L, R, step(base + 6, stepSec), 0.72f);
                kick(L, R, step(base + 14, stepSec), 0.70f);
            }

            // ---- snare ----
            snare(L, R, step(base + 4, stepSec), 0.62f, bar * 31);
            snare(L, R, step(base + 12, stepSec), 0.66f, bar * 31 + 7);
            if (!even) snare(L, R, step(base + 15, stepSec), 0.20f, bar * 31 + 13);

            // ---- hats ----
            for (int s = 0; s < STEPS_PER_BAR; s += 2) {
                boolean open = (s == 6 || s == 14) && even;
                hat(L, R, step(base + s, stepSec), open ? 0.30f : 0.22f, open, 0.25f, bar * 97 + s);
            }
            hat(L, R, step(base + 3, stepSec), 0.10f, false, 0.35f, bar * 97 + 3);
            hat(L, R, step(base + 10, stepSec), 0.12f, false, 0.35f, bar * 97 + 10);
            hat(L, R, step(base + 13, stepSec), 0.10f, false, 0.35f, bar * 97 + 13);

            // ---- bass (E dorian-ish funk line, one bar pattern) ----
            // step, midi note, length in steps
            final double E2 = 82.41, G2 = 98.00, A2 = 110.00, B2 = 123.47, D3 = 146.83;
            bass(L, R, step(base + 0, stepSec), (int) (2.4 * stepSec * SR), E2, 0.62f);
            bass(L, R, step(base + 3, stepSec), (int) (0.8 * stepSec * SR), E2, 0.45f);
            bass(L, R, step(base + 6, stepSec), (int) (1.6 * stepSec * SR), G2, 0.58f);
            bass(L, R, step(base + 8, stepSec), (int) (0.9 * stepSec * SR), E2, 0.55f);
            bass(L, R, step(base + 10, stepSec), (int) (1.5 * stepSec * SR), A2, 0.58f);
            bass(L, R, step(base + 12, stepSec), (int) (0.9 * stepSec * SR), B2, 0.52f);
            bass(L, R, step(base + 13, stepSec), (int) (0.8 * stepSec * SR), D3, 0.46f);
            bass(L, R, step(base + 14, stepSec), (int) (0.9 * stepSec * SR), A2, 0.50f);
            bass(L, R, step(base + 15, stepSec), (int) (0.8 * stepSec * SR), G2, 0.48f);

            // ---- chord stabs on the off-beats ----
            if (even) {
                stab(L, R, step(base + 6, stepSec), 0.55f);
                stab(L, R, step(base + 14, stepSec), 0.48f);
            } else {
                stab(L, R, step(base + 3, stepSec), 0.30f);
            }
        }

        // ---- lead motif over the last 4 bars ----
        final double E4 = 329.63, G4 = 392.00, A4 = 440.00, B4 = 493.88, D5 = 587.33, E5 = 659.25;
        double[][] motif = {
            {0, E4, 2}, {2, G4, 1}, {3, A4, 2}, {6, G4, 1}, {7, E4, 2}, {10, D5, 2}, {12, B4, 1}, {13, A4, 2}, {15, G4, 1},
            {0, E4, 2}, {2, G4, 1}, {3, A4, 2}, {6, B4, 2}, {8, D5, 2}, {10, E5, 3}, {14, D5, 2},
        };
        for (int m = 0; m < 4; m++) {
            int bar = 4 + m;
            int base = bar * STEPS_PER_BAR;
            double[][] phrase = (m < 2) ? new double[][]{motif[0]} : (m == 2 ? new double[][]{motif[1]} : new double[][]{motif[0]});
            for (double[] note : phrase) {
                lead(L, R, step(base + (int) note[0], stepSec), (int) (note[2] * stepSec * SR), note[1], 0.21f);
            }
        }

        // ---- mix / master ----
        float peak = 0.0001f;
        for (int i = 0; i < frames; i++) {
            L[i] = softClip(L[i] * 0.92f);
            R[i] = softClip(R[i] * 0.92f);
            peak = Math.max(peak, Math.max(Math.abs(L[i]), Math.abs(R[i])));
        }
        float norm = 0.90f / peak;
        short[] pcm = new short[frames * 2];
        for (int i = 0; i < frames; i++) {
            pcm[i * 2] = (short) (L[i] * norm * 32767f);
            pcm[i * 2 + 1] = (short) (R[i] * norm * 32767f);
        }
        return new PcmTrack(pcm, SR, TITLE);
    }

    private static int step(int stepIndex, double stepSec) {
        return (int) Math.round(stepIndex * stepSec * SR);
    }

    private static float softClip(float x) {
        if (x > 1f) return 1f - (float) Math.exp(-(x - 1f) * 2f) * 0.5f;
        if (x < -1f) return -1f + (float) Math.exp((x + 1f) * 2f) * 0.5f;
        return x;
    }

    private static void kick(float[] L, float[] R, int start, float amp) {
        int len = (int) (0.40 * SR);
        double phase = 0;
        for (int i = 0; i < len && start + i < L.length; i++) {
            double t = i / (double) SR;
            double f = 46.0 + 122.0 * Math.exp(-t / 0.032);
            phase += 2.0 * Math.PI * f / SR;
            double env = Math.exp(-t / 0.115) * Math.min(1.0, t / 0.0015);
            double click = Math.exp(-t / 0.0035) * 0.30;
            float s = (float) ((Math.sin(phase) * env + click * Math.sin(2 * Math.PI * 1900 * t)) * amp);
            L[start + i] += s;
            R[start + i] += s;
        }
    }

    private static void snare(float[] L, float[] R, int start, float amp, long seed) {
        int len = (int) (0.24 * SR);
        java.util.Random rnd = new java.util.Random(seed);
        double prevN = 0, prevOut = 0;
        for (int i = 0; i < len && start + i < L.length; i++) {
            double t = i / (double) SR;
            double n = rnd.nextDouble() * 2 - 1;
            // one-pole high-pass for a snappy body
            double hp = 0.90 * (prevOut + n - prevN);
            prevN = n;
            prevOut = hp;
            double env = Math.exp(-t / 0.070);
            double body = Math.sin(2 * Math.PI * 186 * t) * Math.exp(-t / 0.045) * 0.55;
            float s = (float) ((hp * env * 0.55 + body) * amp);
            L[start + i] += s * 0.96f;
            R[start + i] += s * 1.04f;
        }
    }

    private static void hat(float[] L, float[] R, int start, float amp, boolean open, float pan, long seed) {
        int len = (int) ((open ? 0.22 : 0.055) * SR);
        java.util.Random rnd = new java.util.Random(seed * 7919L + 17);
        double n1 = 0, n2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < len && start + i < L.length; i++) {
            double t = i / (double) SR;
            double n = rnd.nextDouble() * 2 - 1;
            // two cascaded high-passes -> metallic "tsss"
            double y = 0.82 * (y1 + n - n1); n1 = n; y1 = y;
            double z = 0.82 * (y2 + y - n2); n2 = y; y2 = z;
            double env = Math.exp(-t / (open ? 0.085 : 0.016)) * Math.min(1.0, t / 0.0008);
            float s = (float) (z * env * amp * 0.55);
            L[start + i] += s * (1f - pan);
            R[start + i] += s * (1f + pan);
        }
    }

    private static void bass(float[] L, float[] R, int start, int len, double freq, float amp) {
        double phase = 0, lp = 0;
        int attack = (int) (0.004 * SR);
        int release = (int) (0.030 * SR);
        for (int i = 0; i < len && start + i < L.length; i++) {
            phase += 2.0 * Math.PI * freq / SR;
            double env = Math.min(1.0, i / (double) attack);
            if (i > len - release) env *= (len - i) / (double) release;
            env *= 0.72 + 0.28 * Math.exp(-i / (0.10 * SR));
            double s = Math.sin(phase) + 0.52 * Math.sin(2 * phase) + 0.33 * Math.sin(3 * phase)
                    + 0.20 * Math.sin(4 * phase) + 0.12 * Math.sin(5 * phase);
            lp += (s - lp) * 0.20;
            float v = (float) (lp * env * amp);
            L[start + i] += v;
            R[start + i] += v;
        }
    }

    private static void stab(float[] L, float[] R, int start, float amp) {
        final double[] chord = {164.81, 196.00, 246.94, 293.66, 369.99}; // Em9-ish color
        int len = (int) (0.30 * SR);
        double[] phaseL = new double[chord.length];
        double[] phaseR = new double[chord.length];
        double lpL = 0, lpR = 0;
        for (int i = 0; i < len && start + i < L.length; i++) {
            double t = i / (double) SR;
            double env = Math.exp(-t / 0.085) * Math.min(1.0, t / 0.002);
            double sl = 0, sr = 0;
            for (int c = 0; c < chord.length; c++) {
                double f = chord[c];
                phaseL[c] += 2.0 * Math.PI * f * 0.997 / SR;
                phaseR[c] += 2.0 * Math.PI * f * 1.003 / SR;
                // band-limited-ish saw via a few harmonics
                for (int h = 1; h <= 4; h++) {
                    sl += Math.sin(h * phaseL[c]) / h;
                    sr += Math.sin(h * phaseR[c]) / h;
                }
            }
            sl /= chord.length * 1.8;
            sr /= chord.length * 1.8;
            lpL += (sl - lpL) * 0.38;
            lpR += (sr - lpR) * 0.38;
            L[start + i] += (float) (lpL * env * amp);
            R[start + i] += (float) (lpR * env * amp);
        }
    }

    private static void lead(float[] L, float[] R, int start, int len, double freq, float amp) {
        int lenAll = Math.min(len + (int) (0.05 * SR), (int) (0.6 * SR));
        double phase = 0, phase2 = 0;
        for (int i = 0; i < lenAll && start + i < L.length; i++) {
            double t = i / (double) SR;
            phase += 2.0 * Math.PI * freq / SR;
            phase2 += 2.0 * Math.PI * freq * 2.0 / SR;
            double env = Math.exp(-t / 0.16) * Math.min(1.0, t / 0.004);
            double s = (Math.sin(phase) + 0.28 * Math.sin(phase2) + 0.18 * Math.sin(2 * phase))
                    * env * amp;
            // a touch of stereo echo for width
            float sl = (float) s;
            float sr = (float) s;
            L[start + i] += sl * 0.95f;
            R[start + i] += sr * 1.05f;
        }
    }
}
