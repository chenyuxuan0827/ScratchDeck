import com.nous.scratchdeck.audio.*;

import java.io.FileOutputStream;
import java.io.IOException;

/** Desktop JVM test harness for the pure-Java audio core. */
public class CoreTest {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok, String detail) {
        if (ok) { passed++; System.out.println("  PASS  " + name + "  " + detail); }
        else { failed++; System.out.println("  FAIL  " + name + "  " + detail); }
    }

    static short[] sineTrack(int frames, int sr) {
        short[] pcm = new short[frames * 2];
        for (int i = 0; i < frames; i++) {
            double v = Math.sin(2 * Math.PI * 440.0 * i / sr) * 20000;
            pcm[i * 2] = (short) v;
            pcm[i * 2 + 1] = (short) (v * 0.8);
        }
        return pcm;
    }

    static double rms(short[] buf, int from, int to) {
        double s = 0;
        for (int i = from; i < to; i++) s += (double) buf[i] * buf[i];
        return Math.sqrt(s / Math.max(1, to - from));
    }

    static double renderFor(ScratchEngine e, double seconds, int sr, short[] lastOut) {
        int block = 256;
        short[] buf = new short[block * 2];
        int total = (int) (seconds * sr / block);
        double peak = 0;
        for (int b = 0; b < total; b++) {
            e.render(buf, block);
            for (int i = 0; i < buf.length; i++) peak = Math.max(peak, Math.abs(buf[i]));
            if (lastOut != null) System.arraycopy(buf, 0, lastOut, 0, Math.min(lastOut.length, buf.length));
        }
        return peak;
    }

    public static void main(String[] args) throws Exception {
        final int SR = 44100;
        System.out.println("== DemoTrack ==");
        long t0 = System.nanoTime();
        PcmTrack demo = DemoTrack.create();
        long ms = (System.nanoTime() - t0) / 1_000_000;
        double dur = demo.durationMs() / 1000.0;
        double peak = 0, sum = 0, diff = 0;
        for (int i = 0; i < demo.frames; i++) {
            int l = demo.pcm[i * 2], r = demo.pcm[i * 2 + 1];
            peak = Math.max(peak, Math.max(Math.abs(l), Math.abs(r)));
            sum += (double) l * l + (double) r * r;
            diff += Math.abs(l - r);
        }
        double rmsAll = Math.sqrt(sum / (demo.frames * 2)) / 32768.0;
        check("demo rendered", demo.frames > SR * 15, "frames=" + demo.frames + " dur=" + String.format("%.2fs", dur) + " synth=" + ms + "ms");
        check("demo peak sane", peak > 20000 && peak <= 32767, "peak=" + (int) peak);
        check("demo rms sane", rmsAll > 0.08 && rmsAll < 0.6, String.format("rms=%.3f", rmsAll));
        check("demo is stereo", diff / demo.frames > 100, String.format("mean|l-r|=%.0f", diff / demo.frames));
        check("demo peaks computed", demo.peaks.length == 512 && demo.peaks[0] > 0.1f, "peaks[0]=" + String.format("%.2f", demo.peaks[0]));
        // loop seam: last 20ms should not contain a hard cut (energy low-ish, no huge DC)
        double tailDc = 0;
        for (int i = demo.frames - 882; i < demo.frames; i++) tailDc += Math.abs(demo.pcm[i * 2]);
        tailDc /= 882;
        check("demo loop seam quiet", tailDc < 4000, String.format("tail mean abs=%.0f", tailDc));

        if (args.length > 0) {
            writeWav(args[0], demo);
            System.out.println("  wrote " + args[0]);
        }

        System.out.println("== Dual-deck helpers (crossfader / resample / idle) ==");
        float[] g = new float[2];
        MixGains.equalPower(0f, g);
        boolean g0 = Math.abs(g[0] - 1f) < 1e-6 && Math.abs(g[1]) < 1e-6;
        MixGains.equalPower(0.5f, g);
        boolean gMid = Math.abs(g[0] - 0.7071f) < 1e-3 && Math.abs(g[1] - 0.7071f) < 1e-3
                && Math.abs(g[0] * g[0] + g[1] * g[1] - 1f) < 1e-4;
        MixGains.equalPower(1f, g);
        boolean g1 = Math.abs(g[1] - 1f) < 1e-6 && Math.abs(g[0]) < 1e-6;
        MixGains.equalPower(2.5f, g);
        boolean gClamp = Math.abs(g[1] - 1f) < 1e-6;
        MixGains.equalPower(-1f, g);
        gClamp &= Math.abs(g[0] - 1f) < 1e-6;
        check("crossfader equal-power law", g0 && gMid && g1 && gClamp,
                String.format("A=1/B=0, mid=%.3f/%.3f, A=0/B=1", 0.7071f, 0.7071f));

        PcmTrack hi = new PcmTrack(sineTrack(48000, 48000), 48000, "48k");
        PcmTrack lo = hi.resampledTo(44100);
        double rmsLo = 0;
        for (int i = 0; i < lo.pcm.length; i++) rmsLo += (double) lo.pcm[i] * lo.pcm[i];
        rmsLo = Math.sqrt(rmsLo / lo.pcm.length);
        check("48k -> 44.1k resample", lo.sampleRate == 44100 && Math.abs(lo.frames - 44100) <= 2 && rmsLo > 12000,
                "frames=" + lo.frames + " rms=" + String.format("%.0f", rmsLo));
        check("44.1k resample is a no-op", hi.resampledTo(48000) == hi && lo.resampledTo(44100) == lo, "");

        ScratchEngine idleE = new ScratchEngine();
        idleE.setPcm(sineTrack(SR * 2, SR), SR);
        boolean idlePaused = idleE.isIdle();
        idleE.play();
        renderFor(idleE, 0.1, SR, null);
        boolean idlePlaying = idleE.isIdle();
        idleE.pause();
        renderFor(idleE, 0.2, SR, null);
        boolean idleAfterPause = idleE.isIdle();
        check("isIdle tracks transport", idlePaused && !idlePlaying && idleAfterPause,
                "paused=" + idlePaused + " playing=" + idlePlaying + " afterPause=" + idleAfterPause);

        System.out.println("== ScratchEngine transport ==");
        ScratchEngine e = new ScratchEngine();
        e.setPcm(sineTrack(SR * 30, SR), SR);
        check("loaded", e.hasTrack() && e.getFrames() == SR * 30, "frames=" + e.getFrames());

        // pitch 1.0
        e.play();
        double p = renderFor(e, 1.0, SR, null);
        check("play 1s @1.0x (10ms motor spin-up)", Math.abs(e.getPositionFrames() - SR) < 700 && p > 5000,
                "pos=" + String.format("%.1f", e.getPositionFrames()) + " peak=" + (int) p);

        // pitch 1.25
        e.setPitch(1.25);
        e.seekFrames(0);
        double start = e.getPositionFrames();
        renderFor(e, 1.0, SR, null);
        check("play 1s @1.25x", Math.abs((e.getPositionFrames() - start) - SR * 1.25) < 400,
                "adv=" + String.format("%.1f", e.getPositionFrames() - start));
        e.setPitch(0.75);
        e.seekFrames(0);
        start = e.getPositionFrames();
        renderFor(e, 1.0, SR, null);
        check("play 1s @0.75x", Math.abs((e.getPositionFrames() - start) - SR * 0.75) < 400,
                "adv=" + String.format("%.1f", e.getPositionFrames() - start));
        check("pitch clamped", clampPitch(e), "");
        e.setPitch(1.0);

        // pause fades to silence, keeps position
        e.seekFrames(SR * 2);
        e.play();
        renderFor(e, 0.2, SR, null);
        e.pause();
        short[] tail = new short[512];
        renderFor(e, 0.2, SR, tail);
        double tailRms = rms(tail, 0, tail.length);
        check("pause -> silence", tailRms < 30 && Math.abs(e.getPositionFrames() - (SR * 2 + SR * 0.2)) < 3000,
                String.format("tailRms=%.1f pos=%.0f", tailRms, e.getPositionFrames()));

        System.out.println("== Scratching ==");
        e.seekFrames(SR * 10);
        e.play();
        renderFor(e, 0.3, SR, null);
        double posAtGrab = e.getPositionFrames();
        e.beginScratch();
        e.setScratchSpeed(-2.0);
        double rmsPeak = renderFor(e, 0.30, SR, null);
        double posAfter = e.getPositionFrames();
        double delta = posAfter - posAtGrab;
        double expected = -2.0 * 0.30 * SR;
        check("scratch back 2x", Math.abs(delta - expected) < 4000 && rmsPeak > 3000,
                String.format("delta=%.0f expected=%.0f peak=%.0f", delta, expected, rmsPeak));
        e.setScratchSpeed(0.0);
        short[] hold = new short[1024];
        renderFor(e, 0.15, SR, hold);
        check("hold still -> silence (no DC)", rms(hold, 0, hold.length) < 20,
                String.format("rms=%.2f", rms(hold, 0, hold.length)));
        double posHold = e.getPositionFrames();
        renderFor(e, 0.1, SR, hold);
        check("hold still -> no drift", Math.abs(e.getPositionFrames() - posHold) < 20,
                String.format("drift=%.1f", e.getPositionFrames() - posHold));
        e.setScratchSpeed(3.5);
        double fwdPeak = renderFor(e, 0.2, SR, null);
        double fdelta = e.getPositionFrames() - posHold;
        check("scratch fwd 3.5x", Math.abs(fdelta - 3.5 * 0.2 * SR) < 5000 && fwdPeak > 3000,
                String.format("delta=%.0f expected=%.0f", fdelta, 3.5 * 0.2 * SR));
        check("scratch speed clamped", clampScratch(e), "");
        e.setScratchSpeed(0.0);            // settle the speed before releasing
        renderFor(e, 0.08, SR, null);
        e.endScratch();
        double beforeResume = e.getPositionFrames();
        renderFor(e, 0.3, SR, null);
        check("release resumes playing", e.isPlaying() && e.getPositionFrames() - beforeResume > SR * 0.2,
                String.format("adv=%.0f", e.getPositionFrames() - beforeResume));

        // grab while paused: scrub, release stays paused
        e.pause();
        renderFor(e, 0.05, SR, null);
        e.seekFrames(SR * 5);
        e.beginScratch();
        e.setScratchSpeed(1.5);
        renderFor(e, 0.2, SR, null);
        e.endScratch();
        double stoppedPos = e.getPositionFrames();
        renderFor(e, 0.2, SR, tail);
        check("grab while paused stays paused", !e.isPlaying() && Math.abs(e.getPositionFrames() - stoppedPos) < 600 && rms(tail, 0, tail.length) < 20,
                String.format("pos=%.0f rms=%.1f", e.getPositionFrames(), rms(tail, 0, tail.length)));

        // scratch wrap at start of track
        e.seekFrames(1000);
        e.beginScratch();
        e.setScratchSpeed(-4);
        renderFor(e, 0.2, SR, null);
        double wp = e.getPositionFrames();
        e.endScratch();
        check("scratch wraps past start", wp > e.getFrames() - 40000 && wp < e.getFrames() - 25000, String.format("pos=%.0f frames=%d", wp, e.getFrames()));

        // servo drift correction
        e.seekFrames(SR * 12);
        e.play();
        renderFor(e, 0.1, SR, null);
        e.beginScratch();
        double gp = e.getGrabPos();
        e.scratchServo(gp + 5000);
        double afterServo = e.getPositionFrames();
        check("servo nudges toward finger", afterServo > gp + 200 && afterServo < gp + 1000,
                String.format("moved=%.0f", afterServo - gp));
        e.endScratch();

        System.out.println("== Effects ==");
        e.seekFrames(SR * 10);
        e.setPitch(1.0);
        e.play();
        renderFor(e, 0.2, SR, null);
        double pBeforeBrake = e.getPositionFrames();
        e.brake();
        renderFor(e, 0.70, SR, null);
        double brakeAdv = e.getPositionFrames() - pBeforeBrake;
        check("brake stops deck", !e.isPlaying() && !e.isEffectActive() && Math.abs(e.getSpeed()) < 0.01 && brakeAdv > SR * 0.05 && brakeAdv < SR * 0.25,
                String.format("adv=%.0fs expected~0.15s playing=%s", brakeAdv / SR, e.isPlaying()));

        e.seekFrames(SR * 12);
        e.play();
        renderFor(e, 0.2, SR, null);
        double pBeforeSpin = e.getPositionFrames();
        e.backspin();
        renderFor(e, 1.05, SR, null);
        double spinDelta = e.getPositionFrames() - pBeforeSpin;
        check("backspin rewinds then drops", spinDelta < -SR * 1.0 && e.isPlaying() && !e.isEffectActive(),
                String.format("delta=%.2fs playing=%s", spinDelta / SR, e.isPlaying()));

        System.out.println("== Boundaries / loop / seek ==");
        ScratchEngine s = new ScratchEngine();
        s.setPcm(sineTrack(SR / 2, SR), SR);
        s.play();
        renderFor(s, 1.0, SR, tail);
        check("track end detected", s.consumeEnded() && !s.isPlaying() && s.consumeEnded() == false,
                String.format("pos=%.0f rms=%.1f", s.getPositionFrames(), rms(tail, 0, tail.length)));
        s.play();
        check("replay from start after end", s.isPlaying() && s.getPositionFrames() < 100, String.format("pos=%.0f", s.getPositionFrames()));

        ScratchEngine l = new ScratchEngine();
        l.setPcm(sineTrack(SR / 2, SR), SR);
        l.setLoop(true);
        l.play();
        renderFor(l, 1.3, SR, null);
        check("loop wraps", l.isPlaying() && !l.isEnded() && l.getPositionFrames() < SR / 2,
                String.format("pos=%.0f playing=%s", l.getPositionFrames(), l.isPlaying()));

        e.seekFraction(0.5);
        check("seekFraction", Math.abs(e.getPositionFraction() - 0.5) < 1e-6, String.format("frac=%.4f", e.getPositionFraction()));

        System.out.println("== Random gesture fuzz (30s) ==");
        ScratchEngine f = new ScratchEngine();
        f.setPcm(sineTrack(SR * 20, SR), SR);
        f.play();
        java.util.Random rnd = new java.util.Random(42);
        short[] blk = new short[256 * 2];
        double maxAbs = 0;
        int blocks = 0;
        boolean bad = false;
        for (int i = 0; i < 30 * SR / 128; i++) {
            int r = rnd.nextInt(100);
            if (r == 0) f.beginScratch();
            else if (r == 1) f.endScratch();
            else if (r == 2) f.brake();
            else if (r == 3) f.backspin();
            else if (r == 4) f.pause();
            else if (r == 5) f.play();
            else if (r == 6) f.setPitch(0.75 + rnd.nextDouble() * 0.5);
            else if (r == 7) f.seekFraction(rnd.nextDouble());
            if (f.isTouching() && rnd.nextInt(3) == 0) f.setScratchSpeed((rnd.nextDouble() * 2 - 1) * 15);
            if (f.isTouching() && rnd.nextInt(5) == 0) f.scratchServo(rnd.nextDouble() * f.getFrames());
            int chunk = rnd.nextBoolean() ? 128 : 256;
            f.render(blk, chunk);
            for (int k = 0; k < chunk * 2; k++) maxAbs = Math.max(maxAbs, Math.abs(blk[k]));
            double pos = f.getPositionFrames();
            if (pos < -1 || pos > f.getFrames() + 1 || Double.isNaN(pos) || Double.isNaN(f.getSpeed())) { bad = true; break; }
            blocks++;
            f.consumeEnded();
        }
        check("fuzz stayed bounded", !bad && blocks > 10000, "blocks=" + blocks + " maxAbs=" + (int) maxAbs);

        System.out.println();
        System.out.println("RESULT: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    static boolean clampPitch(ScratchEngine e) {
        e.setPitch(9.0);
        boolean hi = e.getPitch() == ScratchEngine.MAX_PITCH;
        e.setPitch(-3.0);
        boolean lo = e.getPitch() == ScratchEngine.MIN_PITCH;
        e.setPitch(1.0);
        return hi && lo;
    }

    static boolean clampScratch(ScratchEngine e) {
        e.setScratchSpeed(99);
        short[] b = new short[512];
        e.render(b, 256);
        double hi = e.getSpeed();
        e.setScratchSpeed(-99);
        e.render(b, 256);
        // after 256 frames of smoothing at tau 2.8ms it should be heading to -12 fast
        double lo = e.getSpeed();
        e.setScratchSpeed(0);
        return hi > 0 && hi <= ScratchEngine.MAX_SCRATCH_SPEED + 0.01 && lo < 0 && lo >= -ScratchEngine.MAX_SCRATCH_SPEED - 0.01;
    }

    static void writeWav(String path, PcmTrack t) throws IOException {
        int dataLen = t.pcm.length * 2;
        java.io.ByteArrayOutputStream h = new java.io.ByteArrayOutputStream();
        h.write("RIFF".getBytes("US-ASCII"));
        le32(h, 36 + dataLen);
        h.write("WAVE".getBytes("US-ASCII"));
        h.write("fmt ".getBytes("US-ASCII"));
        le32(h, 16);
        le16(h, 1);
        le16(h, 2);
        le32(h, t.sampleRate);
        le32(h, t.sampleRate * 4);
        le16(h, 4);
        le16(h, 16);
        h.write("data".getBytes("US-ASCII"));
        le32(h, dataLen);
        byte[] pcmBytes = new byte[dataLen];
        for (int i = 0; i < t.pcm.length; i++) {
            pcmBytes[i * 2] = (byte) (t.pcm[i] & 0xff);
            pcmBytes[i * 2 + 1] = (byte) ((t.pcm[i] >> 8) & 0xff);
        }
        try (FileOutputStream out = new FileOutputStream(path)) {
            out.write(h.toByteArray());
            out.write(pcmBytes);
        }
    }

    static void le16(java.io.ByteArrayOutputStream o, int v) { o.write(v & 0xff); o.write((v >> 8) & 0xff); }
    static void le32(java.io.ByteArrayOutputStream o, int v) { o.write(v & 0xff); o.write((v >> 8) & 0xff); o.write((v >> 16) & 0xff); o.write((v >> 24) & 0xff); }
}
