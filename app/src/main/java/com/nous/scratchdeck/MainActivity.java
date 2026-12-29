package com.nous.scratchdeck;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;


import com.nous.scratchdeck.audio.AudioDecoder;
import com.nous.scratchdeck.audio.DemoTrack;
import com.nous.scratchdeck.audio.MixOutput;
import com.nous.scratchdeck.audio.PcmTrack;
import com.nous.scratchdeck.audio.ScratchEngine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Two-deck turntable player. Deck A and deck B each have their own platter (scratch with one
 * finger), transport, pitch, brake and backspin; a crossfader blends them in {@link MixOutput}.
 * The lower controls (waveform, transport, pitch, effects) act on the selected deck.
 */
public class MainActivity extends Activity {

    private static final String TAG = "ScratchDeck";
    private static final int REQ_PERM = 101;
    private static final int REQ_PICK = 102;

    private static final int DECKS = 2;
    private static final int REPEAT_ALL = 0;
    private static final int REPEAT_ONE = 1;
    private static final int REPEAT_OFF = 2;

    private final ScratchEngine[] engine = {new ScratchEngine(), new ScratchEngine()};
    private MixOutput output;
    private final PcmTrack[] deckPcm = new PcmTrack[DECKS];
    private final Track[] deckTrack = new Track[DECKS];
    private final boolean[] deckLoading = {false, false};
    private final int[] deckGen = {0, 0};
    private final int[] deckRepeat = {REPEAT_ALL, REPEAT_ALL};
    private final double[] deckPitch = {1.0, 1.0};
    private int activeDeck = 0;

    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private final boolean[] resumeAfterFocus = {false, false};

    // ---- views ----
    private Turntable[] decks = new Turntable[DECKS];
    private ConsoleView console;
    private final TextView[] deckTitle=new TextView[2], deckTime=new TextView[2];
    private TextView btnPickFile, btnClosePlaylist, btnGrant, libraryHint;
    private TextView loadTarget;
    private View playlistOverlay;
    private ListView trackList;
    private TrackAdapter adapter;

    private final List<Track> tracks = new ArrayList<>();
    /** Decoded tracks kept around so juggling the same song on both decks doesn't re-decode it. */
    private final Map<String, PcmTrack> pcmCache = new LinkedHashMap<String, PcmTrack>(4, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, PcmTrack> e) {
            return size() > 2;
        }
    };
    private PcmTrack demoCache;

    private boolean permissionRequested = false;
    private boolean playlistOpen = false;
    private boolean resumed = false;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        enterFullscreen(); // Android 11 needs the window decor to exist first.

        output = new MixOutput(engine[0], engine[1]);
        output.setListener(this::onDeckEnded);
        if (!output.start()) {
            Toast.makeText(this, output.getLastError(), Toast.LENGTH_LONG).show();
        }
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);

        console=findViewById(R.id.console);
        console.connect(this);
        for(int i=0;i<2;i++){
            final int d=i;
            ConsoleView.Channel c=console.channels[d];
            decks[d]=c.disc;deckTitle[d]=c.title;deckTime[d]=c.time;
            decks[d].setListener(scratchListener(d));
            c.wave.setListener(f->{
                if(deckLoading[d] || !engine[d].hasTrack())return;
                if(d!=activeDeck)select(d);engine[d].seekFraction(f);refresh(d);
            });
            updateRepeat(d);pitch(d,25);
        }
        console.library.setOnClickListener(v->showPlaylist());
        View sheet=findViewById(R.id.sheet);
        View overlay=findViewById(R.id.playlistOverlay);
        overlay.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int width=Math.min(r-l,Math.round(680*getResources().getDisplayMetrics().density));
            if(sheet.getLayoutParams().width!=width){sheet.getLayoutParams().width=width;sheet.requestLayout();}
        });
        btnPickFile = (TextView) findViewById(R.id.btnPickFile);
        btnClosePlaylist = (TextView) findViewById(R.id.btnClosePlaylist);
        btnGrant = (TextView) findViewById(R.id.btnGrant);
        libraryHint = (TextView) findViewById(R.id.libraryHint);
        loadTarget = (TextView) findViewById(R.id.loadTarget);
        playlistOverlay = findViewById(R.id.playlistOverlay);
        trackList = (ListView) findViewById(R.id.trackList);

        adapter = new TrackAdapter(this, tracks, (t, deck) -> {
            hidePlaylist();
            select(deck);
            loadDeck(deck, t, true);
        });
        trackList.setAdapter(adapter);
        trackList.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= tracks.size()) return;
            hidePlaylist();
            loadDeck(activeDeck, tracks.get(position), true);
        });

        btnClosePlaylist.setOnClickListener(v -> hidePlaylist());
        btnPickFile.setOnClickListener(v -> pickFile());
        btnGrant.setOnClickListener(v -> requestAudioPermission());
        playlistOverlay.setOnClickListener(v -> hidePlaylist());
        fade(50);
        // Library starts with the built-in demo on both decks so the crossfader works immediately.
        tracks.add(Track.demo());
        adapter.setDeckTracks(null, null);
        showPlaylist(false);
        final boolean launchedWithFile = Intent.ACTION_VIEW.equals(getIntent().getAction())
                && getIntent().getData() != null;
        if (!launchedWithFile) {
            loadDeck(0, tracks.get(0), false);
            loadDeck(1, tracks.get(0), false);
        }
        select(0);
        loadLibrary();
        handleViewIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleViewIntent(intent);
    }

    /** "Open with ScratchDeck" from a file manager: import that audio file onto the selected deck. */
    private void handleViewIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction()) || intent.getData() == null) return;
        final Uri u = intent.getData();
        try {
            getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        String name = MusicLibrary.displayName(this, u);
        Track t = MusicLibrary.addSaf(this, u.toString(), name, 0);
        if (!tracks.contains(t)) tracks.add(t);
        adapter.notifyDataSetChanged();
        hidePlaylist();
        loadDeck(activeDeck, t, true);
    }

    @SuppressWarnings("deprecation")
    private void enterFullscreen() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            android.view.WindowInsetsController bars = getWindow().getInsetsController();
            if (bars != null) {
                bars.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                bars.hide(android.view.WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterFullscreen();
    }

    @Override
    protected void onResume() {
        super.onResume();
        enterFullscreen();
        resumed = true;
        Choreographer.getInstance().postFrameCallback(frameCallback);
        updatePlayIcon();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        Choreographer.getInstance().removeFrameCallback(frameCallback);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        resumed = false;
        for (int d = 0; d < DECKS; d++) deckGen[d]++;
        io.shutdownNow();
        abandonFocus();
        output.release();
    }

    @Override
    public void onBackPressed() {
        if (playlistOpen) {
            hidePlaylist();
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ frame loop

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!resumed) return;
            updateUi();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private void updateUi(){
        for(int d=0;d<2;d++){
            if(decks[d].isTouching() && SystemClock.uptimeMillis()-decks[d].lastMoveTimeMs()>70) engine[d].setScratchSpeed(0);
            if(!engine[d].isIdle() || lastMotion[d]) {
                refresh(d);lastMotion[d]=!engine[d].isIdle();
            }
        }
    }
    private final boolean[] lastMotion={true,true};
    private void refresh(int d){
        ScratchEngine e=engine[d]; ConsoleView.Channel c=console.channels[d];
        decks[d].setPlaybackSpeed(e.getSpeed());decks[d].setPosition(e.getPositionFrames());
        c.wave.setPlayhead(e.getPositionFraction());c.transport(e.isPlaying());
        String now=deckTimeText(d);if(!now.contentEquals(deckTime[d].getText()))deckTime[d].setText(now);
    }
    private void updatePlayIcon(){for(int i=0;i<2;i++)refresh(i);}
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        enterFullscreen();
        for(int d=0;d<2;d++){
            decks[d].cancelScratch();engine[d].endScratch();refresh(d);
        }
        console.requestLayout();
    }

    private String deckTimeText(int d) {
        if (deckLoading[d]) return getString(R.string.deck_loading);
        PcmTrack pt = deckPcm[d];
        if (pt == null) return "空盘";
        double pos = engine[d].getPositionFrames();
        String cur = Track.formatDuration((long) (pos * 1000.0 / pt.sampleRate));
        String pre = engine[d].isPlaying() ? "▶ " : "";
        return pre + cur + " / " + Track.formatDuration(pt.durationMs());
    }

    // ------------------------------------------------------------------ deck selection

    void select(int d){
        activeDeck=d;loadTarget.setText("→ "+label(d));
        for(int i=0;i<2;i++)console.channels[i].active(i==d);
    }

    private static String label(int deck) {
        return deck == 0 ? "A" : "B";
    }

    // ------------------------------------------------------------------ platter gestures

    private Turntable.ScratchListener scratchListener(final int d) {
        return new Turntable.ScratchListener() {
            @Override public void onGrab() {
                if (d != activeDeck) select(d);
                if (!engine[d].hasTrack() || deckLoading[d]) {
                    decks[d].cancelScratch();
                    return;
                }
                engine[d].beginScratch();
                decks[d].syncGrabPosition(engine[d].getPositionFrames());
            }
            @Override public void onScratch(double rate, double targetFrames) {
                if (!engine[d].hasTrack()) return;
                engine[d].setScratchSpeed(rate);
                engine[d].scratchServo(targetFrames);
            }
            @Override public void onRelease() {
                engine[d].endScratch();
                updatePlayIcon();
            }
        };
    }

    void toggle(int d){
        select(d);
        if (deckLoading[d]) return;
        if (!engine[d].hasTrack()) {
            if (deckTrack[d] != null) loadDeck(d, deckTrack[d], true);
            return;
        }
        if (engine[d].isPlaying()) {
            engine[d].pause();
            updatePlayIcon();
        } else {
            requestFocus();
            engine[d].play();
            updatePlayIcon();
            decks[d].performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
    }

    void skip(int d,int dir){
        select(d);if(tracks.isEmpty() || deckLoading[d])return;
        int n=tracks.size(),idx=Math.max(0,tracks.indexOf(deckTrack[d]));
        loadDeck(d,tracks.get((idx+dir+n)%n),true);
    }
    void repeat(int d){select(d);deckRepeat[d]=(deckRepeat[d]+1)%3;updateRepeat(d);}
    private void updateRepeat(int d){
        engine[d].setLoop(deckRepeat[d]==REPEAT_ONE);
        TextView v=console.channels[d].loop;
        v.setText(new String[]{"↻","↻1","→"}[deckRepeat[d]]);
        v.setContentDescription(label(d)+getString(new int[]{R.string.repeat_all,R.string.repeat_one,R.string.repeat_off}[deckRepeat[d]]));
    }
    void pitch(int d,int n){
        deckPitch[d]=ScratchEngine.MIN_PITCH+n*.01;engine[d].setPitch(deckPitch[d]);
        console.channels[d].rate.setText(label(d)+" "+(n>=25?"+":"")+(n-25)+"%");
        console.channels[d].rate.setContentDescription(label(d)+" 盘变调 "+(n-25)+"%，点击归零");
    }
    void effect(int d,boolean brake){
        select(d);if(deckLoading[d])return;
        if(brake)engine[d].brake();else engine[d].backspin();
    }
    void fade(int n){output.setCrossfader(n/100f);}

    // ------------------------------------------------------------------ track loading

    private void loadDeck(final int d, final Track t, final boolean autoplay) {
        if (t == null) return;
        final int gen = ++deckGen[d];
        if (decks[d].isTouching()) decks[d].cancelScratch();
        engine[d].endScratch();
        engine[d].pause();
        deckLoading[d] = true;
        decks[d].setLoading(true);
        deckTitle[d].setText(t.title);
        deckTime[d].setText(R.string.deck_loading);
        adapter.setDeckTracks(deckTrack[0], deckTrack[1]);

        io.execute(() -> {
            try {
                final PcmTrack pt = decodeTrack(t);
                main.post(() -> {
                    if (gen != deckGen[d] || isDestroyed()) return;
                    onDeckLoaded(d, t, pt, autoplay);
                });
            } catch (final Throwable e) {
                main.post(() -> {
                    if (gen != deckGen[d] || isDestroyed()) return;
                    deckLoading[d] = false;
                    decks[d].setLoading(false);
                    String msg = friendlyError(e);
                    Log.e(TAG, "load failed " + label(d));
                    deckTitle[d].setText(deckTrack[d]==null?"未载入":deckTrack[d].title);
                    Toast.makeText(MainActivity.this, label(d) + " 无法播放：" + msg, Toast.LENGTH_LONG).show();
                    updatePlayIcon();
                });
            }
        });
    }

    private PcmTrack decodeTrack(Track t) throws Exception {
        if (t.kind == Track.KIND_DEMO) {
            if (demoCache == null) demoCache = DemoTrack.create();
            return demoCache;
        }
        synchronized (pcmCache) {
            PcmTrack hit = pcmCache.get(t.uri);
            if (hit != null) return hit;
        }
        PcmTrack pt = AudioDecoder.decode(this, Uri.parse(t.uri), t.title)
                .resampledTo(MixOutput.SAMPLE_RATE);
        synchronized (pcmCache) {
            pcmCache.put(t.uri, pt);
        }
        return pt;
    }

    private void onDeckLoaded(int d, Track t, PcmTrack pt, boolean autoplay) {
        deckLoading[d] = false;
        deckTrack[d]=t;
        deckPcm[d] = pt;
        console.channels[d].wave.setPeaks(pt.peaks);
        output.setPcm(d, pt.pcm, pt.sampleRate);
        engine[d].setPitch(deckPitch[d]);
        engine[d].setLoop(deckRepeat[d] == REPEAT_ONE);
        engine[d].setVolume(1.0);
        decks[d].setLoading(false);
        decks[d].setTrackInfo(pt.sampleRate, pt.frames, pt.title.isEmpty() ? t.title : pt.title);
        deckTitle[d].setText(t.title);
        if (t.kind == Track.KIND_SAF && t.durationMs == 0) {
            MusicLibrary.updateSafDuration(this, t.uri, pt.durationMs());
        }
        adapter.setDeckTracks(deckTrack[0], deckTrack[1]);
        if (autoplay) {
            requestFocus();
            engine[d].play();
        }
        refresh(d);
    }

    private String friendlyError(Throwable e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = e.getClass().getSimpleName();
        return m;
    }

    /** A deck hit the end of its track: repeat-one, auto-advance through the library, or stop. */
    private void onDeckEnded(int d) {
        if (deckLoading[d]) return;
        if (deckRepeat[d] == REPEAT_ONE) {
            engine[d].seekFrames(0);
            engine[d].play();
            return;
        }
        int n = tracks.size();
        int idx = tracks.indexOf(deckTrack[d]);
        int next = idx + 1;
        if (next >= n) {
            if (deckRepeat[d] == REPEAT_ALL) next = 0; else next = -1;
        }
        if (next >= 0 && n > 0) {
            loadDeck(d, tracks.get(next), true);
            return;
        }
        refresh(d);
    }

    // ------------------------------------------------------------------ library

    private String audioPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private boolean hasAudioPermission() {
        return checkSelfPermission(audioPermission()) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestAudioPermission() {
        permissionRequested = true;
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.READ_MEDIA_AUDIO}, REQ_PERM);
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERM) return;
        boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted) {
            loadLibrary();
        } else {
            libraryHint.setText("未授权。仍可点“导入文件”单独选择歌曲（无需权限）。");
            btnGrant.setVisibility(View.VISIBLE);
            if (!shouldShowRequestPermissionRationale(audioPermission())) {
                try {
                    Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null));
                    startActivity(i);
                } catch (Exception ignored) {}
            }
        }
    }

    private void loadLibrary() {
        final boolean perm = hasAudioPermission();
        btnGrant.setVisibility(perm ? View.GONE : View.VISIBLE);
        if (!perm) {
            libraryHint.setText("还没有访问本地音乐的权限。点下方按钮授权即可列出手机里的歌；也可以直接点“导入文件”选择（无需权限）。");
        }
        io.execute(() -> {
            final List<Track> saf = MusicLibrary.savedSaf(this);
            final List<Track> local = perm ? MusicLibrary.queryLocal(this) : new ArrayList<Track>();
            main.post(() -> {
                if (isDestroyed()) return;
                tracks.clear();
                tracks.add(Track.demo());
                tracks.addAll(saf);
                tracks.addAll(local);
                adapter.notifyDataSetChanged();
                adapter.setDeckTracks(deckTrack[0], deckTrack[1]);
                if (tracks.size() <= 1) {
                    libraryHint.setText(perm
                            ? "没有在手机里找到时长 ≥ 15 秒的音乐。点“导入文件”手动添加歌曲。"
                            : "授权后可读取手机里的音乐；也可以点“导入文件”直接选择（无需权限）。");
                } else {
                    libraryHint.setText("共 " + (tracks.size() - 1)
                            + " 首本地 / 导入曲目 + 1 首内置演示。点行载入当前唱盘，或点 A / B 直接送入指定唱盘。");
                }
            });
        });
    }

    private void showPlaylist() {
        playlistOverlay.setVisibility(View.VISIBLE);
        playlistOverlay.setAlpha(0f);
        playlistOverlay.animate().alpha(1f).setDuration(160).start();
        playlistOpen = true;
        loadTarget.setText("→ " + label(activeDeck));
        loadLibrary();
        if (!hasAudioPermission() && !permissionRequested) {
            requestAudioPermission();
        }
    }

    private void showPlaylist(boolean open) {
        playlistOverlay.setVisibility(open ? View.VISIBLE : View.GONE);
        playlistOpen = open;
    }

    private void hidePlaylist() {
        if (!playlistOpen) return;
        playlistOpen = false;
        playlistOverlay.setVisibility(View.GONE);
        playlistOverlay.setAlpha(1f);
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_PICK);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "系统没有可用的文件选择器", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null) return;
        final List<Uri> uris = new ArrayList<>();
        ClipData cd = data.getClipData();
        if (cd != null) {
            for (int k = 0; k < cd.getItemCount(); k++) {
                if (cd.getItemAt(k) != null && cd.getItemAt(k).getUri() != null) uris.add(cd.getItemAt(k).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return;

        final List<Track> added = new ArrayList<>();
        for (Uri u : uris) {
            try {
                getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            String name = MusicLibrary.displayName(this, u);
            Track t = MusicLibrary.addSaf(this, u.toString(), name, 0);
            if (!tracks.contains(t)) tracks.add(t);
            added.add(t);
        }
        adapter.notifyDataSetChanged();
        hidePlaylist();
        if (!added.isEmpty()) loadDeck(activeDeck, added.get(0), true);
    }

    // ------------------------------------------------------------------ audio focus

    private void requestFocus() {
        if (audioManager == null) return;
        if (focusRequest == null) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(this::onFocusChange, main)
                    .build();
        }
        audioManager.requestAudioFocus(focusRequest);
    }

    private void abandonFocus() {
        if (audioManager != null && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
        }
    }

    private void onFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            resumeAfterFocus[0] = resumeAfterFocus[1] = false;
            engine[0].pause();
            engine[1].pause();
            updatePlayIcon();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            for (int d = 0; d < DECKS; d++) {
                resumeAfterFocus[d] = engine[d].isPlaying();
                engine[d].pause();
            }
            updatePlayIcon();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            engine[0].setVolume(0.3);
            engine[1].setVolume(0.3);
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            engine[0].setVolume(1.0);
            engine[1].setVolume(1.0);
            for (int d = 0; d < DECKS; d++) {
                if (resumeAfterFocus[d] && deckPcm[d] != null) engine[d].play();
                resumeAfterFocus[d] = false;
            }
            updatePlayIcon();
        }
    }
}
