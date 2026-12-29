package com.nous.scratchdeck.audio;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

/**
 * Single AudioTrack fed by both decks: renders deck A and deck B at 44.1 kHz, applies the
 * equal-power crossfader (gain changes are ramped inside each 256-frame block so cuts don't
 * click) and sums them into one stream.
 */
public final class MixOutput {
    public interface Listener {
        void onDeckEnded(int deck);
    }

    public static final int SAMPLE_RATE = 44100;
    private static final int BLOCK = 256;
    private static final int SILENCE_FRAMES = 512;

    private final ScratchEngine[] engines = new ScratchEngine[2];
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();

    private volatile Listener listener;
    private volatile float xfade = 0.5f;
    private volatile float deckVol0 = 1f, deckVol1 = 1f;
    private float curA, curB;

    private AudioTrack track;
    private Thread thread;
    private volatile boolean running;
    private volatile String lastError;

    public MixOutput(ScratchEngine a, ScratchEngine b) {
        engines[0] = a;
        engines[1] = b;
        float[] g = new float[2];
        MixGains.equalPower(xfade, g);
        curA = g[0];
        curB = g[1];
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public String getLastError() {
        return lastError;
    }

    public void setPcm(int deck, short[] pcm, int sampleRate) {
        engines[deck].setPcm(pcm, sampleRate);
    }

    /** 0 = deck A only, 0.5 = both (equal power), 1 = deck B only. */
    public void setCrossfader(float t) {
        if (t < 0f) t = 0f;
        if (t > 1f) t = 1f;
        xfade = t;
    }

    public float getCrossfader() {
        return xfade;
    }

    /** Current (smoothed) gains, for UI/debug. */
    public float[] getCurrentGains() {
        float[] g = new float[2];
        MixGains.equalPower(xfade, g);
        g[0] *= deckVol0;
        g[1] *= deckVol1;
        return g;
    }

    /** Starts the mixer thread; the AudioTrack lives until {@link #release()}. */
    public boolean start() {
        synchronized (lock) {
            if (track != null) return true;
            int min = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) min = 8192;
            int bufBytes = Math.max(min, BLOCK * 4 * 2);
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build();
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            AudioTrack t;
            try {
                AudioTrack.Builder b = new AudioTrack.Builder()
                        .setAudioAttributes(attrs)
                        .setAudioFormat(fmt)
                        .setBufferSizeInBytes(bufBytes)
                        .setTransferMode(AudioTrack.MODE_STREAM);
                if (Build.VERSION.SDK_INT >= 26) {
                    b.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY);
                }
                t = b.build();
            } catch (Throwable e) {
                lastError = "无法创建音频输出：" + e.getMessage();
                return false;
            }
            if (t.getState() != AudioTrack.STATE_INITIALIZED) {
                try { t.release(); } catch (Exception ignored) {}
                lastError = "音频输出初始化失败";
                return false;
            }
            lastError = null;
            track = t;
            running = true;
            thread = new Thread(() -> mixLoop(t), "scratch-mix");
            thread.start();
            return true;
        }
    }

    public void release() {
        synchronized (lock) {
            running = false;
            Thread th = thread;
            thread = null;
            if (th != null) {
                th.interrupt();
                try { th.join(800); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            }
            AudioTrack t = track;
            track = null;
            if (t != null) {
                try { t.pause(); } catch (Throwable ignored) {}
                try { t.flush(); } catch (Throwable ignored) {}
                try { t.release(); } catch (Throwable ignored) {}
            }
            engines[0].clear();
            engines[1].clear();
        }
    }

    private void mixLoop(AudioTrack t) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        } catch (Throwable ignored) {}
        final short[] a = new short[BLOCK * 2];
        final short[] b = new short[BLOCK * 2];
        final short[] out = new short[BLOCK * 2];
        final short[] silence = new short[SILENCE_FRAMES * 2];
        final float[] gains = new float[2];
        try {
            t.play();
        } catch (Throwable e) {
            lastError = "播放失败：" + e.getMessage();
            return;
        }
        while (running) {
            final ScratchEngine ea = engines[0], eb = engines[1];
            if (ea.isIdle() && eb.isIdle()) {
                drainEnded();
                if (t.write(silence, 0, silence.length, AudioTrack.WRITE_BLOCKING) < 0) break;
                continue;
            }
            MixGains.equalPower(xfade, gains);
            final float targetA = gains[0] * deckVol0;
            final float targetB = gains[1] * deckVol1;
            final float gA = curA, gB = curB;

            ea.render(a, BLOCK);
            eb.render(b, BLOCK);

            final float stepA = (targetA - gA) / BLOCK;
            final float stepB = (targetB - gB) / BLOCK;
            float ka = gA, kb = gB;
            for (int i = 0; i < BLOCK; i++) {
                ka += stepA;
                kb += stepB;
                int o = i * 2;
                float l = a[o] * ka + b[o] * kb;
                float r = a[o + 1] * ka + b[o + 1] * kb;
                if (l > 32767f) l = 32767f; else if (l < -32768f) l = -32768f;
                if (r > 32767f) r = 32767f; else if (r < -32768f) r = -32768f;
                out[o] = (short) l;
                out[o + 1] = (short) r;
            }
            curA = targetA;
            curB = targetB;
            if (t.write(out, 0, out.length, AudioTrack.WRITE_BLOCKING) < 0) break;
            drainEnded();
        }
    }

    private void drainEnded() {
        for (int d = 0; d < 2; d++) {
            if (engines[d].consumeEnded()) {
                final Listener l = listener;
                final int deck = d;
                if (l != null) mainHandler.post(() -> l.onDeckEnded(deck));
            }
        }
    }
}
