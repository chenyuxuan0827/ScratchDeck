package com.nous.scratchdeck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * One platter (deck). A vinyl record that rotates with the playhead and that you can grab,
 * push, pull and spin with one finger. The view only reports gestures; MainActivity feeds
 * them to the deck's ScratchEngine.
 */
public class Turntable extends View {

    public interface ScratchListener {
        void onGrab();
        /** @param rate playback rate in multiples of normal speed (signed) */
        void onScratch(double rate, double targetFrames);
        void onRelease();
    }

    /** One finger revolution on the platter equals this much audio. */
    public static final double REV_SECONDS = 1.8;

    private ScratchListener listener;

    // ---- state fed from outside ----
    private double framePos = 0;
    private double frames = 0;
    private int sampleRate = 44100;
    private double speed = 0;
    private String title = "";
    private boolean loading = false;
    private String deckLabel = "A";
    private boolean activeDeck = true;

    // ---- gesture state ----
    private boolean touching = false;
    private int activePointer = -1;
    private double grabPosFrames = 0;
    private double lastRawAngle = 0;
    private double cumAngle = 0;        // platter radians travelled (with centre damping)
    private double cumFrames = 0;       // audio frames travelled (= cumAngle / 2π * framesPerRev)
    private long lastEventTimeMs = 0;
    private long lastMoveWallMs = 0;
    private final long[] histT = new long[32];
    private final double[] histF = new double[32];
    private int histCount = 0;
    private int histHead = 0;

    // ---- geometry ----
    private float cx, cy, radius, hudH;
    private final float density;

    // ---- paints ----
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimSweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vinylPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint groovePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelTextSmall = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelTextTitle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spindlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hudPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint notchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int accent;
    private final int accent2;
    private final int muted;
    private final int accentInk;
    private final int badgeIdleBg;

    public Turntable(Context c, AttributeSet attrs) {
        super(c, attrs);
        density = c.getResources().getDisplayMetrics().density;
        accent = c.getColor(R.color.accent);
        accent2 = c.getColor(R.color.accent2);
        muted = c.getColor(R.color.muted);
        accentInk = 0xFF12060B;
        badgeIdleBg = 0xFF1D1D28;

        rimPaint.setStyle(Paint.Style.FILL);
        groovePaint.setStyle(Paint.Style.STROKE);
        labelStroke.setStyle(Paint.Style.STROKE);
        dotPaint.setStyle(Paint.Style.FILL);
        labelPaint.setStyle(Paint.Style.FILL);
        labelTextSmall.setColor(0xDDFFFFFF);
        labelTextSmall.setTextAlign(Paint.Align.CENTER);
        labelTextSmall.setLetterSpacing(0.18f);
        labelTextSmall.setFakeBoldText(true);
        labelTextTitle.setColor(Color.WHITE);
        labelTextTitle.setTextAlign(Paint.Align.CENTER);
        labelTextTitle.setFakeBoldText(true);
        labelTextTitle.setShadowLayer(2.5f, 0f, 1f, 0x66000000);
        spindlePaint.setStyle(Paint.Style.FILL);
        spindlePaint.setColor(0xFFD9D9E4);
        sheenPaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.STROKE);
        hudPaint.setTextAlign(Paint.Align.CENTER);
        hudPaint.setTypeface(android.graphics.Typeface.MONOSPACE);
        hudPaint.setFakeBoldText(true);
        hudPaint.setLetterSpacing(0.04f);
        notchPaint.setStyle(Paint.Style.FILL);
        badgeBgPaint.setStyle(Paint.Style.FILL);
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);
        badgeTextPaint.setFakeBoldText(true);
        setHapticFeedbackEnabled(true);
    }

    public void setListener(ScratchListener l) {
        listener = l;
    }

    public void setDeckLabel(String label) {
        deckLabel = label == null ? "" : label;
        accent = "B".equals(label)?ConsoleView.CYAN:ConsoleView.PINK;
        invalidate();
    }

    public void setActiveDeck(boolean active) {
        if (activeDeck != active) {
            activeDeck = active;
            invalidate();
        }
    }

    public void setTrackInfo(int sampleRate, double frames, String title) {
        this.sampleRate = sampleRate > 0 ? sampleRate : 44100;
        this.frames = frames;
        this.title = title == null ? "" : title;
        this.loading = false;
        invalidate();
    }

    public void setLoading(boolean loading) {
        this.loading = loading;
        invalidate();
    }

    /** Called from the frame loop: playhead position in frames. Also derives rotation. */
    public void setPosition(double framesPos) {
        this.framePos = framesPos;
        invalidate();
    }

    public double getFramePos() {
        return framePos;
    }

    public void setPlaybackSpeed(double speed) {
        this.speed = speed;
    }

    public boolean isTouching() {
        return touching;
    }

    public long lastMoveTimeMs() {
        return lastMoveWallMs;
    }

    public double framesPerRev() {
        return sampleRate * REV_SECONDS;
    }

    /** Called right after a grab so the gesture starts from the exact audio playhead. */
    public void syncGrabPosition(double framesPos) {
        if (touching) {
            grabPosFrames = framesPos;
            framePos = framesPos;
        }
    }

    /** Drops an in-flight gesture without notifying the listener (used when the track changes). */
    public void cancelScratch() {
        touching = false;
        activePointer = -1;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        // Square platter when the parent lets us choose; otherwise take the given size.
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) h = w;
        if (h <= 0 || MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) h = Math.max(h, 0);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        hudH = 22 * density;
        cx = w / 2f;
        cy = (h - hudH) / 2f;
        radius = Math.min(w, h - hudH) / 2f - 7 * density;
        if (radius < 10) radius = 10;
        float r = radius;
        float v = r * 0.94f;

        rimSweepPaint.setShader(new SweepGradient(0, 0,
                new int[]{0xFF2E2E39, 0xFF191920, 0xFF34343F, 0xFF1B1B22, 0xFF2E2E39, 0xFF191920, 0xFF34343F, 0xFF1B1B22, 0xFF2E2E39},
                new float[]{0f, 0.125f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f, 0.875f, 1f}));

        vinylPaint.setShader(new RadialGradient(0, 0, v,
                new int[]{0xFF23232D, 0xFF14141B, 0xFF0A0A0F, 0xFF1C1C24, 0xFF0D0D12},
                new float[]{0f, 0.38f, 0.72f, 0.93f, 1f}, Shader.TileMode.CLAMP));

        labelPaint.setShader(new SweepGradient(0, 0,
                "B".equals(deckLabel) ? new int[]{0xff1298b8,0xff076184,0xff29bed0,0xff08779f,0xff1298b8} : new int[]{0xFFFF2E7E, 0xFFC41A5E, 0xFFFF5B97, 0xFFD82068, 0xFFFF2E7E},
                new float[]{0f, 0.28f, 0.52f, 0.78f, 1f}));

        sheenPaint.setShader(new RadialGradient(-r * 0.38f, -r * 0.46f, v * 1.15f,
                new int[]{0x38FFFFFF, 0x14FFFFFF, 0x00FFFFFF, 0x10FF2E7E, 0x00FF2E7E},
                new float[]{0f, 0.32f, 0.62f, 0.86f, 1f}, Shader.TileMode.CLAMP));

        glowPaint.setStrokeWidth(2f * density);
        groovePaint.setStrokeWidth(Math.max(1f, 0.9f * density));
        labelStroke.setStrokeWidth(1.2f * density);
        dotPaint.setColor(0xFFFFFFFF);
        labelTextSmall.setTextSize(r * 0.054f);
        labelTextTitle.setTextSize(r * 0.078f);
        hudPaint.setTextSize(Math.min(12f * density, r * 0.145f));
        badgeTextPaint.setTextSize(11f * density);
    }

    // ------------------------------------------------------------------ gestures

    private double rawAngle(float x, float y) {
        return Math.atan2(y - cy, x - cx);
    }

    private float dist(float x, float y) {
        float dx = x - cx, dy = y - cy;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private void histReset() {
        histCount = 0;
        histHead = 0;
    }

    private void histPush(long tMs, double f) {
        histT[histHead] = tMs;
        histF[histHead] = f;
        histHead = (histHead + 1) % histT.length;
        if (histCount < histT.length) histCount++;
    }

    /** Velocity in multiples of normal playback speed over the last ~50 ms of motion. */
    private double histVelocity(long nowMs) {
        if (histCount < 1) return 0;
        long windowStart = nowMs - 50;
        int best = (histHead - 1 + histT.length) % histT.length;
        for (int k = 1; k < histCount; k++) {
            int idx = (histHead - 1 - k + histT.length * 2) % histT.length;
            best = idx;
            if (histT[idx] <= windowStart) break;
        }
        long dt = nowMs - histT[best];
        if (dt <= 0) return 0;
        double df = cumFrames - histF[best];
        return df / (dt / 1000.0) / sampleRate;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        final int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                if (listener == null) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                activePointer = ev.getPointerId(0);
                float x = ev.getX(), y = ev.getY();
                lastRawAngle = rawAngle(x, y);
                cumAngle = 0;
                cumFrames = 0;
                grabPosFrames = framePos;
                lastEventTimeMs = ev.getEventTime();
                lastMoveWallMs = android.os.SystemClock.uptimeMillis();
                histReset();
                histPush(lastEventTimeMs, 0);
                touching = true;
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                listener.onGrab();          // may refuse (empty deck) and call cancelScratch()
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!touching) return false;
                int idx = ev.findPointerIndex(activePointer);
                if (idx < 0) idx = 0;
                float x = ev.getX(idx), y = ev.getY(idx);
                double raw = rawAngle(x, y);
                double d = raw - lastRawAngle;
                while (d > Math.PI) d -= Math.PI * 2;
                while (d < -Math.PI) d += Math.PI * 2;
                lastRawAngle = raw;
                // Points near the spindle move the platter less per degree, like a real record:
                // use the arc length at the touch radius, with a floor so centre grabs still work.
                float r = dist(x, y);
                double arm = Math.max(0.28, Math.min(1.0, r / radius));
                double dPlatter = d * arm;
                cumAngle += dPlatter;
                cumFrames = cumAngle / (Math.PI * 2.0) * framesPerRev();
                long t = ev.getEventTime();
                double rate = histVelocity(t);
                histPush(t, cumFrames);
                lastEventTimeMs = t;
                lastMoveWallMs = android.os.SystemClock.uptimeMillis();
                listener.onScratch(rate, grabPosFrames + cumFrames);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                int upId = ev.getPointerId(ev.getActionIndex());
                if (upId == activePointer && touching) release();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (touching) release();
                return true;
            }
            default:
                return super.onTouchEvent(ev);
        }
    }

    private void release() {
        boolean was = touching;
        touching = false;
        activePointer = -1;
        if (was && listener != null) listener.onRelease();
        invalidate();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas canvas) {
        final float r = radius;
        final long now = System.nanoTime();
        final float tSec = (now % 2_000_000_000L) / 1e9f;
        final boolean active = touching || Math.abs(speed) > 0.05;

        // outer halo ring: accent when active/touched, dimmer when it's just the selected deck
        if (active || activeDeck) {
            float pulse = touching ? (0.65f + 0.35f * (float) Math.sin(tSec * 13.0)) : 0.8f;
            glowPaint.setColor(accent);
            glowPaint.setAlpha((int) (pulse * (touching ? 190 : (activeDeck ? 140 : 80))));
            canvas.drawCircle(cx, cy, r + 3f * density, glowPaint);
            if (touching) {
                glowPaint.setAlpha((int) (pulse * 70));
                canvas.drawCircle(cx, cy, r + 7.5f * density, glowPaint);
            }
        }

        canvas.save();
        canvas.translate(cx, cy);

        // rim
        canvas.drawCircle(0, 0, r, rimPaint);
        canvas.drawCircle(0, 0, r, rimSweepPaint);

        final float angleDeg = (float) ((framePos % framesPerRev()) / framesPerRev() * 360.0);
        canvas.save();
        canvas.rotate(angleDeg);

        // vinyl body
        canvas.drawCircle(0, 0, r * 0.94f, vinylPaint);

        // grooves
        float gStep = r * 0.0235f;
        int gi = 0;
        for (float gr = r * 0.375f; gr < r * 0.895f; gr += gStep, gi++) {
            boolean gap = (gr > r * 0.585f && gr < r * 0.612f) || (gr > r * 0.745f && gr < r * 0.768f);
            if (gap) continue;
            groovePaint.setColor(0xFFFFFFFF);
            groovePaint.setAlpha(gi % 4 == 0 ? 26 : 11);
            canvas.drawCircle(0, 0, gr, groovePaint);
        }
        groovePaint.setColor(Color.BLACK);
        groovePaint.setAlpha(120);
        groovePaint.setStrokeWidth(2.2f * density);
        canvas.drawCircle(0, 0, r * 0.598f, groovePaint);
        canvas.drawCircle(0, 0, r * 0.755f, groovePaint);
        groovePaint.setStrokeWidth(Math.max(1f, 0.9f * density));

        // strobe dots near the edge, spinning with the disc
        int dots = 48;
        float dotR = r * 0.922f;
        float dotSize = Math.max(r * 0.008f, 0.9f * density);
        for (int i = 0; i < dots; i++) {
            double a = i * 2 * Math.PI / dots;
            float dx = (float) Math.cos(a) * dotR;
            float dy = (float) Math.sin(a) * dotR;
            dotPaint.setColor(0xFFFFFFFF);
            dotPaint.setAlpha(i % 3 == 0 ? 175 : 60);
            canvas.drawCircle(dx, dy, dotSize, dotPaint);
        }

        // label
        float lr = r * 0.31f;
        canvas.drawCircle(0, 0, lr, labelPaint);
        labelStroke.setColor(0x55FFFFFF);
        canvas.drawCircle(0, 0, lr, labelStroke);
        labelStroke.setColor(0x33FFFFFF);
        canvas.drawCircle(0, 0, lr * 0.72f, labelStroke);

        canvas.drawText("SCRATCH", 0, -lr * 0.42f, labelTextSmall);
        String fit = fitText(title, labelTextTitle, lr * 1.80f);
        canvas.drawText(fit, 0, lr * 0.50f, labelTextTitle);

        // spindle
        canvas.drawCircle(0, 0, r * 0.034f, spindlePaint);
        spindlePaint.setColor(0xFF0B0B10);
        canvas.drawCircle(0, 0, r * 0.014f, spindlePaint);
        spindlePaint.setColor(0xFFD9D9E4);

        canvas.restore(); // rotation

        // static lighting over the disc
        canvas.drawCircle(0, 0, r * 0.94f, sheenPaint);

        // fixed notch at 12 o'clock on the rim (reference so rotation reads clearly)
        notchPaint.setColor(activeDeck ? accent : 0xFF3A3A48);
        canvas.drawRoundRect(-1.8f * density, -r - 3.0f * density, 1.8f * density, -r + 4.0f * density,
                2f * density, 2f * density, notchPaint);

        canvas.restore();

        // ---- HUD ----
        String hud;
        int hudColor;
        if (loading) {
            hud = "LOADING…";
            hudColor = accent2;
        } else if (frames <= 0) {
            hud = "空盘";
            hudColor = muted;
        } else if (touching) {
            String arrow = speed >= 0 ? "▶" : "◀";
            hud = String.format("%s ×%.2f", arrow, Math.abs(speed));
            hudColor = accent;
        } else if (Math.abs(speed) > 0.05) {
            hud = String.format("▶ ×%.2f", speed);
            hudColor = activeDeck ? accent2 : muted;
        } else {
            hud = "❚❚ PAUSED";
            hudColor = muted;
        }
        hudPaint.setColor(hudColor);
        hudPaint.setAlpha(loading ? (int) (140 + 90 * Math.sin(tSec * 6.0)) : 225);
        float hy = getHeight() - 5f * density;
        canvas.drawText(hud, cx, hy, hudPaint);
    }

    private static String fitText(String s, Paint p, float maxW) {
        if (s == null) return "";
        s = s.trim();
        if (p.measureText(s) <= maxW) return s;
        int n = s.length();
        while (n > 1 && p.measureText(s.substring(0, n) + "…") > maxW) n--;
        return s.substring(0, n) + "…";
    }
}