package com.nous.scratchdeck.audio;

/**
 * Decoded audio held in memory as interleaved 16-bit stereo PCM.
 * Pure Java so the audio core can be tested on a desktop JVM.
 */
public final class PcmTrack {
    public final short[] pcm;
    public final int sampleRate;
    public final int frames;
    public final String title;
    /** Normalized peak amplitude per bucket, for waveform drawing. */
    public final float[] peaks;

    public PcmTrack(short[] pcm, int sampleRate, String title) {
        if (pcm == null) throw new IllegalArgumentException("pcm == null");
        if (sampleRate <= 0) throw new IllegalArgumentException("bad sampleRate");
        if (pcm.length % 2 != 0) {
            short[] even = new short[pcm.length - 1];
            System.arraycopy(pcm, 0, even, 0, even.length);
            pcm = even;
        }
        this.pcm = pcm;
        this.sampleRate = sampleRate;
        this.frames = pcm.length / 2;
        this.title = title == null ? "" : title;
        this.peaks = computePeaks(pcm, frames, 512);
        sanitize(pcm);
    }

    public long durationMs() {
        return frames * 1000L / sampleRate;
    }

    /**
     * Linear-interpolation resample to a new rate. Used so both decks of the mixer always run
     * at the same 44.1 kHz clock regardless of the source file's rate.
     */
    public PcmTrack resampledTo(int targetRate) {
        if (targetRate <= 0 || targetRate == sampleRate || frames < 2) return this;
        long outFrames = Math.max(1L, Math.round((double) frames * targetRate / sampleRate));
        short[] out = new short[(int) outFrames * 2];
        double ratio = (double) sampleRate / targetRate;
        double maxIdx = frames - 1.0;
        for (int i = 0; i < outFrames; i++) {
            double src = i * ratio;
            if (src > maxIdx) src = maxIdx;
            int idx = (int) src;
            double f = src - idx;
            int b = idx * 2;
            int nb = Math.min(b + 2, pcm.length - 2);
            out[i * 2] = (short) (pcm[b] + (pcm[nb] - pcm[b]) * f);
            out[i * 2 + 1] = (short) (pcm[b + 1] + (pcm[nb + 1] - pcm[b + 1]) * f);
        }
        return new PcmTrack(out, targetRate, title);
    }

    public static float[] computePeaks(short[] pcm, int frames, int buckets) {
        float[] peaks = new float[buckets];
        if (frames <= 0) return peaks;
        for (int b = 0; b < buckets; b++) {
            int start = (int) ((long) b * frames / buckets);
            int end = (int) ((long) (b + 1) * frames / buckets);
            if (end <= start) end = start + 1;
            if (end > frames) end = frames;
            int step = Math.max(1, (end - start) / 64);
            int peak = 0;
            for (int i = start; i < end; i += step) {
                int l = Math.abs(pcm[i * 2]);
                int r = Math.abs(pcm[i * 2 + 1]);
                int m = l > r ? l : r;
                if (m > peak) peak = m;
            }
            // Perceptual curve so quiet passages stay visible.
            peaks[b] = (float) Math.pow(peak / 32768.0, 0.6);
        }
        return peaks;
    }

    /** Replace NaN / out-of-range samples that some software decoders emit before silence. */
    private static void sanitize(short[] pcm) {
        for (int i = 0; i < pcm.length; i++) {
            if (pcm[i] == Short.MIN_VALUE) pcm[i] = 0;
        }
    }
}
