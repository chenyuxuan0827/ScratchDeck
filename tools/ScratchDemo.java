import com.nous.scratchdeck.audio.*;

/** Renders a short scratch performance with the real engine, to preview the audio behaviour. */
public class ScratchDemo {
    static final int SR = 44100;
    public static void main(String[] args) throws Exception {
        PcmTrack t = DemoTrack.create();
        ScratchEngine e = new ScratchEngine();
        e.setPcm(t.pcm, t.sampleRate);
        java.io.ByteArrayOutputStream pcmOut = new java.io.ByteArrayOutputStream(1 << 20);
        short[] blk = new short[256 * 2];

        // timeline: {durationSeconds, action}
        cmd(e, pcmOut, blk, 1.6, "play");
        cmd(e, pcmOut, blk, 0.0, "grab");
        cmd(e, pcmOut, blk, 0.30, "speed -2.6");   // baby scratch: pull back
        cmd(e, pcmOut, blk, 0.28, "speed 3.2");    // push forward
        cmd(e, pcmOut, blk, 0.20, "speed -1.8");   // pull back again
        cmd(e, pcmOut, blk, 0.16, "speed 0");      // hold still -> silence
        cmd(e, pcmOut, blk, 0.0, "release");       // let the motor take over
        cmd(e, pcmOut, blk, 1.20, "noop");
        cmd(e, pcmOut, blk, 0.0, "brake");         // slow to a stop
        cmd(e, pcmOut, blk, 0.80, "noop");
        cmd(e, pcmOut, blk, 0.0, "play");
        cmd(e, pcmOut, blk, 0.70, "noop");
        cmd(e, pcmOut, blk, 0.0, "backspin");      // rewind and drop back in
        cmd(e, pcmOut, blk, 1.05, "noop");
        cmd(e, pcmOut, blk, 0.0, "pitch 1.25");
        cmd(e, pcmOut, blk, 0.60, "noop");
        cmd(e, pcmOut, blk, 0.0, "pitch 0.75");
        cmd(e, pcmOut, blk, 0.60, "noop");
        cmd(e, pcmOut, blk, 0.0, "pitch 1.0 pause");

        byte[] pcm = pcmOut.toByteArray();
        int dataLen = pcm.length;
        int frames = dataLen / 4;
        java.io.FileOutputStream f = new java.io.FileOutputStream(args.length > 0 ? args[0] : "scratch-demo.wav");
        java.io.ByteArrayOutputStream h = new java.io.ByteArrayOutputStream();
        h.write("RIFF".getBytes("US-ASCII")); le32(h, 36 + dataLen);
        h.write("WAVE".getBytes("US-ASCII")); h.write("fmt ".getBytes("US-ASCII"));
        le32(h, 16); le16(h, 1); le16(h, 2); le32(h, SR); le32(h, SR * 4); le16(h, 4); le16(h, 16);
        h.write("data".getBytes("US-ASCII")); le32(h, dataLen);
        f.write(h.toByteArray());
        f.write(pcm);
        f.close();
        System.out.println("rendered " + frames + " frames = " + String.format("%.2f", frames / (double) SR) + "s");
    }

    static void cmd(ScratchEngine e, java.io.ByteArrayOutputStream out, short[] blk, double seconds, String action) {
        switch (action) {
            case "play": e.play(); break;
            case "grab": e.beginScratch(); break;
            case "release": e.endScratch(); break;
            case "brake": e.brake(); break;
            case "backspin": e.backspin(); break;
            case "noop": break;
            default:
                if (action.startsWith("speed ")) e.setScratchSpeed(Double.parseDouble(action.substring(6)));
                else if (action.startsWith("pitch ")) {
                    String rest = action.substring(6);
                    boolean pause = rest.endsWith(" pause");
                    if (pause) rest = rest.substring(0, rest.length() - 6);
                    e.setPitch(Double.parseDouble(rest));
                    if (pause) e.pause();
                }
        }
        int blocks = (int) Math.round(seconds * SR / 256);
        for (int b = 0; b < blocks; b++) {
            e.render(blk, 256);
            byte[] bytes = new byte[blk.length * 2];
            for (int i = 0; i < blk.length; i++) {
                bytes[i * 2] = (byte) (blk[i] & 0xff);
                bytes[i * 2 + 1] = (byte) ((blk[i] >> 8) & 0xff);
            }
            out.write(bytes, 0, bytes.length);
        }
    }

    static void le16(java.io.ByteArrayOutputStream o, int v) { o.write(v & 0xff); o.write((v >> 8) & 0xff); }
    static void le32(java.io.ByteArrayOutputStream o, int v) { o.write(v & 0xff); o.write((v >> 8) & 0xff); o.write((v >> 16) & 0xff); o.write((v >> 24) & 0xff); }
}
