package com.nous.scratchdeck.audio;

/**
 * Turntable audio core: a virtual playhead that can move forward, backward and stand still,
 * driven either by the motor (normal playback at a pitch factor) or by a finger on the platter
 * (scratching), plus brake and back-spin effects.
 *
 * The engine is pure Java and thread safe; the Android side only feeds it decoded PCM and
 * drains rendered blocks into an AudioTrack.
 */
public final class ScratchEngine {
    public static final int CHANNELS = 2;

    /** Fastest scratch in either direction, as a multiple of normal speed. */
    public static final double MAX_SCRATCH_SPEED = 12.0;
    public static final double MIN_PITCH = 0.75;
    public static final double MAX_PITCH = 1.25;
    public static final double BRAKE_SECONDS = 0.45;
    public static final double BACKSPIN_SECONDS = 0.80;

    private static final int EFFECT_NONE = 0;
    private static final int EFFECT_BRAKE = 1;
    private static final int EFFECT_BACKSPIN = 2;

    private static final double TAU_SCRATCH = 0.0028;   // speed smoothing while touching
    private static final double TAU_MOTOR = 0.010;      // speed smoothing for play/pause/effects
    private static final double TAU_GAIN = 0.003;       // tiny fade at start/stop to avoid clicks

    private short[] pcm = new short[0];
    private int sampleRate = 44100;
    private int frames = 0;

    // ---- transport / playhead state ----
    private double pos = 0.0;          // playhead in frames, in [0, frames)
    private double speed = 0.0;        // applied playback rate (signed, smoothed)
    private double pitch = 1.0;        // motor speed factor
    private boolean playing = false;
    private boolean loop = false;
    private boolean ended = false;
    private double volume = 1.0;

    // ---- scratch state ----
    private boolean touching = false;
    private double scratchSpeed = 0.0;
    private double grabPos = 0.0;
    private boolean resumeAfterScratch = false;
    /** True when a paused grab is released: the platter stops crisply instead of coasting. */
    private boolean crispStop = false;

    // ---- effect state ----
    private int effect = EFFECT_NONE;
    private double effectT = 0.0;

    // output envelope, gated by speed so a held-still record is silent instead of DC
    private double gain = 0.0;

    public synchronized void setPcm(short[] pcm, int sampleRate) {
        if (pcm == null || pcm.length < 4 || sampleRate <= 0) {
            this.pcm = new short[0];
            this.frames = 0;
            this.sampleRate = 44100;
        } else {
            int n = pcm.length & ~1;
            this.pcm = (n == pcm.length) ? pcm : java.util.Arrays.copyOf(pcm, n);
            this.sampleRate = sampleRate;
            this.frames = n / 2;
        }
        pos = 0;
        speed = 0;
        gain = 0;
        playing = false;
        touching = false;
        scratchSpeed = 0;
        effect = EFFECT_NONE;
        ended = false;
    }

    public synchronized void clear() {
        setPcm(null, 44100);
    }

    public synchronized int getSampleRate() { return sampleRate; }
    public synchronized int getFrames() { return frames; }
    public synchronized boolean hasTrack() { return frames > 0; }
    public synchronized double getPositionFrames() { return pos; }
    public synchronized double getPositionFraction() { return frames > 0 ? pos / frames : 0.0; }
    public synchronized long getPositionMs() { return (long) (pos * 1000.0 / sampleRate); }
    public synchronized long getDurationMs() { return frames * 1000L / sampleRate; }
    public synchronized boolean isPlaying() { return playing; }
    public synchronized boolean isTouching() { return touching; }
    public synchronized boolean isEnded() { return ended; }
    public synchronized double getSpeed() { return speed; }
    public synchronized int getEffect() { return effect; }
    public synchronized boolean isEffectActive() { return effect != EFFECT_NONE; }

    /** True when this deck produces nothing but silence right now (mixer can skip rendering). */
    public synchronized boolean isIdle() {
        return !playing && !touching && effect == EFFECT_NONE
                && Math.abs(speed) < 0.001 && Math.abs(gain) < 0.002;
    }

    /** Returns true once when the playhead just reached the end of the track. */
    public synchronized boolean consumeEnded() {
        boolean e = ended;
        ended = false;
        return e;
    }

    public synchronized void setPitch(double p) {
        if (Double.isNaN(p)) return;
        pitch = Math.max(MIN_PITCH, Math.min(MAX_PITCH, p));
    }

    public synchronized double getPitch() { return pitch; }

    public synchronized void setLoop(boolean on) { loop = on; }

    public synchronized void setVolume(double v) {
        if (Double.isNaN(v)) return;
        volume = Math.max(0.0, Math.min(1.5, v));
    }

    public synchronized void play() {
        if (frames <= 0) return;
        if (pos >= frames - 1) pos = 0;
        ended = false;
        effect = EFFECT_NONE;
        touching = false;
        crispStop = false;
        scratchSpeed = 0;
        playing = true;
    }

    public synchronized void pause() {
        playing = false;
        effect = EFFECT_NONE;
        if (touching) {
            touching = false;
            crispStop = false;
            scratchSpeed = 0.0;
        }
    }

    public synchronized void togglePlay() {
        if (playing) pause(); else play();
    }

    public synchronized void seekFrames(double frame) {
        if (frames <= 0) return;
        if (frame < 0) frame = 0;
        if (frame > frames - 1) frame = frames - 1;
        pos = frame;
        ended = false;
    }

    public synchronized void seekFraction(double fraction) {
        if (frames <= 0) return;
        seekFrames(fraction * frames);
    }

    // ------------------------------------------------------------------ scratching

    /** Finger down on the platter. Captures the playhead so the record follows the finger. */
    public synchronized void beginScratch() {
        if (frames <= 0) return;
        touching = true;
        effect = EFFECT_NONE;
        crispStop = false;
        scratchSpeed = 0.0;
        resumeAfterScratch = playing;
        grabPos = pos;
    }

    /** Called while the finger is moving: playback rate in multiples of normal speed. */
    public synchronized void setScratchSpeed(double rate) {
        if (Double.isNaN(rate)) rate = 0.0;
        scratchSpeed = Math.max(-MAX_SCRATCH_SPEED, Math.min(MAX_SCRATCH_SPEED, rate));
    }

    /**
     * Gentle drift correction towards the position implied by the finger's angle.
     * The engine already integrates the finger velocity, so this only trims accumulated error
     * (a few percent per touch event) instead of hard-seeking, which would click.
     */
    public synchronized void scratchServo(double targetFrames) {
        if (!touching || frames <= 0) return;
        double d = targetFrames - pos;
        while (d > frames / 2.0) d -= frames;
        while (d < -frames / 2.0) d += frames;
        pos = wrap(pos + d * 0.08);
    }

    /** Finger lifted. Resumes normal playback if the record was spinning when grabbed. */
    public synchronized void endScratch() {
        if (!touching) return;
        touching = false;
        scratchSpeed = 0.0;
        if (resumeAfterScratch) {
            playing = true;
            ended = false;
        } else {
            crispStop = true;   // released while paused: stop like a hand on the record, no coast
        }
    }

    public synchronized boolean startedPlayingOnGrab() { return resumeAfterScratch; }

    // ------------------------------------------------------------------ effects

    /** Slows the record to a halt and leaves the deck paused (classic vinyl brake). */
    public synchronized void brake() {
        if (frames <= 0) return;
        if (!playing && effect == EFFECT_NONE) return;
        touching = false;
        scratchSpeed = 0.0;
        effect = EFFECT_BRAKE;
        effectT = 0.0;
    }

    /** yanks the record backwards then drops it back into forward play. */
    public synchronized void backspin() {
        if (frames <= 0 || !playing) return;
        touching = false;
        scratchSpeed = 0.0;
        effect = EFFECT_BACKSPIN;
        effectT = 0.0;
    }

    // ------------------------------------------------------------------ rendering

    /**
     * Renders {@code outFrames} stereo frames into {@code out} (interleaved L,R shorts,
     * length >= outFrames * 2) and advances the playhead.
     */
    public synchronized void render(short[] out, int outFrames) {
        final int sr = sampleRate;
        final double blockDt = outFrames / (double) sr;
        final double target = resolveTarget(blockDt);
        final double tau = (touching || crispStop) ? TAU_SCRATCH : TAU_MOTOR;
        final double a = 1.0 - Math.exp(-1.0 / (tau * sr));
        final double gainA = 1.0 - Math.exp(-1.0 / (TAU_GAIN * sr));
        final boolean active = playing || touching || effect != EFFECT_NONE;
        final double vol = volume;

        double sp = speed;
        double g = gain;
        double p = pos;
        final int n = frames;
        final double last = n - 1.0;
        final short[] buf = pcm;

        for (int i = 0; i < outFrames; i++) {
            sp += (target - sp) * a;
            double gt = (active && Math.abs(sp) > 0.02) ? 1.0 : 0.0;
            g += (gt - g) * gainA;

            int o = i * 2;
            if (n > 1 && p >= 0.0 && p < last) {
                int idx = (int) p;
                double frac = p - idx;
                int b = idx * 2;
                double l = buf[b] + (buf[b + 2] - buf[b]) * frac;
                double r = buf[b + 1] + (buf[b + 3] - buf[b + 1]) * frac;
                double k = g * vol;
                l *= k;
                r *= k;
                if (l > 32767.0) l = 32767.0; else if (l < -32768.0) l = -32768.0;
                if (r > 32767.0) r = 32767.0; else if (r < -32768.0) r = -32768.0;
                out[o] = (short) l;
                out[o + 1] = (short) r;
            } else {
                out[o] = 0;
                out[o + 1] = 0;
            }

            p += sp;

            if (p < 0.0) {
                if (touching || effect == EFFECT_BACKSPIN) {
                    p += n;                       // spin past the label: wraps around like a loop
                    if (p < 0.0) p = 0.0;
                } else {
                    p = 0.0;
                    sp = 0.0;
                }
            } else if (p > last) {
                if (n > 1 && (loop || touching || effect == EFFECT_BACKSPIN) && (playing || touching || effect != EFFECT_NONE)) {
                    p -= n;
                    if (p < 0.0) p = 0.0;
                } else {
                    p = last;
                    sp = 0.0;
                    if (playing) {
                        playing = false;
                        ended = true;
                        effect = EFFECT_NONE;
                    }
                }
            }
        }

        speed = sp;
        gain = g;
        pos = p;
        if (crispStop && Math.abs(speed) < 0.01) crispStop = false;
        if (effect == EFFECT_NONE && !playing && !touching && Math.abs(speed) < 1e-4) speed = 0.0;
    }

    private double resolveTarget(double dt) {
        if (touching) return scratchSpeed;
        if (effect == EFFECT_BRAKE) {
            effectT += dt;
            double u = effectT / BRAKE_SECONDS;
            if (u >= 1.0) {
                effect = EFFECT_NONE;
                playing = false;
                return 0.0;
            }
            double k = 1.0 - u;
            return pitch * k * k;
        }
        if (effect == EFFECT_BACKSPIN) {
            effectT += dt;
            double u = effectT / BACKSPIN_SECONDS;
            if (u >= 1.0) {
                effect = EFFECT_NONE;
                playing = true;
                return pitch;
            }
            if (u < 0.30) {
                return pitch * (1.0 - 7.0 * (u / 0.30));            // 1x -> -6x
            }
            return pitch * (-6.0 + 7.0 * ((u - 0.30) / 0.70));     // -6x -> 1x
        }
        return playing ? pitch : 0.0;
    }

    private double wrap(double p) {
        if (frames <= 0) return 0.0;
        double f = frames;
        p = p % f;
        if (p < 0) p += f;
        return p;
    }

    public synchronized double getGrabPos() { return grabPos; }
}
