package com.nous.scratchdeck;

/** One entry in the library. */
public final class Track {
    public static final int KIND_DEMO = 0;
    public static final int KIND_MEDIA = 1;
    public static final int KIND_SAF = 2;

    public final String uri;
    public final String title;
    public final String artist;
    public final long durationMs;
    public final int kind;

    public Track(String uri, String title, String artist, long durationMs, int kind) {
        this.uri = uri == null ? "" : uri;
        this.title = (title == null || title.trim().isEmpty()) ? "未命名曲目" : title.trim();
        this.artist = artist == null ? "" : artist.trim();
        this.durationMs = Math.max(0, durationMs);
        this.kind = kind;
    }

    public static Track demo() {
        return new Track("demo://scratch-groove", com.nous.scratchdeck.audio.DemoTrack.TITLE,
                "内置合成", 17143, KIND_DEMO);
    }

    public String sourceLabel() {
        switch (kind) {
            case KIND_DEMO: return "内置";
            case KIND_SAF: return "已导入";
            default: return "本地音乐";
        }
    }

    public String subtitle() {
        StringBuilder sb = new StringBuilder();
        if (!artist.isEmpty() && kind != KIND_DEMO) sb.append(artist).append(" · ");
        if (durationMs > 0) sb.append(formatDuration(durationMs)).append(" · ");
        sb.append(sourceLabel());
        return sb.toString();
    }

    public static String formatDuration(long ms) {
        long total = ms / 1000;
        long m = total / 60;
        long s = total % 60;
        return m + ":" + (s < 10 ? "0" : "") + s;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Track)) return false;
        Track t = (Track) o;
        return kind == t.kind && uri.equals(t.uri);
    }

    @Override
    public int hashCode() {
        return uri.hashCode() * 31 + kind;
    }
}
