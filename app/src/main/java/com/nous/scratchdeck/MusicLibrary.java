package com.nous.scratchdeck;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Reads local music from MediaStore and remembers files imported through the system picker. */
public final class MusicLibrary {
    private static final String PREFS = "library";
    private static final String KEY_SAF = "saf_tracks";
    private static final long MIN_DURATION_MS = 15_000;

    private MusicLibrary() {}

    public static List<Track> queryLocal(Context ctx) {
        List<Track> out = new ArrayList<>();
        ContentResolver cr = ctx.getContentResolver();
        String[] proj = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION
        };
        String sel = MediaStore.Audio.Media.IS_MUSIC + " != 0 AND "
                + MediaStore.Audio.Media.DURATION + " >= " + MIN_DURATION_MS;
        Cursor c = null;
        try {
            c = cr.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj, sel, null,
                    MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC");
            if (c == null) return out;
            int idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
            int titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
            int artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST);
            int durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
            while (c.moveToNext() && out.size() < 1000) {
                long id = c.getLong(idCol);
                String title = c.getString(titleCol);
                String artist = c.getString(artistCol);
                long dur = c.getLong(durCol);
                if (artist == null || "<unknown>".equals(artist)) artist = "";
                Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
                out.add(new Track(uri.toString(), title, artist, dur, Track.KIND_MEDIA));
            }
        } catch (SecurityException e) {
            return new ArrayList<>();
        } catch (Exception e) {
            return new ArrayList<>();
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) {}
        }
        return out;
    }

    /** Files the user picked with ACTION_OPEN_DOCUMENT; persisted so they survive restarts. */
    public static List<Track> savedSaf(Context ctx) {
        List<Track> out = new ArrayList<>();
        JSONArray arr = readSaf(ctx);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String uri = o.optString("u");
            if (uri.isEmpty()) continue;
            String title = o.optString("t");
            if (title.isEmpty()) title = displayName(ctx, Uri.parse(uri));
            long dur = o.optLong("d");
            out.add(new Track(uri, title, "", dur, Track.KIND_SAF));
        }
        return out;
    }

    public static Track addSaf(Context ctx, String uri, String title, long durationMs) {
        JSONArray arr = readSaf(ctx);
        JSONArray next = new JSONArray();
        boolean replaced = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (uri.equals(o.optString("u"))) {
                JSONObject n = new JSONObject();
                put(n, uri, title, durationMs);
                next.put(n);
                replaced = true;
            } else {
                next.put(o);
            }
        }
        if (!replaced) {
            JSONObject n = new JSONObject();
            put(n, uri, title, durationMs);
            next.put(n);
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_SAF, next.toString()).apply();
        return new Track(uri, title, "", durationMs, Track.KIND_SAF);
    }

    public static void updateSafDuration(Context ctx, String uri, long durationMs) {
        JSONArray arr = readSaf(ctx);
        boolean changed = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && uri.equals(o.optString("u")) && o.optLong("d") != durationMs) {
                try { o.put("d", durationMs); changed = true; } catch (Exception ignored) {}
            }
        }
        if (changed) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_SAF, arr.toString()).apply();
        }
    }

    public static void removeSaf(Context ctx, String uri) {
        JSONArray arr = readSaf(ctx);
        JSONArray next = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !uri.equals(o.optString("u"))) next.put(o);
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_SAF, next.toString()).apply();
    }

    public static String displayName(Context ctx, Uri uri) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) {
                    int dot = n.lastIndexOf('.');
                    return dot > 0 ? n.substring(0, dot) : n;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) {}
        }
        String last = uri.getLastPathSegment();
        return last == null ? "导入的音频" : last;
    }

    private static void put(JSONObject o, String uri, String title, long dur) {
        try {
            o.put("u", uri);
            o.put("t", title == null ? "" : title);
            o.put("d", dur);
        } catch (Exception ignored) {}
    }

    private static JSONArray readSaf(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String s = sp.getString(KEY_SAF, null);
        if (s == null) return new JSONArray();
        try {
            return new JSONArray(s);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static List<Track> emptyIfNull(List<Track> l) {
        return l == null ? Collections.<Track>emptyList() : l;
    }
}
