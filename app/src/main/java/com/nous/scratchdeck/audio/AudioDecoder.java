package com.nous.scratchdeck.audio;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Decodes any audio the platform codecs understand (mp3, m4a/aac, flac, ogg/opus, wav, ...)
 * into an in-memory 16-bit stereo PCM buffer the scratch engine can play at any speed and in
 * either direction.
 */
public final class AudioDecoder {

    public static final class TooLongException extends IOException {
        public TooLongException(String m) { super(m); }
    }

    private AudioDecoder() {}

    public static PcmTrack decode(Context ctx, Uri uri, String title) throws IOException {
        long maxHeap = Runtime.getRuntime().maxMemory();
        // Generation is ~1.5x transient during array growth; decode output takes 4 bytes/frame.
        long maxFramesByHeap = (long) (maxHeap * 0.40) / 4;
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(ctx, uri, null);
            int trackIdx = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    trackIdx = i;
                    fmt = f;
                    break;
                }
            }
            if (trackIdx < 0 || fmt == null) throw new IOException("文件里没有音频轨道");
            ex.selectTrack(trackIdx);

            String mime = fmt.getString(MediaFormat.KEY_MIME);
            int srcRate = fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int srcCh = fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            int limitFrames = (int) Math.min(maxFramesByHeap, (long) srcRate * 600);

            PcmTrack result;
            if ("audio/raw".equals(mime)) {
                // PCM passthrough (WAV etc.): MediaExtractor hands us little-endian samples directly.
                int enc = fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ? fmt.getInteger(MediaFormat.KEY_PCM_ENCODING) : AudioFormat.ENCODING_PCM_16BIT;
                Accumulator acc = new Accumulator(Math.min(limitFrames, srcRate * 20) * 2L);
                ByteBuffer buf = ByteBuffer.allocate(1 << 16);
                long guard = 0;
                while (true) {
                    if (++guard > 4_000_000L) throw new IOException("解码超时");
                    buf.clear();
                    int sz = ex.readSampleData(buf, 0);
                    if (sz <= 0) break;
                    buf.position(0);
                    buf.limit(sz);
                    acc.add(buf, srcCh, enc, limitFrames, limitFrames);
                    ex.advance();
                }
                result = build(acc, srcRate, title);
            } else {
                codec = MediaCodec.createDecoderByType(mime);
                codec.configure(fmt, null, null, 0);
                codec.start();
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                Accumulator acc = new Accumulator(Math.min(limitFrames, srcRate * 20) * 2L);
                int outRate = srcRate;
                int outCh = srcCh;
                int enc = AudioFormat.ENCODING_PCM_16BIT;
                boolean inDone = false, outDone = false;
                long wallStart = SystemClock.elapsedRealtime();
                long guard = 0;
                while (!outDone) {
                    if (++guard > 60_000_000L) throw new IOException("解码超时");
                    if (SystemClock.elapsedRealtime() - wallStart > 120_000L) throw new IOException("解码超时（文件过大或已损坏）");
                    if (!inDone) {
                        int inIdx = codec.dequeueInputBuffer(15_000);
                        if (inIdx >= 0) {
                            ByteBuffer ib = codec.getInputBuffer(inIdx);
                            int sz = ib == null ? -1 : ex.readSampleData(ib, 0);
                            if (sz < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                inDone = true;
                            } else {
                                long t = ex.getSampleTime();
                                codec.queueInputBuffer(inIdx, 0, sz, Math.max(0, t), 0);
                                ex.advance();
                            }
                        }
                    }
                    int outIdx = codec.dequeueOutputBuffer(info, 15_000);
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat of = codec.getOutputFormat();
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) outRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) outCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) enc = of.getInteger(MediaFormat.KEY_PCM_ENCODING);
                        limitFrames = (int) Math.min(maxFramesByHeap, (long) outRate * 600);
                        continue;
                    }
                    if (outIdx >= 0) {
                        if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            ByteBuffer ob = codec.getOutputBuffer(outIdx);
                            if (ob != null) {
                                ob.position(info.offset);
                                ob.limit(Math.min(ob.capacity(), info.offset + info.size));
                                acc.add(ob, outCh, enc, limitFrames, limitFrames);
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                    }
                }
                result = build(acc, outRate, title);
            }
            return result;
        } catch (TooLongException e) {
            throw e;
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw new IOException("不支持的音频格式（" + e.getMessage() + "）");
        } catch (SecurityException e) {
            throw new IOException("没有读取该文件的权限");
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) {}
                try { codec.release(); } catch (Exception ignored) {}
            }
            try { ex.release(); } catch (Exception ignored) {}
        }
    }

    private static PcmTrack build(Accumulator acc, int sampleRate, String title) throws IOException {
        if (acc.frames() <= 0) throw new IOException("没有解码出音频数据");
        return new PcmTrack(acc.toArray(), sampleRate <= 0 ? 44100 : sampleRate, title);
    }

    /** Collects decoded frames as interleaved stereo shorts. */
    private static final class Accumulator {
        private short[] buf;
        private int n;   // number of shorts written (always even)

        Accumulator(long initialShorts) {
            int cap = (int) Math.max(1 << 16, Math.min(initialShorts, 1L << 28));
            buf = new short[cap];
        }

        int frames() { return n / 2; }

        void add(ByteBuffer src, int channels, int encoding, int limitFrames, int maxFrames) throws IOException {
            if (channels <= 0) channels = 2;
            final int bps;
            if (encoding == AudioFormat.ENCODING_PCM_FLOAT) bps = 4;
            else if (encoding == AudioFormat.ENCODING_PCM_8BIT) bps = 1;
            else bps = 2;
            final int frameBytes = bps * channels;
            ByteBuffer b = src.duplicate();
            b.order(ByteOrder.LITTLE_ENDIAN);
            int avail = b.remaining();
            int frames = avail / frameBytes;
            if (frames <= 0) return;
            if ((long) frames() + frames > limitFrames) {
                long secs = limitFrames / 44100L;
                throw new TooLongException("音频超过 " + secs + " 秒，内存装不下（此应用需要把整首歌解码进内存才能搓碟）");
            }
            ensure(frames * 2);
            final short[] out = buf;
            int o = n;
            if (bps == 2) {
                for (int f = 0; f < frames; f++) {
                    short l = b.getShort();
                    short r = channels >= 2 ? b.getShort() : l;
                    if (channels > 2) b.position(b.position() + (channels - 2) * 2);
                    out[o++] = l;
                    out[o++] = r;
                }
            } else if (bps == 4) {
                for (int f = 0; f < frames; f++) {
                    short l = toShort(b.getFloat());
                    short r = channels >= 2 ? toShort(b.getFloat()) : l;
                    if (channels > 2) b.position(b.position() + (channels - 2) * 4);
                    out[o++] = l;
                    out[o++] = r;
                }
            } else {
                for (int f = 0; f < frames; f++) {
                    short l = (short) (((b.get() & 0xff) - 128) << 8);
                    short r = channels >= 2 ? (short) (((b.get() & 0xff) - 128) << 8) : l;
                    if (channels > 2) b.position(b.position() + (channels - 2));
                    out[o++] = l;
                    out[o++] = r;
                }
            }
            n = o;
        }

        private static short toShort(float v) {
            if (Float.isNaN(v)) return 0;
            float x = v * 32767f;
            if (x > 32767f) x = 32767f;
            if (x < -32768f) x = -32768f;
            return (short) x;
        }

        private void ensure(int extraShorts) {
            if (n + extraShorts <= buf.length) return;
            long want = Math.max((long) buf.length + (buf.length >> 1), (long) n + extraShorts);
            if (want > Integer.MAX_VALUE - 8) want = Integer.MAX_VALUE - 8;
            short[] nb = new short[(int) want];
            System.arraycopy(buf, 0, nb, 0, n);
            buf = nb;
        }

        short[] toArray() {
            if (n == buf.length) return buf;
            short[] r = new short[n];
            System.arraycopy(buf, 0, r, 0, n);
            return r;
        }
    }
}
